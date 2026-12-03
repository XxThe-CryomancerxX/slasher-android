import json
from pathlib import Path
import secrets
import tempfile
from threading import Thread
import unittest
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from accounts import Accounts, MemoryMail
from server import make_server


class AccountApiTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.mail = MemoryMail()
        self.accounts = Accounts(Path(directory.name) / "accounts.sqlite3",
                                 secrets.token_bytes(32), self.mail)
        api = make_server(self.accounts, port=0)
        self.addCleanup(api.server_close)
        thread = Thread(target=api.serve_forever, daemon=True)
        thread.start()
        self.addCleanup(thread.join, 5)
        self.addCleanup(api.shutdown)
        self.url = f"http://127.0.0.1:{api.server_port}"
        self.credentials = {"email": "test@slasher.invalid", "password": "a disposable passphrase"}

    def call(self, path, data=None, token=None):
        headers = {"Content-Type": "application/json"}
        if token:
            headers["Authorization"] = f"Bearer {token}"
        request = Request(self.url + path, data=json.dumps(data).encode() if data is not None else None,
                          headers=headers)
        try:
            response = urlopen(request, timeout=5)
        except HTTPError as exc:
            response = exc
        with response:
            return response.status, json.load(response)

    def verify(self, challenge, data):
        return self.call(f"/v1/auth/challenges/{challenge}/verify", data)

    def test_registration_login_and_logout_require_one_time_codes(self):
        status, registration = self.call("/v1/auth/register", self.credentials)
        self.assertEqual(202, status)
        challenge = registration["challengeId"]
        self.assertEqual((401, {"error": "invalid_challenge"}),
                         self.verify(challenge, {"code": "bad"}))
        self.assertEqual((200, {"verified": True}),
                         self.verify(challenge, {"code": self.mail.messages[-1].code}))
        status, login = self.call("/v1/auth/login", self.credentials)
        self.assertEqual(202, status)
        self.assertNotIn("accessToken", login)
        self.assertNotIn("refreshToken", login)
        code = self.mail.messages[-1].code
        status, session = self.verify(login["challengeId"], {"code": code})
        self.assertEqual(200, status)
        self.assertEqual(self.credentials["email"], session["profile"]["email"])
        token = session["accessToken"]
        self.assertEqual(self.credentials["email"], self.call("/v1/me", token=token)[1]["email"])
        self.assertEqual(401, self.verify(login["challengeId"], {"code": code})[0])
        self.assertEqual(200, self.call("/v1/auth/logout", {}, token)[0])
        self.assertEqual(401, self.call("/v1/me", token=token)[0])

    def test_refresh_and_logout_for_persistent_session(self):
        _, registration = self.call("/v1/auth/register", self.credentials)
        self.verify(registration["challengeId"], {"code": self.mail.messages[-1].code})
        _, login = self.call("/v1/auth/login", self.credentials)
        _, session = self.verify(login["challengeId"], {"code": self.mail.messages[-1].code})
        status, refreshed = self.call("/v1/auth/refresh", {"refreshToken": session["refreshToken"]})
        self.assertEqual(200, status)
        self.assertEqual(401, self.call("/v1/me", token=session["accessToken"])[0])
        self.assertEqual(200, self.call("/v1/me", token=refreshed["accessToken"])[0])
        self.assertEqual(200, self.call("/v1/auth/logout", {"refreshToken": refreshed["refreshToken"]})[0])
        self.assertEqual(401, self.call("/v1/me", token=refreshed["accessToken"])[0])
        self.assertEqual(401, self.call("/v1/auth/refresh", {"refreshToken": refreshed["refreshToken"]})[0])

    def test_recovery_requires_new_password_and_revokes_old_session(self):
        _, registration = self.call("/v1/auth/register", self.credentials)
        self.verify(registration["challengeId"], {"code": self.mail.messages[-1].code})
        _, login = self.call("/v1/auth/login", self.credentials)
        _, session = self.verify(login["challengeId"], {"code": self.mail.messages[-1].code})
        _, recovery = self.call("/v1/auth/recovery", {"email": self.credentials["email"]})
        code = self.mail.messages[-1].code
        self.assertEqual(400, self.verify(recovery["challengeId"], {"code": code})[0])
        self.assertEqual(200, self.verify(recovery["challengeId"],
                                         {"code": code, "newPassword": "a fresh test passphrase"})[0])
        self.assertEqual(401, self.call("/v1/me", token=session["accessToken"])[0])

    def test_unknown_account_uses_same_recovery_response_shape(self):
        status, registration = self.call("/v1/auth/register", self.credentials)
        self.assertEqual(202, status)
        self.verify(registration["challengeId"], {"code": self.mail.messages[-1].code})
        known = self.call("/v1/auth/recovery", {"email": self.credentials["email"]})
        unknown = self.call("/v1/auth/recovery", {"email": "unknown@slasher.invalid"})
        self.assertEqual(202, known[0])
        self.assertEqual(known[0], unknown[0])
        self.assertEqual(known[1].keys(), unknown[1].keys())

    def test_staging_rejects_external_recipients(self):
        self.assertEqual(400, self.call("/v1/auth/register", {
            "email": "test@example.com", "password": self.credentials["password"]
        })[0])
        self.assertEqual([], self.mail.messages)


if __name__ == "__main__":
    unittest.main()
