import base64
from concurrent.futures import ThreadPoolExecutor
import io
import json
from pathlib import Path
import secrets
import tempfile
from threading import Thread
import unittest
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from wsgiref.simple_server import WSGIRequestHandler, make_server

from PIL import Image

from accounts import Accounts, MemoryMail
from library_sync import LibrarySync
from slasher_hosted import create_application


DEFAULT_AVATAR = "preset:default"
UNAVAILABLE = (404, {"error": "social_unavailable"})
OK = (200, {"ok": True})
JPEG_PREFIX = "data:image/jpeg;base64,"


class QuietHandler(WSGIRequestHandler):
    def log_message(self, format, *args):
        pass


class SocialTests(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.accounts = Accounts(Path(temporary.name) / "db", secrets.token_bytes(32), MemoryMail())
        self.app = create_application(self.accounts)
        self.alice = self.register("alice")
        self.bob = self.register("bobby")

    def register(self, username):
        return self.accounts.register_username(username, "a disposable passphrase")["accessToken"]

    def call(self, token, action, **data):
        payload = json.dumps({"action": action, **data}).encode()
        environ = {
            "REQUEST_METHOD": "POST",
            "PATH_INFO": "/v1/social",
            "wsgi.url_scheme": "https",
            "wsgi.input": io.BytesIO(payload),
            "CONTENT_TYPE": "application/json",
            "CONTENT_LENGTH": str(len(payload)),
        }
        if token:
            environ["HTTP_AUTHORIZATION"] = "Bearer " + token
        response = []
        body = self.app(environ, lambda status, headers: response.append((status, dict(headers))))
        status, headers = response[0]
        self.assertEqual("no-store", headers["Cache-Control"])
        return int(status.split()[0]), json.loads(b"".join(body))

    def overview(self, token):
        status, body = self.call(token, "overview")
        self.assertEqual(200, status)
        return body

    def friend(self):
        self.assertEqual(OK, self.call(self.bob, "profile", allowRequests=True))
        self.assertEqual(OK, self.call(self.alice, "invite", username="bobby"))
        self.assertEqual(OK, self.call(self.bob, "accept", username="alice"))

    def test_overview_defaults_and_email_sessions(self):
        self.assertEqual((401, {"error": "unauthorized"}), self.call(None, "overview"))
        self.assertEqual((401, {"error": "unauthorized"}), self.call("a" * 43, "overview"))
        email, password = "old@slasher.invalid", "a disposable passphrase"
        challenge = self.accounts.register(email, password, two_factor=False)
        message = self.accounts.mail.messages[-1]
        self.assertTrue(self.accounts.verify_registration(challenge, message.code))
        legacy = self.accounts.login(email, password, session_response=True)["accessToken"]
        self.assertEqual((401, {"error": "unauthorized"}), self.call(legacy, "overview"))
        self.assertEqual({
            "profile": {"username": "alice", "displayName": "alice", "avatar": DEFAULT_AVATAR,
                        "shareListening": False, "allowRequests": False},
            "friends": [], "incoming": [], "outgoing": [], "blocked": [],
        }, self.overview(self.alice))
        self.assertEqual(UNAVAILABLE, self.call(self.alice, "invite", username="bobby"))
        self.assertEqual(UNAVAILABLE, self.call(self.alice, "invite", username="nobody"))
        self.assertEqual((400, {"error": "invalid_request"}), self.call(self.alice, "invite", username="bob*"))

    def test_invites_require_the_recipient_and_keep_pending_profiles_private(self):
        self.assertEqual(OK, self.call(self.bob, "profile", displayName="Bóbby",
                                      avatar="preset:moon", shareListening=True, allowRequests=True))
        self.assertEqual(UNAVAILABLE, self.call(self.alice, "invite", username="bob"))
        self.assertEqual(OK, self.call(self.alice, "invite", username="  BOBBY "))
        self.assertEqual(OK, self.call(self.alice, "invite", username="bobby"))
        self.assertEqual([{"username": "bobby", "displayName": "bobby", "avatar": DEFAULT_AVATAR}],
                         self.overview(self.alice)["outgoing"])
        self.assertEqual(["alice"], [profile["username"] for profile in self.overview(self.bob)["incoming"]])
        self.assertEqual(409, self.call(self.alice, "accept", username="bobby")[0])
        self.assertEqual(409, self.call(self.bob, "invite", username="alice")[0])
        self.assertEqual(UNAVAILABLE, self.call(self.alice, "taste", username="bobby"))
        self.assertEqual(OK, self.call(self.bob, "accept", username="alice"))
        self.assertEqual(OK, self.call(self.bob, "accept", username="alice"))
        alice = self.overview(self.alice)
        self.assertEqual([], alice["outgoing"])
        self.assertEqual([{"username": "bobby", "displayName": "Bóbby", "avatar": "preset:moon"}], alice["friends"])
        self.assertEqual([], self.overview(self.bob)["incoming"])
        self.assertEqual(OK, self.call(self.alice, "remove", username="bobby"))
        self.assertEqual([], self.overview(self.bob)["friends"])
        self.assertEqual(UNAVAILABLE, self.call(self.alice, "taste", username="bobby"))

    def test_cancel_decline_block_and_unblock_do_not_create_friendships(self):
        for token in (self.alice, self.bob):
            self.assertEqual(OK, self.call(token, "profile", allowRequests=True))
        self.assertEqual(UNAVAILABLE, self.call(self.alice, "block", username="bobby"))
        self.assertEqual(OK, self.call(self.alice, "invite", username="bobby"))
        self.assertEqual(409, self.call(self.alice, "decline", username="bobby")[0])
        self.assertEqual(409, self.call(self.bob, "cancel", username="alice")[0])
        self.assertEqual(OK, self.call(self.bob, "decline", username="alice"))
        self.assertEqual([], self.overview(self.alice)["outgoing"])
        self.assertEqual(OK, self.call(self.alice, "invite", username="bobby"))
        self.assertEqual(OK, self.call(self.alice, "cancel", username="bobby"))
        self.assertEqual([], self.overview(self.bob)["incoming"])
        self.friend()
        self.assertEqual(OK, self.call(self.bob, "block", username="alice"))
        self.assertEqual(OK, self.call(self.bob, "block", username="alice"))
        self.assertEqual(["alice"], [profile["username"] for profile in self.overview(self.bob)["blocked"]])
        other = self.overview(self.alice)
        self.assertEqual([], other["friends"])
        self.assertEqual([], other["blocked"])
        self.assertEqual(UNAVAILABLE, self.call(self.alice, "invite", username="bobby"))
        self.assertEqual(UNAVAILABLE, self.call(self.bob, "invite", username="alice"))
        self.assertEqual(OK, self.call(self.bob, "unblock", username="alice"))
        self.assertEqual([], self.overview(self.bob)["blocked"])
        self.assertEqual([], self.overview(self.bob)["friends"])
        self.assertEqual(OK, self.call(self.alice, "invite", username="bobby"))
        self.assertEqual(OK, self.call(self.bob, "block", username="alice"))
        self.assertEqual([], self.overview(self.alice)["outgoing"])
        self.assertEqual([], self.overview(self.bob)["incoming"])

    def test_simultaneous_crossed_invites_keep_one_pending_request(self):
        self.assertEqual(OK, self.call(self.alice, "profile", allowRequests=True))
        self.assertEqual(OK, self.call(self.bob, "profile", allowRequests=True))
        with ThreadPoolExecutor(max_workers=2) as workers:
            alice = workers.submit(self.call, self.alice, "invite", username="bobby")
            bob = workers.submit(self.call, self.bob, "invite", username="alice")
            self.assertCountEqual([200, 409], [alice.result()[0], bob.result()[0]])
        sender, receiver, name = (self.alice, self.bob, "alice") if alice.result() == OK else (
            self.bob, self.alice, "bobby")
        self.assertEqual([], self.overview(sender)["friends"])
        self.assertEqual([name], [profile["username"] for profile in self.overview(receiver)["incoming"]])
        self.assertEqual(OK, self.call(receiver, "accept", username=name))
        self.assertEqual(1, len(self.overview(sender)["friends"]))
        self.assertEqual(1, len(self.overview(receiver)["friends"]))

    def test_friend_cap_preserves_existing_relationships_and_pending_invites(self):
        for n in range(17):
            username = f"friend{n:02}"
            token = self.register(username)
            self.assertEqual(OK, self.call(token, "profile", allowRequests=True))
            self.assertEqual(OK, self.call(self.alice, "invite", username=username))
            status, _ = self.call(token, "accept", username="alice")
            self.assertEqual(200 if n < 16 else 429, status)
        overview = self.overview(self.alice)
        self.assertEqual(16, len(overview["friends"]))
        self.assertEqual("friend16", overview["outgoing"][0]["username"])
        self.assertEqual(OK, self.call(self.alice, "remove", username="friend00"))
        self.assertEqual(OK, self.call(token, "accept", username="alice"))
        self.assertEqual([], self.overview(self.alice)["outgoing"])

    def test_profile_accepts_real_jpeg_and_strips_metadata(self):
        source = io.BytesIO()
        exif = Image.Exif()
        exif[0x010e] = "private description"
        Image.new("RGB", (64, 64), "red").save(source, "JPEG", exif=exif)
        upload = JPEG_PREFIX + base64.b64encode(source.getvalue()).decode()
        self.assertEqual(OK, self.call(self.bob, "profile", avatar=upload))
        stored = self.overview(self.bob)["profile"]["avatar"]
        self.assertTrue(stored.startswith(JPEG_PREFIX))
        with Image.open(io.BytesIO(base64.b64decode(stored[len(JPEG_PREFIX):], validate=True))) as avatar:
            self.assertEqual("JPEG", avatar.format)
            self.assertEqual((64, 64), avatar.size)
            self.assertEqual({}, dict(avatar.getexif()))
        self.friend()
        self.assertEqual(stored, self.overview(self.alice)["friends"][0]["avatar"])
        self.assertEqual(OK, self.call(self.bob, "profile", avatar=DEFAULT_AVATAR))
        self.assertEqual(DEFAULT_AVATAR, self.overview(self.alice)["friends"][0]["avatar"])

    def test_profile_rejects_non_jpeg_oversize_and_unknown_fields(self):
        source = io.BytesIO()
        Image.new("RGB", (129, 30), "red").save(source, "JPEG")
        invalid = [
            "https://private.example/photo.jpg", "preset:unknown", JPEG_PREFIX + "not base64",
            JPEG_PREFIX + base64.b64encode(source.getvalue()).decode(),
            JPEG_PREFIX + base64.b64encode(b"\xff\xd8not a JPEG\xff\xd9").decode(),
            JPEG_PREFIX + base64.b64encode(b"a" * (24 * 1024 + 1)).decode(),
        ]
        for avatar in invalid:
            with self.subTest(avatar=avatar[:40]):
                self.assertEqual(400, self.call(self.alice, "profile", avatar=avatar)[0])
        self.assertEqual(413, self.call(self.alice, "profile", avatar="a" * (36 * 1024))[0])
        for values in ({"displayName": "private\u202ename"}, {"shareListening": 1},
                       {"username": "bobby"}, {"location": "private"}):
            self.assertEqual(400, self.call(self.alice, "profile", **values)[0])
        self.assertEqual(DEFAULT_AVATAR, self.overview(self.alice)["profile"]["avatar"])

    def test_taste_returns_only_ranked_current_youtube_metadata_to_friends(self):
        top, next_track = "youtube:abcdefghijk", "youtube:bcdefghijkl"
        deleted, zero, no_metadata = "youtube:cdefghijklm", "youtube:defghijklmn", "youtube:efghijklmno"
        device = "file:" + "f" * 64
        ops = [
            ("track", top, "upsert", {"title": "Top song", "artist": "First artist", "durationMs": 180000}),
            ("track", next_track, "upsert", {"title": "Second song", "artist": "content://private/name"}),
            ("track", deleted, "delete", {}),
            ("track", zero, "upsert", {"title": "Never played"}),
            ("track", device, "upsert", {"title": "Private recording"}),
        ]
        for month, amounts in (("2026-10", {top: 12, next_track: 20, deleted: 100, zero: 0,
                                            no_metadata: 200, device: 999}),
                               ("2026-11", {top: 14, next_track: 5})):
            ops.append(("listen", "device-1:" + month, "replace",
                        {"writerId": "device-1", "month": month, "revision": 1,
                         "listenedMs": sum(amounts.values()), "plays": 100,
                         "songsByKey": {key: {"listenedMs": duration, "plays": 1}
                                        for key, duration in amounts.items()}}))
        operations = [
            {"epoch": "initial", "writerId": "device-1", "sequence": i, "logicalCounter": i,
             "entityType": kind, "entityId": key, "kind": change, "payload": payload}
            for i, (kind, key, change, payload) in enumerate(ops, 1)
        ]
        sync = LibrarySync(self.accounts)
        self.assertEqual(0, sync.exchange(self.bob, 0, operations)["rejected"])
        self.friend()
        self.assertEqual(UNAVAILABLE, self.call(self.alice, "taste", username="bobby"))
        self.assertEqual(OK, self.call(self.bob, "profile", shareListening=True))
        self.assertEqual((200, {"username": "bobby", "tracks": [
            {"trackKey": top, "title": "Top song", "artist": "First artist"},
            {"trackKey": next_track, "title": "Second song", "artist": ""},
        ]}), self.call(self.alice, "taste", username="bobby"))
        self.assertEqual(UNAVAILABLE, self.call(self.bob, "taste", username="alice"))
        shared = {**operations[-1], "payload": {**operations[-1]["payload"],
                  "songsByKey": {top: {"listenedMs": 10, "plays": 1}}}}
        self.assertEqual(0, sync.exchange(self.alice, 0, [operations[0], shared])["rejected"])
        self.assertEqual(OK, self.call(self.alice, "profile", shareListening=True))
        self.assertEqual((200, {"username": "alice", "tracks": [
            {"trackKey": top, "title": "Top song", "artist": "First artist"},
        ]}), self.call(self.bob, "taste", username="alice"))
        self.assertEqual(UNAVAILABLE, self.call(self.register("stranger"), "taste", username="bobby"))
        self.assertEqual(OK, self.call(self.bob, "profile", shareListening=False))
        self.assertEqual(UNAVAILABLE, self.call(self.alice, "taste", username="bobby"))
        self.assertEqual(OK, self.call(self.bob, "profile", shareListening=True))
        self.assertEqual(OK, self.call(self.alice, "block", username="bobby"))
        self.assertEqual(UNAVAILABLE, self.call(self.alice, "taste", username="bobby"))

    def test_allow_requests_can_be_disabled_and_probes_are_rate_limited(self):
        self.assertEqual(OK, self.call(self.bob, "profile", allowRequests=True))
        self.assertEqual(OK, self.call(self.bob, "profile", allowRequests=False))
        self.assertEqual(UNAVAILABLE, self.call(self.alice, "invite", username="bobby"))
        for n in range(23):
            self.assertEqual(UNAVAILABLE, self.call(self.alice, "invite", username=f"missing{n}"))
        self.assertEqual((429, {"error": "social_limit"}), self.call(self.alice, "invite", username="bobby"))

    def test_live_wsgi_request_authenticates_and_reports_api_4(self):
        def wsgi(environ, start_response):
            environ["wsgi.url_scheme"] = "https"
            return self.app(environ, start_response)

        server = make_server("127.0.0.1", 0, wsgi, handler_class=QuietHandler)
        self.addCleanup(server.server_close)
        thread = Thread(target=server.serve_forever, daemon=True)
        thread.start()
        self.addCleanup(thread.join, 5)
        self.addCleanup(server.shutdown)
        address = f"http://127.0.0.1:{server.server_port}"
        with urlopen(address + "/healthz", timeout=5) as response:
            self.assertEqual(4, json.load(response)["accountApi"])
        request = Request(address + "/v1/social", data=b'{"action":"overview"}',
                          headers={"Content-Type": "application/json", "Authorization": "Bearer " + self.alice})
        with urlopen(request, timeout=5) as response:
            self.assertEqual("alice", json.load(response)["profile"]["username"])
        self.accounts.logout(self.alice)
        with self.assertRaises(HTTPError) as denied:
            urlopen(request, timeout=5)
        with denied.exception as response:
            self.assertEqual(401, response.code)
            self.assertEqual({"error": "unauthorized"}, json.load(response))
