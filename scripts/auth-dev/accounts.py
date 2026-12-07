"""Account contract reference for controlled staging tests."""

from contextlib import contextmanager
from dataclasses import dataclass
import hashlib
import hmac
import re
import secrets
import sqlite3
import time

from social import initialize_social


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
            "enable_2fa": "Turn on Slasher two-step verification",
            "disable_2fa": "Turn off Slasher two-step verification",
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

    def allows(self, recipient):
        return bool(re.fullmatch(r"[a-z0-9._+\-]+@[a-z0-9.-]+\.invalid", recipient))

    def send(self, message):
        if self.fail:
            raise OSError("Test delivery unavailable")
        self.messages.append(message)


class Accounts:
    SECURITY_PURPOSES = {"enable_2fa": True, "disable_2fa": False}
    CODE_TTL = 300
    RESEND_AFTER = 60
    MAX_ATTEMPTS = 5
    ACCESS_TTL = 900
    SESSION_TTL = 30 * 24 * 60 * 60

    def __init__(self, database, secret, mail, clock=time.time, *, delivery_limit=None):
        if len(secret) < 32:
            raise ValueError("Supply at least 32 bytes of key material")
        self.database, self.secret, self.mail, self.clock = database, secret, mail, clock
        self.delivery_limit = delivery_limit
        self.dummy_password = self._password("placeholder password", secrets.token_bytes(16))
        with self._transaction() as db:
            db.execute("""CREATE TABLE IF NOT EXISTS accounts (
                id TEXT PRIMARY KEY, email TEXT NOT NULL UNIQUE, password BLOB NOT NULL, salt BLOB NOT NULL,
                verified INTEGER NOT NULL DEFAULT 0)""")
            if not any(row["name"] == "two_factor" for row in db.execute("PRAGMA table_info(accounts)")):
                db.execute("ALTER TABLE accounts ADD COLUMN two_factor INTEGER NOT NULL DEFAULT 1")
            if not any(row["name"] == "username" for row in db.execute("PRAGMA table_info(accounts)")):
                db.execute("ALTER TABLE accounts ADD COLUMN username TEXT")
                db.execute("ALTER TABLE accounts ADD COLUMN recovery_digest BLOB")
            db.execute("CREATE UNIQUE INDEX IF NOT EXISTS accounts_username ON accounts(username)")
            db.execute("""CREATE TABLE IF NOT EXISTS challenges (
                id TEXT PRIMARY KEY, account TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
                purpose TEXT NOT NULL, digest BLOB NOT NULL, expires INTEGER NOT NULL,
                attempted INTEGER NOT NULL DEFAULT 0, sent INTEGER NOT NULL, resends INTEGER NOT NULL DEFAULT 0)""")
            db.execute("""CREATE TABLE IF NOT EXISTS sessions (
                digest TEXT PRIMARY KEY, account TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
                expires INTEGER NOT NULL)""")
            db.execute("""CREATE TABLE IF NOT EXISTS session_access (
                family TEXT PRIMARY KEY,
                digest TEXT NOT NULL UNIQUE REFERENCES sessions(digest) ON DELETE CASCADE)""")
            db.execute("""CREATE TABLE IF NOT EXISTS refresh_tokens (
                digest TEXT PRIMARY KEY, family TEXT NOT NULL,
                account TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
                expires INTEGER NOT NULL, used INTEGER NOT NULL DEFAULT 0)""")
            db.execute("""CREATE TABLE IF NOT EXISTS throttles (
                identity TEXT NOT NULL, action TEXT NOT NULL, slot INTEGER NOT NULL, used INTEGER NOT NULL,
                PRIMARY KEY(identity, action, slot))""")
            initialize_social(db)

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

    def _email(self, email):
        value = email.strip().lower()
        if len(value) > 254 or value.endswith("@username.slasher.invalid") or not self.mail.allows(value):
            raise ValueError("Use an email address accepted by the Slasher server")
        return value

    @staticmethod
    def _password(password, salt):
        if not 12 <= len(password) <= 256:
            raise ValueError("Use a password of 12 to 256 characters")
        return hashlib.scrypt(password.encode(), salt=salt, n=2**15, r=8, p=3,
                              maxmem=64 * 1024 * 1024, dklen=32)

    def _permit(self, db, email, action, limit=6):
        slot = int(self.clock()) // 900
        identity = self._digest(email).hex()
        db.execute("DELETE FROM throttles WHERE slot<?", (slot - 1,))
        db.execute("""INSERT INTO throttles VALUES (?,?,?,1)
                      ON CONFLICT(identity,action,slot) DO UPDATE SET used=used+1""", (identity, action, slot))
        return db.execute("SELECT used FROM throttles WHERE identity=? AND action=? AND slot=?",
                          (identity, action, slot)).fetchone()["used"] <= limit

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
        return Message(account["email"], purpose, code, self.CODE_TTL)

    def _deliver(self, message):
        if self.delivery_limit is not None:
            with self._transaction() as db:
                if not self._permit(db, "", "mail", self.delivery_limit):
                    return
        try:
            self.mail.send(message)
        except OSError:
            # Keep the challenge and its limits. A mailbox can retry if delivery failed.
            pass

    def register(self, email, password, *, two_factor=True):
        email = self._email(email)
        challenge = secrets.token_urlsafe(32)
        salt = secrets.token_bytes(16)
        digest = self._password(password, salt)
        with self._transaction() as db:
            if not self._permit(db, email, "register"):
                return challenge
            db.execute("""INSERT OR IGNORE INTO accounts(id,email,password,salt) VALUES(?,?,?,?)""",
                       (secrets.token_urlsafe(24), email, digest, salt))
            account = db.execute("SELECT id,email,verified FROM accounts WHERE email=?", (email,)).fetchone()
            if account["verified"]:
                return challenge
            db.execute("UPDATE accounts SET password=?,salt=?,two_factor=? WHERE id=?",
                       (digest, salt, two_factor, account["id"]))
            db.execute("DELETE FROM challenges WHERE account=? AND purpose='register'", (account["id"],))
            message = self._issue(db, challenge, account, "register")
        self._deliver(message)
        return challenge

    @staticmethod
    def _username(value):
        value = value.strip().lower()
        if not re.fullmatch(r"[a-z0-9][a-z0-9_.-]{2,31}", value):
            raise ValueError("Invalid username")
        return value

    def _recovery(self):
        code = secrets.token_urlsafe(32)
        return code, self._digest("recovery:" + code)

    def register_username(self, username, password):
        username = self._username(username)
        with self._transaction() as db:
            if not self._permit(db, "", "username-register", 24):
                raise RegistrationLimit()
            if db.execute("SELECT 1 FROM accounts WHERE username=?", (username,)).fetchone():
                return None
            if db.execute("SELECT count(*) FROM accounts WHERE username IS NOT NULL").fetchone()[0] >= 1000:
                raise RegistrationLimit()
            account = secrets.token_urlsafe(24)
            salt = secrets.token_bytes(16)
            code, digest = self._recovery()
            db.execute("""INSERT INTO accounts(id,email,password,salt,verified,two_factor,username,recovery_digest)
                          VALUES(?,?,?,?,1,0,?,?)""",
                       (account, account + "@username.slasher.invalid", self._password(password, salt),
                        salt, username, digest))
            return {**self._new_session(db, account), "recoveryCode": code}

    def login_username(self, username, password):
        username = self._username(username)
        with self._transaction() as db:
            if not self._permit(db, username, "username-login"):
                return None
            row = db.execute("SELECT * FROM accounts WHERE username=?", (username,)).fetchone()
            salt = row["salt"] if row else b"local-test-dummy"
            expected = row["password"] if row else self.dummy_password
            if not hmac.compare_digest(self._password(password, salt), expected) or not row:
                return None
            return self._new_session(db, row["id"])

    def link_username(self, token, username, password):
        username = self._username(username)
        with self._transaction() as db:
            row = self._authenticated_account(db, token)
            if (not row or row["username"] or not row["verified"]
                    or not self._permit(db, row["id"], "username-link")
                    or not hmac.compare_digest(self._password(password, row["salt"]), row["password"])):
                return None
            if db.execute("SELECT 1 FROM accounts WHERE username=?", (username,)).fetchone():
                raise UsernameTaken()
            code, digest = self._recovery()
            db.execute("UPDATE accounts SET username=?, recovery_digest=?, two_factor=0 WHERE id=?",
                       (username, digest, row["id"]))
            self._revoke_account(db, row["id"])
            return {**self._new_session(db, row["id"]), "recoveryCode": code}

    def reset_username(self, username, code, password):
        username = self._username(username)
        if not re.fullmatch(r"[A-Za-z0-9_-]{43}", code):
            return None
        with self._transaction() as db:
            if not self._permit(db, username, "username-recover"):
                return None
            row = db.execute("SELECT id,recovery_digest FROM accounts WHERE username=?", (username,)).fetchone()
            if not row or not hmac.compare_digest(self._digest("recovery:" + code), row["recovery_digest"]):
                return None
            salt = secrets.token_bytes(16)
            replacement, digest = self._recovery()
            db.execute("UPDATE accounts SET password=?,salt=?,recovery_digest=? WHERE id=?",
                       (self._password(password, salt), salt, digest, row["id"]))
            self._revoke_account(db, row["id"])
            return {**self._new_session(db, row["id"]), "recoveryCode": replacement}

    def replace_recovery_code(self, token, password):
        with self._transaction() as db:
            row = self._authenticated_account(db, token)
            if (not row or not row["username"] or not self._permit(db, row["id"], "recovery-replace")
                    or not hmac.compare_digest(self._password(password, row["salt"]), row["password"])):
                return None
            code, digest = self._recovery()
            db.execute("UPDATE accounts SET recovery_digest=? WHERE id=?", (digest, row["id"]))
            return code

    def login(self, email, password, *, session_response=False):
        return self._start(email, "login", password, session_response=session_response)

    def recover(self, email):
        return self._start(email, "recover")

    def _start(self, email, purpose, password=None, *, session_response=False):
        email = self._email(email)
        challenge = secrets.token_urlsafe(32)
        with self._transaction() as db:
            if not self._permit(db, email, purpose):
                return None if session_response else challenge
            account = db.execute("SELECT * FROM accounts WHERE email=?", (email,)).fetchone()
            authenticated = True
            if purpose == "login":
                salt = account["salt"] if account else b"local-test-dummy"
                expected = account["password"] if account else self.dummy_password
                authenticated = hmac.compare_digest(self._password(password, salt), expected)
            if not account or account["username"] or not account["verified"] or not authenticated:
                return None if session_response else challenge
            if purpose == "login" and session_response and not account["two_factor"]:
                return self._new_session(db, account["id"])
            message = self._issue(db, challenge, account, purpose)
        self._deliver(message)
        return challenge

    def resend(self, challenge):
        with self._transaction() as db:
            row = db.execute("""SELECT c.*, a.email FROM challenges c
                                JOIN accounts a ON a.id=c.account WHERE c.id=?""", (challenge,)).fetchone()
            now = int(self.clock())
            if (not row or row["sent"] + self.RESEND_AFTER > now or row["expires"] <= now
                    or row["attempted"] >= self.MAX_ATTEMPTS or row["resends"] >= 3
                    or not self.mail.allows(row["email"])
                    or not self._permit(db, row["email"], "resend")):
                return
            code = f"{secrets.randbelow(1_000_000):06d}"
            digest = self._code_hash(challenge, row["purpose"], code)
            while hmac.compare_digest(digest, row["digest"]):
                code = f"{secrets.randbelow(1_000_000):06d}"
                digest = self._code_hash(challenge, row["purpose"], code)
            db.execute("UPDATE challenges SET digest=?,expires=?,sent=?,resends=resends+1 WHERE id=?",
                       (digest, now + self.CODE_TTL, now, challenge))
            message = Message(row["email"], row["purpose"], code, self.CODE_TTL)
        self._deliver(message)

    def _consume(self, db, challenge, purpose, code, *, owner=None):
        row = db.execute("""SELECT c.*,a.email FROM challenges c JOIN accounts a ON a.id=c.account
                            WHERE c.id=? AND c.purpose=?""", (challenge, purpose)).fetchone()
        if (not row or (owner is not None and row["account"] != owner)
                or not self.mail.allows(row["email"]) or row["expires"] <= self.clock()
                or row["attempted"] >= self.MAX_ATTEMPTS):
            return None
        matches = re.fullmatch(r"\d{6}", code) and hmac.compare_digest(
            self._code_hash(challenge, purpose, code), row["digest"])
        if not matches:
            db.execute("UPDATE challenges SET attempted=attempted+1 WHERE id=?", (challenge,))
            return None
        db.execute("DELETE FROM challenges WHERE id=?", (challenge,))
        return row["account"]

    def challenge_purpose(self, challenge):
        with self._transaction() as db:
            row = db.execute("SELECT purpose FROM challenges WHERE id=? AND expires>?",
                             (challenge, self.clock())).fetchone()
            return row["purpose"] if row else None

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
            return self._new_session(db, account)

    def _new_session(self, db, account):
        now = int(self.clock())
        db.execute("DELETE FROM sessions WHERE expires<=?", (now,))
        db.execute("DELETE FROM refresh_tokens WHERE expires<=?", (now,))
        return self._issue_session(db, account, secrets.token_urlsafe(24),
                                   now, now + self.SESSION_TTL)

    def _issue_session(self, db, account, family, now, expires):
        access, refresh = (secrets.token_urlsafe(32) for _ in range(2))
        access_expires = min(now + self.ACCESS_TTL, expires)
        access_digest = self._digest(access).hex()
        db.execute("INSERT INTO sessions(digest,account,expires) VALUES(?,?,?)",
                   (access_digest, account, access_expires))
        db.execute("INSERT INTO session_access(family,digest) VALUES(?,?)", (family, access_digest))
        db.execute("INSERT INTO refresh_tokens(digest,family,account,expires) VALUES(?,?,?,?)",
                   (self._digest(refresh).hex(), family, account, expires))
        profile = db.execute("SELECT id,email,two_factor,username FROM accounts WHERE id=?", (account,)).fetchone()
        return {"accessToken": access, "refreshToken": refresh,
                "expiresIn": access_expires - now, "profile": self._public_profile(profile)}

    def refresh(self, token):
        digest = self._digest(token).hex()
        with self._transaction() as db:
            now = int(self.clock())
            row = db.execute("""SELECT r.*,a.email,a.username FROM refresh_tokens r JOIN accounts a ON a.id=r.account
                                WHERE r.digest=?""", (digest,)).fetchone()
            if not row or row["expires"] <= now:
                return None
            family = row["family"]
            if row["used"] or not (row["username"] or self.mail.allows(row["email"])):
                self._revoke_family(db, family)
                return None
            db.execute("UPDATE refresh_tokens SET used=1 WHERE digest=?", (digest,))
            self._revoke_access(db, family)
            return self._issue_session(db, row["account"], family, now, row["expires"])

    @staticmethod
    def _revoke_access(db, family):
        db.execute("DELETE FROM sessions WHERE digest=(SELECT digest FROM session_access WHERE family=?)", (family,))

    def _revoke_family(self, db, family):
        self._revoke_access(db, family)
        db.execute("DELETE FROM refresh_tokens WHERE family=?", (family,))

    def reset_password(self, challenge, code, password):
        salt = secrets.token_bytes(16)
        digest = self._password(password, salt)
        with self._transaction() as db:
            account = self._consume(db, challenge, "recover", code)
            if not account:
                return False
            db.execute("UPDATE accounts SET password=?,salt=? WHERE id=?", (digest, salt, account))
            self._revoke_account(db, account)
            return True

    @staticmethod
    def _revoke_account(db, account):
        db.execute("DELETE FROM sessions WHERE account=?", (account,))
        db.execute("DELETE FROM refresh_tokens WHERE account=?", (account,))
        db.execute("DELETE FROM challenges WHERE account=?", (account,))

    def _authenticated_account(self, db, token):
        row = db.execute("""SELECT a.* FROM sessions s JOIN accounts a ON a.id=s.account
                            WHERE s.digest=? AND s.expires>?""",
                         (self._digest(token).hex(), self.clock())).fetchone()
        return row if row and (row["username"] or self.mail.allows(row["email"])) else None

    @staticmethod
    def _public_profile(row):
        if row["username"]:
            return {"id": row["id"], "username": row["username"]}
        return {"id": row["id"], "email": row["email"], "twoFactor": bool(row["two_factor"])}

    def request_security_change(self, token, password, two_factor):
        purpose = "enable_2fa" if two_factor else "disable_2fa"
        challenge = secrets.token_urlsafe(32)
        with self._transaction() as db:
            row = self._authenticated_account(db, token)
            if not row or row["username"] or not self._permit(db, row["email"], "security"):
                return None
            if not hmac.compare_digest(self._password(password, row["salt"]), row["password"]):
                return None
            db.execute("DELETE FROM challenges WHERE account=? AND purpose IN ('enable_2fa','disable_2fa')",
                       (row["id"],))
            message = self._issue(db, challenge, row, purpose)
        self._deliver(message)
        return challenge

    def confirm_security_change(self, token, challenge, purpose, code):
        with self._transaction() as db:
            row = self._authenticated_account(db, token)
            if not row:
                return None
            account = self._consume(db, challenge, purpose, code, owner=row["id"])
            if not account:
                return None
            db.execute("UPDATE accounts SET two_factor=? WHERE id=?", (self.SECURITY_PURPOSES[purpose], account))
            self._revoke_account(db, account)
            return self._new_session(db, account)

    def profile(self, token):
        with self._transaction() as db:
            row = self._authenticated_account(db, token)
            return self._public_profile(row) if row else None

    def logout(self, token, *, refresh=False):
        digest = self._digest(token).hex()
        with self._transaction() as db:
            query = ("SELECT family FROM refresh_tokens WHERE digest=? AND expires>?" if refresh else
                     """SELECT a.family FROM sessions s LEFT JOIN session_access a ON a.digest=s.digest
                        WHERE s.digest=? AND s.expires>?""")
            row = db.execute(query, (digest, self.clock())).fetchone()
            if row and row["family"]:
                self._revoke_family(db, row["family"])
            elif row:
                db.execute("DELETE FROM sessions WHERE digest=?", (digest,))


class RegistrationLimit(Exception):
    pass


class UsernameTaken(Exception):
    pass
