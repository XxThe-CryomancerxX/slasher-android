"""Loopback-only HTTPS fixture for the Android hosted-library lifecycle test."""

import argparse
from pathlib import Path
import secrets
import ssl
import tempfile
from threading import Lock

from accounts import Accounts
from server import AccountHandler, make_server
from slasher_hosted import DisabledMail


class SyncFixtureHandler(AccountHandler):
    def respond(self, status, body):
        if self.path == "/v1/library/sync" and status == 200 and any(
                op.get("payload", {}).get("name") == "Sync fixture playlist"
                for op in body.get("operations", [])):
            with self.server.fixture_lock:
                if self.server.fail_after_commit:
                    self.server.fail_after_commit = False
                    print("FIXTURE_SYNC_SAVED_THEN_RETURNED_503", flush=True)
                    return super().respond(503, {"error": "busy"})
        return super().respond(status, body)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--certificate", required=True)
    parser.add_argument("--key", required=True)
    args = parser.parse_args()
    tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    tls.minimum_version = ssl.TLSVersion.TLSv1_2
    tls.load_cert_chain(args.certificate, args.key)
    with tempfile.TemporaryDirectory(prefix="slasher-sync-fixture-") as directory:
        accounts = Accounts(Path(directory) / "accounts.sqlite3", secrets.token_bytes(32), DisabledMail())
        for name in ("fixture-sync.owner", "fixture-sync.other"):
            accounts.register_username(name, "slasher synthetic fixture password")
        with make_server(accounts, 0, tls, mode="slasher") as server:
            server.RequestHandlerClass = SyncFixtureHandler
            server.fixture_lock = Lock()
            server.fail_after_commit = True
            print(f"FIXTURE_HTTPS_PORT={server.server_port}", flush=True)
            server.serve_forever()


if __name__ == "__main__":
    main()
