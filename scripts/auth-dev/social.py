"""Private Slasher friendships and explicitly shared listening selections."""

import base64
from collections import Counter
import io
import json
import re

from library_sync import TRACK

MAX_SOCIAL_BODY = 36 * 1024
MAX_AVATAR_BYTES = 24 * 1024
MAX_AVATAR_SIDE = 128
JPEG_PREFIX = "data:image/jpeg;base64,"
DEFAULT_AVATAR = "preset:default"
AVATAR_PRESETS = {DEFAULT_AVATAR, "preset:bolt", "preset:wave", "preset:star", "preset:headphones", "preset:moon"}
MAX_FRIENDS = 16
MAX_PENDING = 24
MAX_BLOCKS = 100
MAX_TRACKS = 20

PROFILE_FIELDS = {
    "displayName": "display_name",
    "avatar": "avatar",
    "shareListening": "share_listening",
    "allowRequests": "allow_requests",
}
USERNAME_ACTIONS = {"invite", "accept", "decline", "cancel", "remove", "block", "unblock", "taste"}
OK = (200, {"ok": True})
UNAVAILABLE = (404, {"error": "social_unavailable"})
CONFLICT = (409, {"error": "social_conflict"})
LIMIT = (429, {"error": "social_limit"})
PRIVATE_TEXT = re.compile(r"[a-z][a-z0-9+.-]*://|\b(?:content|file):|\bwww\.|(?:^|\s)(?:/\S|[a-z]:[/\\]|\\\\)", re.I)


def initialize_social(db):
    db.execute("""CREATE TABLE IF NOT EXISTS social_profiles (
        owner TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
        display_name TEXT NOT NULL DEFAULT '',
        avatar TEXT NOT NULL DEFAULT 'preset:default',
        share_listening INTEGER NOT NULL DEFAULT 0,
        allow_requests INTEGER NOT NULL DEFAULT 0)""")
    db.execute("""CREATE TABLE IF NOT EXISTS social_connections (
        left_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
        right_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
        requester TEXT NOT NULL CHECK(requester IN (left_id, right_id)),
        accepted INTEGER NOT NULL DEFAULT 0 CHECK(accepted IN (0, 1)),
        CHECK(left_id < right_id),
        PRIMARY KEY(left_id, right_id))""")
    db.execute("CREATE INDEX IF NOT EXISTS social_connections_right ON social_connections(right_id)")
    db.execute("""CREATE TABLE IF NOT EXISTS social_blocks (
        owner TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
        target TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
        CHECK(owner != target),
        PRIMARY KEY(owner, target))""")


class AvatarUnavailable(Exception):
    pass


def clean_avatar(value):
    if not isinstance(value, str):
        raise ValueError("Invalid avatar")
    if value in AVATAR_PRESETS:
        return value
    if not value.startswith(JPEG_PREFIX) or len(value) > len(JPEG_PREFIX) + 4 * (MAX_AVATAR_BYTES // 3):
        raise ValueError("Invalid avatar")
    data = base64.b64decode(value[len(JPEG_PREFIX):], validate=True)
    if not data or len(data) > MAX_AVATAR_BYTES:
        raise ValueError("Invalid avatar")
    try:
        from PIL import Image
    except ImportError as error:
        raise AvatarUnavailable from error
    try:
        with Image.open(io.BytesIO(data), formats=["JPEG"]) as image:
            if not (1 <= image.width <= MAX_AVATAR_SIDE and 1 <= image.height <= MAX_AVATAR_SIDE):
                raise ValueError("Invalid avatar dimensions")
            clean = Image.new("RGB", image.size)
            clean.paste(image.convert("RGB"))
            output = io.BytesIO()
            clean.save(output, "JPEG", quality=82)
    except (OSError, SyntaxError, Image.DecompressionBombError) as error:
        raise ValueError("Invalid avatar JPEG") from error
    if output.tell() > MAX_AVATAR_BYTES:
        raise ValueError("Avatar is too large")
    return JPEG_PREFIX + base64.b64encode(output.getvalue()).decode("ascii")


def profile_summary(row, reveal=False):
    username = row["username"]
    return {"username": username,
            "displayName": (row["display_name"] if reveal else None) or username,
            "avatar": (row["avatar"] if reveal else None) or DEFAULT_AVATAR}


def track_text(value):
    if not isinstance(value, str):
        return ""
    cleaned = " ".join(value.split())
    return cleaned[:160] if cleaned.isprintable() and not PRIVATE_TEXT.search(cleaned) else ""


def taste_tracks(db, owner):
    if not db.execute("SELECT 1 FROM sqlite_master WHERE type='table' AND name='library_heads'").fetchone():
        return []
    totals = Counter()
    for row in db.execute("SELECT body FROM library_heads WHERE owner=? AND kind='listen'", (owner,)):
        head = json.loads(row["body"])
        if head["kind"] == "delete":
            continue
        for key, song in head["payload"]["songsByKey"].items():
            if key.startswith("youtube:") and TRACK.fullmatch(key) and song["listenedMs"] > 0:
                totals[key] += song["listenedMs"]
    tracks = []
    if not totals:
        return tracks
    for row in db.execute("""SELECT entity,body FROM library_heads
                             WHERE owner=? AND kind='track' AND entity LIKE 'youtube:%'""", (owner,)):
        key = row["entity"]
        if key not in totals:
            continue
        head = json.loads(row["body"])
        if head["kind"] == "delete":
            continue
        title = track_text(head["payload"].get("title"))
        if title:
            track = {"trackKey": key, "title": title, "artist": track_text(head["payload"].get("artist"))}
            artist_id = head["payload"].get("artistId")
            if isinstance(artist_id, str) and re.fullmatch(r"youtube:channel:UC[A-Za-z0-9_-]{22}", artist_id):
                track["artistId"] = artist_id
            tracks.append(track)
    tracks.sort(key=lambda track: (-totals[track["trackKey"]], track["trackKey"]))
    return tracks[:MAX_TRACKS]


class Social:
    def __init__(self, accounts):
        self.accounts = accounts

    def dispatch(self, token, payload):
        action = payload.get("action")
        if not isinstance(action, str):
            raise ValueError("Invalid social action")
        with self.accounts._transaction() as db:
            account = self.accounts._authenticated_account(db, token)
            if not account or not account["username"]:
                return 401, {"error": "unauthorized"}
            owner = account["id"]
            if action == "overview" and payload.keys() == {"action"}:
                return 200, self.overview(db, owner)
            if action == "profile":
                return self.update_profile(db, owner, payload)
            if action in USERNAME_ACTIONS and payload.keys() == {"action", "username"}:
                username = payload["username"]
                if not isinstance(username, str) or len(username) > 64:
                    raise ValueError("Invalid username")
                return self.with_target(db, owner, self.accounts._username(username), action)
            raise ValueError("Invalid social action")

    @staticmethod
    def overview(db, owner):
        row = db.execute("""SELECT a.username,p.display_name,p.avatar,p.share_listening,p.allow_requests
                            FROM accounts a LEFT JOIN social_profiles p ON p.owner=a.id WHERE a.id=?""",
                         (owner,)).fetchone()
        profile = profile_summary(row, reveal=True)
        profile.update(shareListening=bool(row["share_listening"]), allowRequests=bool(row["allow_requests"]))
        result = {"profile": profile, "friends": [], "incoming": [], "outgoing": [], "blocked": []}
        connections = db.execute("""SELECT a.username,p.display_name,p.avatar,c.requester,c.accepted
                                    FROM social_connections c JOIN accounts a
                                      ON a.id=CASE WHEN c.left_id=? THEN c.right_id ELSE c.left_id END
                                    LEFT JOIN social_profiles p ON p.owner=a.id AND c.accepted=1
                                    WHERE c.left_id=? OR c.right_id=? ORDER BY a.username""",
                                 (owner, owner, owner))
        for row in connections:
            if row["accepted"]:
                result["friends"].append(profile_summary(row, reveal=True))
            else:
                group = "outgoing" if row["requester"] == owner else "incoming"
                result[group].append(profile_summary(row))
        for row in db.execute("""SELECT a.username FROM social_blocks b JOIN accounts a ON a.id=b.target
                                 WHERE b.owner=? ORDER BY a.username""", (owner,)):
            result["blocked"].append(profile_summary(row))
        return result

    @staticmethod
    def update_profile(db, owner, payload):
        fields = payload.keys() - {"action"}
        if not fields or not fields <= PROFILE_FIELDS.keys():
            raise ValueError("Invalid social profile")
        values = {}
        for field in fields:
            value = payload[field]
            if field == "displayName":
                if not isinstance(value, str) or len(value) > 40 or (value and not value.isprintable()):
                    raise ValueError("Invalid display name")
                value = value.strip()
            elif field == "avatar":
                try:
                    value = clean_avatar(value)
                except AvatarUnavailable:
                    return 503, {"error": "avatar_unavailable"}
            elif type(value) is not bool:
                raise ValueError("Invalid privacy setting")
            values[PROFILE_FIELDS[field]] = value
        db.execute("INSERT OR IGNORE INTO social_profiles(owner) VALUES (?)", (owner,))
        assignments = ",".join(f"{column}=?" for column in values)
        db.execute(f"UPDATE social_profiles SET {assignments} WHERE owner=?", (*values.values(), owner))
        return OK

    def with_target(self, db, owner, username, action):
        if action == "invite" and not self.accounts._permit(db, owner, "social-invite", MAX_PENDING):
            return LIMIT
        target = db.execute("""SELECT a.id,p.allow_requests,p.share_listening
                               FROM accounts a LEFT JOIN social_profiles p ON a.id=p.owner
                               WHERE a.username=? AND a.id!=?""", (username, owner)).fetchone()
        if not target:
            return UNAVAILABLE
        other = target["id"]
        pair = tuple(sorted((owner, other)))
        connection = db.execute("""SELECT requester,accepted FROM social_connections
                                   WHERE left_id=? AND right_id=?""", pair).fetchone()
        blockers = {row["owner"] for row in db.execute(
            """SELECT owner FROM social_blocks WHERE (owner=? AND target=?) OR (owner=? AND target=?)""",
            (owner, other, other, owner))}
        if action == "unblock":
            if owner not in blockers:
                return UNAVAILABLE
            db.execute("DELETE FROM social_blocks WHERE owner=? AND target=?", (owner, other))
            return OK
        if action == "block":
            if owner in blockers:
                return OK
            if not connection:
                return UNAVAILABLE
            if db.execute("SELECT count(*) FROM social_blocks WHERE owner=?", (owner,)).fetchone()[0] >= MAX_BLOCKS:
                return LIMIT
            db.execute("INSERT INTO social_blocks(owner,target) VALUES (?,?)", (owner, other))
            self.delete_connection(db, pair)
            return OK
        if blockers:
            return UNAVAILABLE
        if action == "invite":
            return self.invite(db, owner, pair, target, connection)
        if not connection:
            return UNAVAILABLE
        accepted = bool(connection["accepted"])
        requested = connection["requester"] == owner
        if action == "taste":
            if not accepted or not target["share_listening"]:
                return UNAVAILABLE
            return 200, {"username": username, "tracks": taste_tracks(db, other)}
        if action == "accept":
            if requested:
                return CONFLICT
            if accepted:
                return OK
            if self.friend_count(db, owner) >= MAX_FRIENDS or self.friend_count(db, other) >= MAX_FRIENDS:
                return LIMIT
            db.execute("UPDATE social_connections SET accepted=1 WHERE left_id=? AND right_id=?", pair)
            return OK
        if ((action == "remove" and accepted)
                or (action == "decline" and not accepted and not requested)
                or (action == "cancel" and not accepted and requested)):
            self.delete_connection(db, pair)
            return OK
        return CONFLICT

    @staticmethod
    def invite(db, owner, pair, target, connection):
        if connection:
            return OK if not connection["accepted"] and connection["requester"] == owner else CONFLICT
        if not target["allow_requests"]:
            return UNAVAILABLE
        outgoing = db.execute("SELECT count(*) FROM social_connections WHERE accepted=0 AND requester=?",
                              (owner,)).fetchone()[0]
        other = target["id"]
        incoming = db.execute("""SELECT count(*) FROM social_connections WHERE accepted=0 AND requester!=?
                                 AND (left_id=? OR right_id=?)""", (other, other, other)).fetchone()[0]
        if outgoing >= MAX_PENDING or incoming >= MAX_PENDING:
            return LIMIT
        db.execute("INSERT INTO social_connections(left_id,right_id,requester) VALUES (?,?,?)", (*pair, owner))
        return OK

    @staticmethod
    def friend_count(db, owner):
        return db.execute("""SELECT count(*) FROM social_connections
                             WHERE accepted=1 AND (left_id=? OR right_id=?)""", (owner, owner)).fetchone()[0]

    @staticmethod
    def delete_connection(db, pair):
        db.execute("DELETE FROM social_connections WHERE left_id=? AND right_id=?", pair)
