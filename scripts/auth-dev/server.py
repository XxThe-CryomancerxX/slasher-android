"""Loopback HTTP adapter for the Slasher account verification environment."""

import argparse
from contextlib import ExitStack
from email.message import EmailMessage
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import re
import secrets
import smtplib
import ssl
import sqlite3
import subprocess
import sys
from threading import BoundedSemaphore, Thread
import time

from accounts import Accounts, MemoryMail, RegistrationLimit, UsernameTaken
from library_sync import LibraryFull, LibrarySync, MAX_TRANSFER
from social import MAX_SOCIAL_BODY, Social

TOKEN = re.compile(r"[A-Za-z0-9_-]{43}")
MAX_BODY = 4096
BODY_LIMITS = {"/v1/library/sync": MAX_TRANSFER, "/v1/social": MAX_SOCIAL_BODY}
MAX_CLIENTS = 8


def read_smtp_password(path):
    environment = {key: value for key, value in os.environ.items() if key.upper() != "PSMODULEPATH"}
    environment["SLASHER_MAIL_CREDENTIAL_PATH"] = str(path)
    script = (
        "$ErrorActionPreference='Stop'; "
        "$protected=Get-Content -Raw -LiteralPath $env:SLASHER_MAIL_CREDENTIAL_PATH; "
        "$secret=ConvertTo-SecureString ($protected.Trim()); "
        "[System.Net.NetworkCredential]::new('', $secret).Password"
    )
    try:
        result = subprocess.run(
            ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script],
            env=environment, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
            text=True, encoding="ascii", timeout=5, check=True, creationflags=subprocess.CREATE_NO_WINDOW,
        )
    except (subprocess.SubprocessError, ValueError) as failure:
        raise OSError("Windows could not read the SMTP credential") from failure
    password = "".join(result.stdout.split())
    if not re.fullmatch(r"[a-z]{16}", password):
        raise OSError("Invalid Gmail app password format")
    return password


class LocalMail(MemoryMail):
    """Write synthetic messages locally and deliver solely to the configured Gmail mailbox."""

    def __init__(self, directory, sender=None, credential_path=None):
        self.directory = directory
        self.directory.mkdir(exist_ok=True)
        self.sender = sender
        self.credential_path = credential_path

    def allows(self, recipient):
        return super().allows(recipient) or (
            recipient == self.sender and self.credential_path is not None and self.credential_path.is_file()
        )

    def send(self, message):
        if super().allows(message.recipient):
            self.write_local(message)
        elif self.allows(message.recipient):
            self.send_gmail(message)
        else:
            raise OSError("Recipient is outside the staging allowlist")

    def write_local(self, message):
        stamp = time.time()
        for old in self.directory.glob("*.txt"):
            try:
                if old.stat().st_mtime + 600 < stamp:
                    old.unlink(missing_ok=True)
            except FileNotFoundError:
                continue
        path = self.directory / f"{secrets.token_hex(16)}.txt"
        pending = path.with_suffix(".pending")
        try:
            with pending.open("x", encoding="utf-8") as mail:
                mail.write(f"To: {message.recipient}\nSubject: {message.subject}\n\n{message.text()}")
            pending.replace(path)
        finally:
            pending.unlink(missing_ok=True)

    def send_gmail(self, message):
        send_gmail(self.sender, self.credential_path, message)


class SmtpMail:
    """Transactional mail for private Slasher accounts."""

    def __init__(self, sender, credential_path):
        self.sender = sender
        self.credential_path = credential_path
        if not sender or not credential_path.is_file():
            raise ValueError("Slasher mail requires a configured sender and credential")

    def allows(self, recipient):
        if len(recipient) > 254:
            return False
        local, separator, domain = recipient.rpartition("@")
        return bool(separator and len(local) <= 64
                    and re.fullmatch(r"[a-z0-9_+%-]+(?:\.[a-z0-9_+%-]+)*", local)
                    and re.fullmatch(r"(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}", domain)
                    and domain.rsplit(".", 1)[-1] not in {"invalid", "test", "example", "localhost"})

    def send(self, message):
        if not self.allows(message.recipient):
            raise OSError("Invalid Slasher mail recipient")
        send_gmail(self.sender, self.credential_path, message)


def send_gmail(sender, credential_path, message):
    mail = EmailMessage()
    mail["From"] = f"Slasher <{sender}>"
    mail["To"] = message.recipient
    mail["Subject"] = message.subject
    mail.set_content(message.text())
    try:
        password = read_smtp_password(credential_path)
        with smtplib.SMTP_SSL("smtp.gmail.com", 465, timeout=8, context=ssl.create_default_context()) as connection:
            connection.login(sender, password)
            connection.send_message(mail)
    except OSError:
        print("Slasher SMTP delivery failed.", file=sys.stderr, flush=True)
        raise


class RequestError(Exception):
    def __init__(self, status, error):
        self.status, self.error = status, error


def json_response(body):
    binary = json.dumps(body, separators=(",", ":")).encode("utf-8")
    return binary, [("Content-Type", "application/json; charset=utf-8"),
                    ("Cache-Control", "no-store"), ("X-Content-Type-Options", "nosniff"),
                    ("Content-Length", str(len(binary)))]


class AccountRequest:
    def __init__(self, accounts, mode, health_only, method, path, headers, stream):
        self.accounts = accounts
        self.mode = mode
        self.health_only = health_only
        self.command = method
        self.path = path
        self.headers = headers
        self.stream = stream

    def body(self):
        if (self.headers.get("Transfer-Encoding") is not None
                or len(self.headers.get_all("Content-Length", [])) != 1
                or self.headers.get_content_type() != "application/json"):
            raise RequestError(400, "invalid_request")
        length = int(self.headers["Content-Length"])
        if length > BODY_LIMITS.get(self.path, MAX_BODY):
            raise RequestError(413, "body_too_large")
        if length <= 0:
            raise RequestError(400, "invalid_request")
        payload = self.stream.read(length)
        if len(payload) != length:
            raise RequestError(400, "invalid_request")
        value = json.loads(payload.decode("utf-8"))
        if not isinstance(value, dict):
            raise RequestError(400, "invalid_request")
        return value

    def token(self):
        match = re.fullmatch(r"Bearer (" + TOKEN.pattern + r")",
                             self.headers.get("Authorization", ""), flags=re.IGNORECASE)
        if not match:
            raise RequestError(401, "unauthorized")
        return match[1]

    def refresh_token(self, payload):
        token = self.field(payload, "refreshToken", 43)
        if not TOKEN.fullmatch(token):
            raise RequestError(400, "invalid_request")
        return token

    @staticmethod
    def field(body, name, max_length):
        value = body.get(name)
        if not isinstance(value, str) or not 0 < len(value) <= max_length:
            raise RequestError(400, "invalid_request")
        return value

    def route(self):
        accounts = self.accounts
        if self.command == "GET":
            if self.path == "/healthz":
                return 200, {"status": "ok", "mode": self.mode, "accountApi": 4}
        if self.health_only:
            raise RequestError(404, "not_found")
        if self.command == "GET":
            if self.path == "/v1/me":
                profile = accounts.profile(self.token())
                if not profile:
                    raise RequestError(401, "unauthorized")
                return 200, profile
        if self.command != "POST":
            raise RequestError(404, "not_found")

        if self.path == "/v1/library/sync":
            payload = self.body()
            result = LibrarySync(accounts).exchange(self.token(), payload.get("cursor"), payload.get("operations"))
            if result is None:
                raise RequestError(401, "unauthorized")
            return 200, result

        if self.path == "/v1/social":
            return Social(accounts).dispatch(self.token(), self.body())

        if self.path in ("/v1/auth/username/register", "/v1/auth/username/login",
                         "/v1/auth/username/recover", "/v1/auth/username/link", "/v1/auth/username/recovery-code"):
            payload = self.body()
            password = self.field(payload, "password", 256)
            if self.path.endswith("/recovery-code"):
                code = accounts.replace_recovery_code(self.token(), password)
                if not code:
                    raise RequestError(401, "invalid_credentials")
                return 200, {"recoveryCode": code}
            username = self.field(payload, "username", 32)
            if self.path.endswith("/register"):
                result = accounts.register_username(username, password)
                if not result:
                    raise RequestError(409, "username_taken")
                return 201, result
            if self.path.endswith("/link"):
                result = accounts.link_username(self.token(), username, password)
            elif self.path.endswith("/recover"):
                result = accounts.reset_username(username, self.field(payload, "recoveryCode", 43), password)
            else:
                result = accounts.login_username(username, password)
            if not result:
                raise RequestError(401, "invalid_credentials")
            return 200, result

        if self.path in ("/v1/auth/register", "/v1/auth/login", "/v1/auth/recovery"):
            payload = self.body()
            email = self.field(payload, "email", 254)
            if self.path == "/v1/auth/recovery":
                return 202, {"challengeId": accounts.recover(email)}
            password = self.field(payload, "password", 256)
            if self.path == "/v1/auth/register":
                two_factor = payload.get("twoFactor", True)
                if not isinstance(two_factor, bool):
                    raise ValueError("Expected boolean enrollment")
                challenge = accounts.register(email, password, two_factor=two_factor)
                return 202, {"challengeId": challenge}
            result = accounts.login(email, password, session_response=payload.get("sessionResponse") is True)
            if result is None:
                raise RequestError(401, "invalid_credentials")
            return (200, result) if isinstance(result, dict) else (202, {"challengeId": result})
        if self.path == "/v1/auth/refresh":
            session = accounts.refresh(self.refresh_token(self.body()))
            if not session:
                raise RequestError(401, "unauthorized")
            return 200, session
        if self.path == "/v1/auth/logout":
            if self.headers.get("Authorization") is not None:
                accounts.logout(self.token())
            else:
                accounts.logout(self.refresh_token(self.body()), refresh=True)
            return 200, {"signedOut": True}
        if self.path == "/v1/me/security":
            token = self.token()
            payload = self.body()
            two_factor = payload.get("twoFactor")
            if not isinstance(two_factor, bool):
                raise ValueError("Expected boolean enrollment")
            challenge = accounts.request_security_change(token, self.field(payload, "password", 256), two_factor)
            if not challenge:
                raise RequestError(401, "invalid_credentials")
            return 202, {"challengeId": challenge}

        match = re.fullmatch(r"/v1/auth/challenges/(" + TOKEN.pattern + r")/(resend|verify)", self.path)
        if not match:
            raise RequestError(404, "not_found")
        challenge, action = match.groups()
        if action == "resend":
            accounts.resend(challenge)
            return 202, {"accepted": True}
        payload = self.body()
        code = self.field(payload, "code", 32)
        purpose = accounts.challenge_purpose(challenge)
        if purpose == "register" and accounts.verify_registration(challenge, code):
            return 200, {"verified": True}
        if purpose == "login":
            session = accounts.verify_login(challenge, code)
            if session:
                return 200, session
        if purpose == "recover":
            password = self.field(payload, "newPassword", 256)
            if accounts.reset_password(challenge, code, password):
                return 200, {"passwordReset": True}
        if purpose in accounts.SECURITY_PURPOSES:
            session = accounts.confirm_security_change(self.token(), challenge, purpose, code)
            if session:
                return 200, session
        raise RequestError(401, "invalid_challenge")

    def execute(self):
        try:
            return self.route()
        except RequestError as exc:
            return exc.status, {"error": exc.error}
        except (ValueError, RecursionError):
            return HTTPStatus.BAD_REQUEST, {"error": "invalid_request"}
        except RegistrationLimit:
            return HTTPStatus.TOO_MANY_REQUESTS, {"error": "registration_limit"}
        except UsernameTaken:
            return HTTPStatus.CONFLICT, {"error": "username_taken"}
        except LibraryFull:
            return HTTPStatus.INSUFFICIENT_STORAGE, {"error": "library_full"}
        except (sqlite3.OperationalError, TimeoutError):
            return HTTPStatus.SERVICE_UNAVAILABLE, {"error": "busy"}


class AccountHandler(BaseHTTPRequestHandler):
    def setup(self):
        self.request.settimeout(10)
        super().setup()

    def log_message(self, format, *args):
        # Default HTTP logging includes opaque challenge IDs.
        pass

    def respond(self, status, body):
        binary, headers = json_response(body)
        self.send_response(status)
        for name, value in headers:
            self.send_header(name, value)
        self.end_headers()
        self.wfile.write(binary)

    def dispatch(self):
        if not self.server.slots.acquire(blocking=False):
            self.respond(503, {"error": "busy"})
            return
        try:
            request = AccountRequest(self.server.accounts, self.server.mode, self.server.health_only,
                                     self.command, self.path, self.headers, self.rfile)
            self.respond(*request.execute())
        finally:
            self.server.slots.release()

    do_GET = dispatch
    do_POST = dispatch


def make_server(accounts, port, tls_context=None, *, mode="staging", health_only=False):
    server = ThreadingHTTPServer(("127.0.0.1", port), AccountHandler)
    if tls_context is not None:
        server.socket = tls_context.wrap_socket(server.socket, server_side=True, do_handshake_on_connect=False)
    server.accounts = accounts
    server.mode = mode
    server.health_only = health_only
    server.slots = BoundedSemaphore(MAX_CLIENTS)
    return server


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--data-dir", type=Path, required=True)
    parser.add_argument("--port", type=int, default=8786)
    parser.add_argument("--gmail-sender", type=str.lower)
    parser.add_argument("--tls-port", type=int)
    parser.add_argument("--live-mail", action="store_true")
    args = parser.parse_args()
    if args.gmail_sender and not re.fullmatch(r"[a-z0-9.]+@gmail\.com", args.gmail_sender):
        parser.error("--gmail-sender must be a Gmail address")
    if args.live_mail and not (args.gmail_sender and args.tls_port):
        parser.error("--live-mail requires --gmail-sender and --tls-port")
    args.data_dir.mkdir(parents=True, exist_ok=True)
    key_path = args.data_dir / "auth.key"
    try:
        with key_path.open("xb") as key:
            key.write(secrets.token_bytes(32))
    except FileExistsError:
        pass
    credential_path = args.data_dir / "gmail-password.dpapi"
    mail = (SmtpMail(args.gmail_sender, credential_path) if args.live_mail
            else LocalMail(args.data_dir / "mail", args.gmail_sender, credential_path))
    accounts = Accounts(args.data_dir / "accounts.sqlite3", key_path.read_bytes(), mail,
                        delivery_limit=40 if args.live_mail else None)
    mode = "slasher" if args.live_mail else "staging"
    with ExitStack() as servers:
        server = servers.enter_context(make_server(accounts, args.port, mode=mode, health_only=args.live_mail))
        if args.tls_port:
            tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
            tls.minimum_version = ssl.TLSVersion.TLSv1_2
            tls_directory = args.data_dir / "tls"
            tls.load_cert_chain(tls_directory / "server.pem", tls_directory / "server-key.pem")
            secure = servers.enter_context(make_server(accounts, args.tls_port, tls, mode=mode))
            Thread(target=secure.serve_forever, daemon=True).start()
        print(f"Slasher {mode} health endpoint listening on 127.0.0.1:{server.server_port}", flush=True)
        server.serve_forever()


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit(0)
