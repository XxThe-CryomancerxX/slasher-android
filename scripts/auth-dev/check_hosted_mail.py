"""Print read-only, redacted account-mail diagnostics on the beta host."""

from contextlib import closing
import hmac
import json
from pathlib import Path
import sqlite3
import time


def summarize(data, now):
    config = json.loads((data / "config.json").read_text(encoding="utf-8"))
    key = (data / "auth.key").read_bytes()
    slot = int(now) // 900

    with closing(sqlite3.connect((data / "accounts.sqlite3").as_uri() + "?mode=ro", uri=True)) as db:
        def used(email, action, window):
            identity = hmac.digest(key, email.encode("utf-8"), "sha256").hex()
            row = db.execute(
                "SELECT used FROM throttles WHERE identity=? AND action=? AND slot=?",
                (identity, action, window),
            ).fetchone()
            return row[0] if row else 0

        print("Mail requests, current and previous 15-minute windows:",
              used("", "mail", slot), used("", "mail", slot - 1))
        for number, email in enumerate(config["recipients"], start=1):
            account = db.execute("SELECT id, verified FROM accounts WHERE email=?", (email,)).fetchone()
            state = "missing" if not account else "verified" if account[1] else "unverified"
            challenge = None
            if account:
                challenge = db.execute(
                    "SELECT sent, expires, resends FROM challenges "
                    "WHERE account=? AND purpose='register' ORDER BY sent DESC LIMIT 1",
                    (account[0],),
                ).fetchone()
            print(f"Inbox {number}: {state}; signup requests this window: {used(email, 'register', slot)}")
            if challenge:
                sent, expires, resends = challenge
                status = "active" if expires > now else "expired"
                print(f"Signup challenge: {status}; last issued {max(0, int(now) - sent)} seconds ago;"
                      f" resend count: {resends}")
            else:
                print("Signup challenge: none")


if __name__ == "__main__":
    try:
        summarize(Path.home() / ".slasher-beta", time.time())
    except (OSError, ValueError, sqlite3.Error, KeyError):
        raise SystemExit("Could not read the hosted beta config or database. Check the setup directory.") from None
