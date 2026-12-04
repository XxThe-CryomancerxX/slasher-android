from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from accounts import Accounts, Message
from server import LocalMail, SmtpMail


class MailDeliveryTests(unittest.TestCase):
    def test_live_mail_accepts_real_recipient_and_rejects_test_addresses(self):
        with tempfile.TemporaryDirectory() as tmp:
            credential = Path(tmp) / "secret.dpapi"
            credential.write_text("encrypted fixture", encoding="ascii")
            inbox = SmtpMail("support@gmail.com", credential)
            self.assertTrue(inbox.allows("listener@example.org"))
            self.assertFalse(inbox.allows("listener@slasher.invalid"))
            self.assertFalse(inbox.allows("listener@example.org\nBcc: other@example.org"))
            with patch("server.read_smtp_password", return_value="abcdefghijklmnop"):
                with patch("server.smtplib.SMTP_SSL") as connect:
                    inbox.send(Message("listener@example.org", "login", "012345", 300))
                    sent = connect.return_value.__enter__.return_value.send_message.call_args.args[0]
                    self.assertEqual("listener@example.org", sent["To"])
                    self.assertEqual("Slasher <support@gmail.com>", sent["From"])

    def test_gmail_delivery_is_limited_to_the_configured_mailbox(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp)
            inbox = LocalMail(path / "mail", sender="support@gmail.com",
                              credential_path=path / "gmail-password.dpapi")
            self.assertFalse(inbox.allows("support@gmail.com"))
            self.assertTrue(inbox.allows("listener@slasher.invalid"))
            (path / "gmail-password.dpapi").write_text("encrypted fixture", encoding="ascii")
            self.assertTrue(inbox.allows("support@gmail.com"))
            self.assertFalse(inbox.allows("other@gmail.com"))

            with patch("server.read_smtp_password", return_value="abcdefghijklmnop"):
                with patch("server.smtplib.SMTP_SSL") as connect:
                    connection = connect.return_value.__enter__.return_value
                    inbox.send(Message("support@gmail.com", "login", "012345", 300))
                    self.assertEqual(("smtp.gmail.com", 465), connect.call_args.args)
                    connection.login.assert_called_once_with("support@gmail.com", "abcdefghijklmnop")
                    sent = connection.send_message.call_args.args[0]
                    self.assertEqual("support@gmail.com", sent["To"])
                    self.assertIn("012345", sent.get_content())
                    with self.assertRaises(OSError):
                        inbox.send(Message("other@gmail.com", "login", "012345", 300))
                    self.assertEqual(1, connection.send_message.call_count)

    def test_synthetic_mail_stays_on_disk_even_with_gmail_configured(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp)
            inbox = LocalMail(path / "mail", sender="support@gmail.com",
                              credential_path=path / "gmail-password.dpapi")
            accounts = Accounts(path / "accounts.sqlite3", bytes(range(32)), inbox)
            with patch("server.smtplib.SMTP_SSL") as connect:
                accounts.register("listener@slasher.invalid", "a disposable passphrase")
                connect.assert_not_called()
            message, = inbox.directory.glob("*.txt")
            self.assertIn("listener@slasher.invalid", message.read_text(encoding="utf-8"))
