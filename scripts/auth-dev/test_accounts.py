from contextlib import closing
import tempfile
import secrets
import sqlite3
import unittest
from pathlib import Path

from accounts import Accounts, MemoryMail


class AccountTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.now = 100
        self.mail = MemoryMail()
        self.database = Path(self.tmp.name) / "accounts.sqlite"
        self.secret = secrets.token_bytes(32)
        self.accounts = Accounts(self.database, self.secret,
                                 self.mail, lambda: self.now)
        self.email = "listener@example.invalid"
        self.password = "a-good-test-password"

    def register(self):
        challenge = self.accounts.register(self.email, self.password)
        code = self.mail.messages[-1].code
        self.assertTrue(self.accounts.verify_registration(challenge, code))
        return challenge, code

    def test_login_requires_distinct_single_use_code_before_profile_is_available(self):
        first, first_code = self.register()
        self.assertFalse(self.accounts.verify_registration(first, first_code))
        login = self.accounts.login(self.email, self.password)
        login_code = self.mail.messages[-1].code
        self.assertIsNone(self.accounts.profile(login))
        self.assertFalse(self.accounts.verify_registration(login, login_code))
        session = self.accounts.verify_login(login, login_code)["accessToken"]
        self.assertEqual(self.email, self.accounts.profile(session)["email"])
        self.assertIsNone(self.accounts.verify_login(login, login_code))
        self.accounts.logout(session)
        self.assertIsNone(self.accounts.profile(session))

    def test_resend_supersedes_previous_code_and_expired_code_fails(self):
        self.register()
        login = self.accounts.login(self.email, self.password)
        prior = self.mail.messages[-1].code
        self.accounts.resend(login)
        self.assertEqual(2, len(self.mail.messages))
        self.now += 61
        self.accounts.resend(login)
        self.assertIsNone(self.accounts.verify_login(login, prior))
        self.now += 301
        self.assertIsNone(self.accounts.verify_login(login, self.mail.messages[-1].code))

    def test_recovery_revokes_sessions_and_requires_a_new_login_challenge(self):
        self.register()
        challenge = self.accounts.login(self.email, self.password)
        session = self.accounts.verify_login(challenge, self.mail.messages[-1].code)
        recovery = self.accounts.recover(self.email)
        code = self.mail.messages[-1].code
        self.assertIsNone(self.accounts.verify_login(recovery, code))
        self.assertTrue(self.accounts.reset_password(recovery, code, "a-different-test-password"))
        self.assertIsNone(self.accounts.profile(session["accessToken"]))
        self.assertIsNone(self.accounts.refresh(session["refreshToken"]))
        self.assertFalse(self.accounts.reset_password(recovery, code, "another-test-password"))
        before = len(self.mail.messages)
        self.accounts.login(self.email, self.password)
        self.assertEqual(before, len(self.mail.messages))
        self.accounts.login(self.email, "a-different-test-password")
        self.assertEqual("login", self.mail.messages[-1].purpose)

    def test_registration_can_restart_without_activating_superseded_password(self):
        first = self.accounts.register(self.email, self.password)
        first_code = self.mail.messages[-1].code
        new_password = "a new pending passphrase"
        second = self.accounts.register(self.email, new_password)
        self.assertFalse(self.accounts.verify_registration(first, first_code))
        self.assertTrue(self.accounts.verify_registration(second, self.mail.messages[-1].code))
        before = len(self.mail.messages)
        self.accounts.login(self.email, self.password)
        self.assertEqual(before, len(self.mail.messages))
        self.accounts.login(self.email, new_password)
        self.assertEqual("login", self.mail.messages[-1].purpose)

    def test_rotating_a_refresh_credential_after_restart_and_replay(self):
        self.register()
        challenge = self.accounts.login(self.email, self.password)
        session = self.accounts.verify_login(challenge, self.mail.messages[-1].code)
        old = session["refreshToken"]
        self.assertIsNone(self.accounts.profile(old))
        self.now += 901
        restarted = Accounts(self.database, self.secret, self.mail, lambda: self.now)
        self.assertIsNone(restarted.profile(session["accessToken"]))
        restarted.logout(session["accessToken"])
        renewed = restarted.refresh(old)
        self.assertNotEqual(old, renewed["refreshToken"])
        self.assertEqual(session["profile"], restarted.profile(renewed["accessToken"]))
        self.assertIsNone(restarted.refresh(old))
        self.assertIsNone(restarted.profile(renewed["accessToken"]))
        self.assertIsNone(restarted.refresh(renewed["refreshToken"]))

    def test_existing_session_database_migrates_without_revoking_legacy_access(self):
        self.register()
        challenge = self.accounts.login(self.email, self.password)
        current = self.accounts.verify_login(challenge, self.mail.messages[-1].code)
        with closing(sqlite3.connect(self.database)) as db, db:
            db.execute("DROP TABLE refresh_tokens")
            db.execute("DROP TABLE session_access")
        restarted = Accounts(self.database, self.secret, self.mail, lambda: self.now)
        self.assertEqual(current["profile"], restarted.profile(current["accessToken"]))
        restarted.logout(current["accessToken"])
        self.assertIsNone(restarted.profile(current["accessToken"]))
        with closing(sqlite3.connect(self.database)) as db, db:
            db.execute("INSERT INTO sessions VALUES(?,?,?)",
                       ("legacy-writer", current["profile"]["id"], self.now + 900))

    def test_existing_account_keeps_two_factor_after_schema_upgrade(self):
        self.register()
        first = self.accounts.login(self.email, self.password)
        session = self.accounts.verify_login(first, self.mail.messages[-1].code)
        with closing(sqlite3.connect(self.database)) as db, db:
            db.execute("ALTER TABLE accounts DROP COLUMN two_factor")
        upgraded = Accounts(self.database, self.secret, self.mail, lambda: self.now)
        self.assertEqual(session["profile"], upgraded.profile(session["accessToken"]))
        challenge = upgraded.login(self.email, self.password, session_response=True)
        self.assertIsInstance(challenge, str)
        self.assertEqual(session["profile"], upgraded.verify_login(challenge, self.mail.messages[-1].code)["profile"])

    def test_refresh_cannot_extend_the_absolute_session_expiration(self):
        self.register()
        challenge = self.accounts.login(self.email, self.password)
        session = self.accounts.verify_login(challenge, self.mail.messages[-1].code)
        self.now += Accounts.SESSION_TTL - 1
        renewed = self.accounts.refresh(session["refreshToken"])
        self.assertEqual(1, renewed["expiresIn"])
        self.now += 1
        self.assertIsNone(self.accounts.refresh(renewed["refreshToken"]))
        self.assertIsNone(self.accounts.profile(renewed["accessToken"]))

    def test_previous_test_addresses_cannot_use_codes_or_sessions_after_live_cutover(self):
        self.register()
        challenge = self.accounts.login(self.email, self.password)
        session = self.accounts.verify_login(challenge, self.mail.messages[-1].code)
        pending = self.accounts.login(self.email, self.password)
        code = self.mail.messages[-1].code
        self.mail.allows = lambda recipient: not recipient.endswith(".invalid")
        self.assertIsNone(self.accounts.profile(session["accessToken"]))
        self.assertIsNone(self.accounts.refresh(session["refreshToken"]))
        self.assertIsNone(self.accounts.verify_login(pending, code))

    def test_failed_delivery_still_uses_rate_limit(self):
        self.mail.fail = True
        for _ in range(6):
            self.accounts.register(self.email, self.password)
        self.mail.fail = False
        self.accounts.register(self.email, self.password)
        self.assertEqual([], self.mail.messages)
        self.now += 900
        attempt = self.accounts.register(self.email, self.password)
        self.assertTrue(self.accounts.verify_registration(attempt, self.mail.messages[-1].code))

    def test_attempt_limit_and_delivery_failure_do_not_create_sessions(self):
        self.register()
        challenge = self.accounts.login(self.email, self.password)
        code = self.mail.messages[-1].code
        wrong = "000000" if code != "000000" else "111111"
        for _ in range(5):
            self.assertIsNone(self.accounts.verify_login(challenge, wrong))
        self.assertIsNone(self.accounts.verify_login(challenge, code))
        self.mail.fail = True
        challenge = self.accounts.login(self.email, self.password)
        self.assertIsNone(self.accounts.verify_login(challenge, code))
        self.assertIsNone(self.accounts.profile(challenge))


if __name__ == "__main__":
    unittest.main()
