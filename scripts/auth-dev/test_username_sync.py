import secrets
import tempfile
import unittest
from pathlib import Path

from accounts import Accounts, MemoryMail
from library_sync import LibrarySync


class UsernameSyncTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.accounts = Accounts(Path(directory.name) / "db", secrets.token_bytes(32), MemoryMail())
        self.password = "a long disposable password"

    def test_username_login_recovery_and_legacy_account_link(self):
        first = self.accounts.register_username("Listener", self.password)
        self.assertEqual("listener", first["profile"]["username"])
        self.assertNotIn("email", first["profile"])
        self.assertIsNone(self.accounts.register_username("listener", self.password))
        self.assertIsNone(self.accounts.login_username("listener", "incorrect passphrase"))
        logged = self.accounts.login_username("LISTENER", self.password)
        self.assertEqual(first["profile"], logged["profile"])
        refreshed = self.accounts.refresh(logged["refreshToken"])
        self.assertEqual(first["profile"], refreshed["profile"])
        self.assertIsNone(self.accounts.reset_username("listener", "A" * 43, self.password))
        replacement = "another disposable password"
        recovered = self.accounts.reset_username("listener", first["recoveryCode"], replacement)
        self.assertEqual(first["profile"], recovered["profile"])
        self.assertIsNone(self.accounts.refresh(refreshed["refreshToken"]))
        self.assertIsNone(self.accounts.reset_username("listener", first["recoveryCode"], self.password))

        email = "old@example.invalid"
        challenge = self.accounts.register(email, self.password)
        mail = self.accounts.mail
        self.assertTrue(self.accounts.verify_registration(challenge, mail.messages[-1].code))
        challenge = self.accounts.login(email, self.password)
        legacy = self.accounts.verify_login(challenge, mail.messages[-1].code)
        upgraded = self.accounts.link_username(legacy["accessToken"], "old_user", self.password)
        self.assertEqual(legacy["profile"]["id"], upgraded["profile"]["id"])
        self.assertIsNone(self.accounts.profile(legacy["accessToken"]))
        self.assertIsNone(self.accounts.login(email, self.password, session_response=True))
        self.assertIsNotNone(self.accounts.login_username("old_user", self.password))

    def test_sync_replays_once_per_account_and_rejects_private_fields(self):
        first = self.accounts.register_username("listener", self.password)["accessToken"]
        second = self.accounts.register_username("neighbor", self.password)["accessToken"]
        sync = LibrarySync(self.accounts)
        op = {"epoch": "initial", "writerId": "device-1", "sequence": 1, "logicalCounter": 1,
              "entityType": "track", "entityId": "youtube:abcdefghijk", "kind": "upsert",
              "payload": {"title": "Uma música"}}
        self.assertIsNone(sync.exchange("bad-token", 0, [op]))
        original = sync.exchange(first, 0, [op])
        self.assertEqual([op], original["operations"])
        self.assertEqual(original, sync.exchange(first, 0, [op]))
        self.assertEqual([], sync.exchange(first, original["cursor"], [])["operations"])
        self.assertEqual([], sync.exchange(second, 0, [])["operations"])
        next_op = {**op, "entityId": "youtube:bcdefghijkl", "sequence": 2, "logicalCounter": 2}
        filtered = sync.exchange(first, original["cursor"],
                                 [{**op, "payload": {"uri": "content://private/files/1"}}, next_op])
        self.assertEqual(1, filtered["rejected"])
        self.assertEqual([next_op], filtered["operations"])
