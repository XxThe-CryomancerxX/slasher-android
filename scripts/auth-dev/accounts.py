"""Local account contract reference. Uses test recipients and an in-memory outbox."""

from contextlib import contextmanager
from dataclasses import dataclass
import hashlib
import hmac
import re
import secrets
import sqlite3
import time


@dataclass(repr=False, frozen=True)
class Message:
    recipient: str
    purpose: str
    code: str
    expires_in: int

    @property
    def subject(self):
        return {
            "register": "Verify your Slasher email",
            "login": "Your Slasher sign-in code",
            "recover": "Reset your Slasher password",
        }[self.purpose]

    def text(self):
        return (f"Slasher\n\n{self.subject}\n\n{self.code}\n\n"
                f"This code expires in {self.expires_in // 60} minutes. Keep it private.\n"
                "If you did not request this, you can ignore this message.")


class MemoryMail:
    """An isolated test adapter. Messages are available only to the calling test."""

    def __init__(self):
        self.messages = []
        self.fail = False

    def send(self, message):
        if self.fail:
            raise OSError("Test delivery unavailable")
        self.messages.append(message)


class Accounts:
    CODE_TTL = 300
    RESEND_AFTER = 60
    MAX_ATTEMPTS = 5

    def __init__(self, database, secret, mail, clock=time.time):
        if len(secret) < 32 or not isinstance(mail, MemoryMail):
            raise ValueError("Supply a test outbox and at least 32 bytes of key material")
        self.database, self.secret, self.mail, self.clock = database, secret, mail, clock
        self.dummy_password = self._password("placeholder password", secrets.token_bytes(16))
        with self._transaction() as db:
            db.execute("""CREATE TABLE IF NOT EXISTS accounts (
                id TEXT PRIMARY KEY, email TEXT NOT NULL UNIQUE, password BLOB NOT NULL, salt BLOB NOT NULL,
                verified INTEGER NOT NULL DEFAULT 0)""")
            db.execute("""CREATE TABLE IF NOT EXISTS challenges (
                id TEXT PRIMARY KEY, account TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
                purpose TEXT NOT NULL, digest BLOB NOT NULL, expires INTEGER NOT NULL,
                attempted INTEGER NOT NULL DEFAULT 0, sent INTEGER NOT NULL, resends INTEGER NOT NULL DEFAULT 0)""")
            db.execute("""CREATE TABLE IF NOT EXISTS sessions (
                digest TEXT PRIMARY KEY, account TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
                expires INTEGER NOT NULL)""")
            db.execute("""CREATE TABLE IF NOT EXISTS throttles (
                identity TEXT NOT NULL, action TEXT NOT NULL, slot INTEGER NOT NULL, used INTEGER NOT NULL,
                PRIMARY KEY(identity, action, slot))""")

    @contextmanager
    def _transaction(self):
        db = sqlite3.connect(self.database)
        db.row_factory = sqlite3.Row
        try:
            db.execute("PRAGMA foreign_keys=ON")
            db.execute("BEGIN IMMEDIATE")
            with db:
                yield db
        finally:
            db.close()

    @staticmethod
    def _email(email):
        value = email.strip().lower()
        if len(value) > 254 or not re.fullmatch(r"[a-z0-9._+\-]+@[a-z0-9.-]+\.invalid", value):
            raise ValueError("The local harness accepts .invalid email addresses only")
        return value

    @staticmethod
    def _password(password, salt):
        if not 12 <= len(password) <= 256:
            raise ValueError("Use a password of 12 to 256 characters")
        return hashlib.scrypt(password.encode(), salt=salt, n=2**15, r=8, p=3,
                              maxmem=64 * 1024 * 1024, dklen=32)

    def _permit(self, db, email, action):
        slot = int(self.clock()) // 900
        identity = self._digest(email).hex()
        db.execute("DELETE FROM throttles WHERE slot<?", (slot - 1,))
        db.execute("""INSERT INTO throttles VALUES (?,?,?,1)
                      ON CONFLICT(identity,action,slot) DO UPDATE SET used=used+1""", (identity, action, slot))
        return db.execute("SELECT used FROM throttles WHERE identity=? AND action=? AND slot=?",
                          (identity, action, slot)).fetchone()["used"] <= 6

    def _digest(self, value):
        return hmac.digest(self.secret, value.encode(), "sha256")

    def _code_hash(self, challenge, purpose, code):
        return self._digest(f"otp:{purpose}:{challenge}:{code}")

    def _issue(self, db, challenge, account, purpose):
        now = int(self.clock())
        code = f"{secrets.randbelow(1_000_000):06d}"
        db.execute("DELETE FROM challenges WHERE expires<=?", (now,))
        db.execute("INSERT INTO challenges(id,account,purpose,digest,expires,sent) VALUES(?,?,?,?,?,?)",
                   (challenge, account["id"], purpose, self._code_hash(challenge, purpose, code), now + self.CODE_TTL, now))
        self.mail.send(Message(account["email"], purpose, code, self.CODE_TTL))

    def register(self, email, password):
        email = self._email(email)
        challenge = secrets.token_urlsafe(32)
        salt = secrets.token_bytes(16)
        digest = self._password(password, salt)
        try:
            with self._transaction() as db:
                if self._permit(db, email, "register"):
                    account = {"id": secrets.token_urlsafe(24), "email": email}
                    result = db.execute("INSERT OR IGNORE INTO accounts(id,email,password,salt) VALUES(?,?,?,?)",
                                        (account["id"], email, digest, salt))
                    if result.rowcount:
                        self._issue(db, challenge, account, "register")
        except OSError:
            pass
        return challenge

    def login(self, email, password):
        return self._start(email, "login", password)

    def recover(self, email):
        return self._start(email, "recover")

    def _start(self, email, purpose, password=None):
        email = self._email(email)
        challenge = secrets.token_urlsafe(32)
        try:
            with self._transaction() as db:
                if not self._permit(db, email, purpose):
                    return challenge
                account = db.execute("SELECT * FROM accounts WHERE email=?", (email,)).fetchone()
                authenticated = True
                if purpose == "login":
                    salt = account["salt"] if account else b"local-test-dummy"
                    expected = account["password"] if account else self.dummy_password
                    authenticated = hmac.compare_digest(self._password(password, salt), expected)
                if account and account["verified"] and authenticated:
                    self._issue(db, challenge, account, purpose)
        except OSError:
            pass
        return challenge

    def resend(self, challenge):
        try:
            with self._transaction() as db:
                row = db.execute("""SELECT c.*, a.email FROM challenges c
                                    JOIN accounts a ON a.id=c.account WHERE c.id=?""", (challenge,)).fetchone()
                now = int(self.clock())
                if (not row or row["sent"] + self.RESEND_AFTER > now or row["expires"] <= now
                        or row["attempted"] >= self.MAX_ATTEMPTS or row["resends"] >= 3
                        or not self._permit(db, row["email"], "resend")):
                    return
                code = f"{secrets.randbelow(1_000_000):06d}"
                digest = self._code_hash(challenge, row["purpose"], code)
                while hmac.compare_digest(digest, row["digest"]):
                    code = f"{secrets.randbelow(1_000_000):06d}"
                    digest = self._code_hash(challenge, row["purpose"], code)
                db.execute("UPDATE challenges SET digest=?,expires=?,sent=?,resends=resends+1 WHERE id=?",
                           (digest, now + self.CODE_TTL, now, challenge))
                self.mail.send(Message(row["email"], row["purpose"], code, self.CODE_TTL))
        except OSError:
            pass

    def _consume(self, db, challenge, purpose, code):
        row = db.execute("SELECT * FROM challenges WHERE id=? AND purpose=?", (challenge, purpose)).fetchone()
        if not row or row["expires"] <= self.clock() or row["attempted"] >= self.MAX_ATTEMPTS:
            return None
        matches = re.fullmatch(r"\d{6}", code) and hmac.compare_digest(
            self._code_hash(challenge, purpose, code), row["digest"])
        if not matches:
            db.execute("UPDATE challenges SET attempted=attempted+1 WHERE id=?", (challenge,))
            return None
        db.execute("DELETE FROM challenges WHERE id=?", (challenge,))
        return row["account"]

    def verify_registration(self, challenge, code):
        with self._transaction() as db:
            account = self._consume(db, challenge, "register", code)
            if not account:
                return False
            db.execute("UPDATE accounts SET verified=1 WHERE id=?", (account,))
            return True

    def verify_login(self, challenge, code):
        with self._transaction() as db:
            account = self._consume(db, challenge, "login", code)
            if not account:
                return None
            token = secrets.token_urlsafe(32)
            db.execute("DELETE FROM sessions WHERE expires<=?", (self.clock(),))
            db.execute("INSERT INTO sessions VALUES (?,?,?)",
                       (self._digest(token).hex(), account, int(self.clock()) + 900))
            return token

    def reset_password(self, challenge, code, password):
        salt = secrets.token_bytes(16)
        digest = self._password(password, salt)
        with self._transaction() as db:
            account = self._consume(db, challenge, "recover", code)
            if not account:
                return False
            db.execute("UPDATE accounts SET password=?,salt=? WHERE id=?", (digest, salt, account))
            db.execute("DELETE FROM sessions WHERE account=?", (account,))
            db.execute("DELETE FROM challenges WHERE account=?", (account,))
            return True

    def profile(self, token):
        with self._transaction() as db:
            row = db.execute("""SELECT a.id,a.email FROM sessions s JOIN accounts a ON a.id=s.account
                                WHERE s.digest=? AND s.expires>?""",
                             (self._digest(token).hex(), self.clock())).fetchone()
            return dict(row) if row else None

    def logout(self, token):
        with self._transaction() as db:
            db.execute("DELETE FROM sessions WHERE digest=?", (self._digest(token).hex(),))
