import io
import json
from pathlib import Path
import secrets
import tempfile
import unittest
from unittest.mock import patch
from urllib.error import HTTPError, URLError

from accounts import Accounts, Message
from slasher_hosted import ResendMail, create_application, make_application


class HostedTests(unittest.TestCase):
    def call(self, app, path, data=None, *, scheme="https", token=None):
        payload = json.dumps(data).encode() if data is not None else b""
        env = {"REQUEST_METHOD": "GET" if data is None else "POST", "PATH_INFO": path,
               "wsgi.url_scheme": scheme, "wsgi.input": io.BytesIO(payload),
               "CONTENT_TYPE": "application/json", "CONTENT_LENGTH": str(len(payload))}
        if token:
            env["HTTP_AUTHORIZATION"] = "Bearer " + token
        statuses = []
        answer = app(env, lambda status, headers: statuses.append((status, dict(headers))))
        status, headers = statuses[0]
        self.assertEqual("no-store", headers["Cache-Control"])
        return int(status.split()[0]), json.loads(b"".join(answer))

    def test_hosted_account_journey_and_recipient_limit(self):
        with tempfile.TemporaryDirectory() as temp:
            email = "tester@example.org"
            mail = ResendMail("re_test", "onboarding@resend.dev", [email])
            accounts = Accounts(Path(temp) / "accounts.db", secrets.token_bytes(32), mail)
            app = create_application(accounts)
            credentials = {"email": email, "password": "use a disposable passphrase",
                           "twoFactor": True, "sessionResponse": True}
            with patch.object(mail, "send") as send:
                self.assertEqual(426, self.call(app, "/v1/auth/register", credentials, scheme="http")[0])
                self.assertEqual(400, self.call(app, "/v1/auth/register", {**credentials, "email": "outside@example.net"})[0])
                send.assert_not_called()
                self.assertEqual("slasher", self.call(app, "/healthz")[1]["mode"])
                status, register = self.call(app, "/v1/auth/register", credentials)
                self.assertEqual(202, status)
                register_code = send.call_args.args[0].code
                self.assertEqual(200, self.call(app, f'/v1/auth/challenges/{register["challengeId"]}/verify',
                                                {"code": register_code})[0])
                status, login = self.call(app, "/v1/auth/login", credentials)
                self.assertEqual(202, status)
                login_code = send.call_args.args[0].code
                self.assertEqual(401, self.call(app, "/v1/me", token=login["challengeId"])[0])
                status, session = self.call(app, f'/v1/auth/challenges/{login["challengeId"]}/verify',
                                            {"code": login_code})
                self.assertEqual(200, status)
                self.assertEqual(email, self.call(app, "/v1/me", token=session["accessToken"])[1]["email"])
                status, recovery = self.call(app, "/v1/auth/recovery", {"email": email})
                self.assertEqual(202, status)
                recovery_code = send.call_args.args[0].code
                new_password = "another disposable passphrase"
                status, reset = self.call(app, f'/v1/auth/challenges/{recovery["challengeId"]}/verify',
                                          {"code": recovery_code, "newPassword": new_password})
                self.assertEqual((200, {"passwordReset": True}), (status, reset))
                self.assertEqual(401, self.call(app, "/v1/me", token=session["accessToken"])[0])
                self.assertEqual(202, self.call(app, "/v1/auth/login",
                                                {**credentials, "password": new_password})[0])

    def test_resend_posts_only_to_allowed_recipients(self):
        mail = ResendMail("re_test", "onboarding@resend.dev", ["tester@example.org"])
        with patch("slasher_hosted.RESEND.open") as opener:
            with self.assertRaises(OSError):
                mail.send(Message("outside@example.org", "login", "123456", 300))
            opener.assert_not_called()
            opener.return_value.__enter__.return_value.status = 200
            mail.send(Message("tester@example.org", "login", "123456", 300))
            request = opener.call_args.args[0]
            self.assertEqual("https://api.resend.com/emails", request.full_url)
            self.assertEqual(["tester@example.org"], json.loads(request.data)["to"])
            self.assertEqual("Bearer re_test", request.get_header("Authorization"))
        with self.assertRaises(ValueError):
            ResendMail("re_test", "onboarding@resend.dev", ["one@example.org", "two@example.org"])

    def test_config_requires_private_files_and_keeps_existing_auth_key(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "config.json"
            path.write_text(json.dumps({"api_key": "re_test", "from_email": "onboarding@resend.dev",
                                        "recipients": ["tester@example.org"]}))
            path.chmod(0o644)
            with self.assertRaises(ValueError):
                make_application(path)
            path.chmod(0o600)
            make_application(path)
            key = Path(temp) / "auth.key"
            original = key.read_bytes()
            make_application(path)
            self.assertEqual(32, len(original))
            self.assertEqual(original, key.read_bytes())
            self.assertEqual(0o600, key.stat().st_mode & 0o777)

    def test_mail_failure_log_omits_request_and_provider_response_details(self):
        message = Message("tester@example.org", "login", "123456", 300)
        mail = ResendMail("re_test_key", "onboarding@resend.dev", [message.recipient])
        cases = (
            (HTTPError("https://api.resend.com/emails", 403, "private provider details",
                       None, io.BytesIO(b"private provider body")), "Resend HTTP 403"),
            (URLError(TimeoutError("private timeout")), "connection timed out"),
            (URLError("private connection details"), "connection failed"),
        )
        for error, detail in cases:
            with self.subTest(detail=detail), patch("sys.stderr", new_callable=io.StringIO) as log:
                with patch("slasher_hosted.RESEND.open", side_effect=error), self.assertRaises(OSError):
                    mail.send(message)
                self.assertEqual(f"Slasher account email failed: {detail}.\n", log.getvalue())
