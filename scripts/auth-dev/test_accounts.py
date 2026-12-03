import tempfile
import secrets
import unittest
from pathlib import Path

from accounts import Accounts, MemoryMail


class AccountTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.now = 100
        self.mail = MemoryMail()
        self.accounts = Accounts(Path(self.tmp.name) / "accounts.sqlite",
                                 secrets.token_bytes(32),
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
        session = self.accounts.verify_login(login, login_code)
        self.assertEqual(self.email, self.accounts.profile(session)["email"])
        self.assertIsNone(self.accounts.verify_login(login, login_code))
        self.accounts.logout(session)
        self.assertIsNone(self.accounts.profile(session))

    def test_resend_supersedes_previous_code_and_expired_code_fails(self):
        self.register()
        login = self.accounts.login(self.email, self.password)
        prior = self.mail.messages[-1].code
        self.accounts.resend(login)
        self.assertEqual(prior, self.mail.messages[-1].code)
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
        self.assertIsNone(self.accounts.profile(session))
        self.assertFalse(self.accounts.reset_password(recovery, code, "another-test-password"))
        before = len(self.mail.messages)
        self.accounts.login(self.email, self.password)
        self.assertEqual(before, len(self.mail.messages))
        self.accounts.login(self.email, "a-different-test-password")
        self.assertEqual("login", self.mail.messages[-1].purpose)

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
