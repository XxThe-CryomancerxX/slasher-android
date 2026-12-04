"""Slasher internal account service for a managed HTTPS WSGI host."""

from email.message import Message as Headers
from http import HTTPStatus
import json
import os
from pathlib import Path
import re
import secrets
import stat
import sys
from urllib.error import HTTPError, URLError
from urllib.request import HTTPRedirectHandler, Request, build_opener

from accounts import Accounts
from server import AccountRequest, json_response

MAILBOX = re.compile(r"[a-z0-9_+.%\-]+@[a-z0-9.\-]+\.[a-z]{2,63}")


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, msg, headers, newurl):
        return None


RESEND = build_opener(NoRedirect())


class DisabledMail:
    def allows(self, recipient):
        return False

    def send(self, message):
        raise OSError("Email login is disabled")


class ResendMail:
    def __init__(self, api_key, from_email, recipients):
        if not isinstance(api_key, str) or not re.fullmatch(r"re_[A-Za-z0-9_\-]{1,256}", api_key):
            raise ValueError("Configure a Resend sending key")
        if not isinstance(from_email, str) or not MAILBOX.fullmatch(from_email):
            raise ValueError("Configure a valid sender address")
        if (not isinstance(recipients, list) or not 1 <= len(recipients) <= 20
                or any(not isinstance(email, str) or not MAILBOX.fullmatch(email)
                       or len(email) > 254 or email.endswith((".invalid", ".test", ".example", ".localhost"))
                       for email in recipients)):
            raise ValueError("Configure 1 to 20 lowercase test inbox addresses")
        if from_email.endswith("@resend.dev") and len(recipients) != 1:
            raise ValueError("Resend's test sender requires one recipient")
        self._key = api_key
        self._from = from_email
        self._recipients = frozenset(recipients)

    def allows(self, recipient):
        return recipient in self._recipients

    def send(self, message):
        if not self.allows(message.recipient):
            raise OSError("Recipient is outside the hosted test allowlist")
        payload = {"from": f"Slasher <{self._from}>", "to": [message.recipient],
                   "subject": message.subject, "text": message.text()}
        request = Request("https://api.resend.com/emails", data=json.dumps(payload).encode("utf-8"),
                          headers={"Authorization": f"Bearer {self._key}",
                                   "Content-Type": "application/json", "User-Agent": "Slasher-Accounts/4.0.1"})
        try:
            with RESEND.open(request, timeout=8) as reply:
                if not 200 <= reply.status < 300:
                    raise HTTPError(request.full_url, reply.status, "", None, None)
        except HTTPError as failure:
            print(f"Slasher account email failed: Resend HTTP {failure.code}.",
                  file=sys.stderr, flush=True)
            failure.close()
            raise
        except TimeoutError:
            print("Slasher account email failed: connection timed out.", file=sys.stderr, flush=True)
            raise
        except URLError as failure:
            reason = "connection timed out" if isinstance(failure.reason, TimeoutError) else "connection failed"
            print(f"Slasher account email failed: {reason}.", file=sys.stderr, flush=True)
            raise
        except OSError:
            print("Slasher account email failed: network error.", file=sys.stderr, flush=True)
            raise


def create_application(accounts):
    def application(environ, start_response):
        if environ.get("wsgi.url_scheme") != "https":
            status, body = 426, {"error": "https_required"}
        else:
            headers = Headers()
            for key, name in (("CONTENT_LENGTH", "Content-Length"), ("CONTENT_TYPE", "Content-Type"),
                              ("HTTP_AUTHORIZATION", "Authorization"), ("HTTP_TRANSFER_ENCODING", "Transfer-Encoding")):
                if environ.get(key):
                    headers[name] = environ[key]
            request = AccountRequest(accounts, "slasher", False, environ["REQUEST_METHOD"],
                                     environ["PATH_INFO"], headers, environ["wsgi.input"])
            status, body = request.execute()
        binary, headers = json_response(body)
        start_response(f"{status} {HTTPStatus(status).phrase}", headers)
        return [binary]

    return application


def make_application(config_file):
    config_file = Path(config_file)
    if not config_file.is_file() or stat.S_IMODE(config_file.stat().st_mode) & 0o077:
        raise ValueError("Hosted config must exist and be readable only by its owner")
    data = config_file.parent
    if stat.S_IMODE(data.stat().st_mode) & 0o077:
        raise ValueError("Hosted data directory must be private (chmod 700)")
    try:
        config = json.loads(config_file.read_text(encoding="utf-8"))
    except (UnicodeError, ValueError):
        raise ValueError("Hosted config is not valid JSON") from None
    if not isinstance(config, dict):
        raise ValueError("Hosted config must be a JSON object")
    mail = (DisabledMail() if config.get("email_enabled") is False else
            ResendMail(config.get("api_key"), config.get("from_email"), config.get("recipients")))
    key_file = data / "auth.key"
    try:
        with os.fdopen(os.open(key_file, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "wb") as writer:
            writer.write(secrets.token_bytes(32))
    except FileExistsError:
        pass
    if stat.S_IMODE(key_file.stat().st_mode) & 0o077:
        raise ValueError("Hosted auth key must be private (chmod 600)")
    return create_application(Accounts(data / "accounts.sqlite3", key_file.read_bytes(), mail, delivery_limit=5))
