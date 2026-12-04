"""Bounded library metadata synchronization owned by the authenticated profile."""

import json
import re
from urllib.parse import urlsplit

MAX_BATCH = 32
MAX_TRANSFER = 2 * 1024 * 1024
MAX_ITEM = 1024 * 1024
TRACK = re.compile(r"(?:youtube:[A-Za-z0-9_-]{11}|(?:file|legacy):[a-f0-9]{64})")
HASH = re.compile(r"[a-f0-9]{64}")
FIELDS = {
    "track": set("id trackKey title artist artistId album mime durationMs addedAt source missing sha256".split()),
    "collection": set("id type name description addedAt createdAt updatedAt".split()),
    "member": set("id collectionId trackKey anchorId rank addedAt".split()),
    "favorite": {"trackKey", "enabled"},
    "setting": set("id trackKey sha256 mime title sourcePage size addedAt positionMs key value".split()),
    "listen": {"writerId", "month", "revision", "listenedMs", "plays", "songsByKey"},
}


class LibraryFull(Exception):
    pass


def integer(value, low=0, high=2**53 - 1):
    return type(value) is int and low <= value <= high


def check_operation(op):
    if not isinstance(op, dict) or set(op) != {
        "epoch", "writerId", "sequence", "logicalCounter", "entityType", "entityId", "kind", "payload",
    }:
        raise ValueError("Malformed library operation")
    kind, writer, entity, data = (op[key] for key in ("entityType", "writerId", "entityId", "payload"))
    if (not all(isinstance(item, str) for item in (kind, writer, entity, op["kind"]))
            or op["epoch"] != "initial" or not re.fullmatch(r"[A-Za-z0-9_-]{1,100}", writer)
            or not 1 <= len(entity) <= 512 or re.search(r"[\x00-\x1f\x7f]", entity)
            or not integer(op["sequence"], 1) or not integer(op["logicalCounter"], 1)
            or kind not in FIELDS or op["kind"] not in {"upsert", "delete", "replace"}
            or not isinstance(data, dict) or not data.keys() <= FIELDS[kind]):
        raise ValueError("Malformed library operation")
    if kind in {"track", "favorite"} and not TRACK.fullmatch(entity):
        raise ValueError("Invalid track identity")
    if kind == "member" and op["kind"] != "delete" and (
            not isinstance(data.get("trackKey"), str) or not TRACK.fullmatch(data["trackKey"])
            or not isinstance(data.get("collectionId"), str) or not data["collectionId"]):
        raise ValueError("Invalid membership")
    if kind == "setting" and not (entity == "recoveryAudio"
            or entity.startswith("recoveryMedia:") and HASH.fullmatch(entity.split(":", 1)[1])):
        raise ValueError("Setting is device only")
    link = data.get("sourcePage")
    if link:
        if not isinstance(link, str) or len(link) > 4096:
            raise ValueError("Invalid media link")
        url = urlsplit(link)
        if url.scheme != "https" or not url.hostname or url.username is not None or url.fragment or (
                url.query and (url.hostname != "www.youtube.com" or url.path != "/watch"
                               or not re.fullmatch(r"v=[A-Za-z0-9_-]{11}", url.query))):
            raise ValueError("Invalid media link")
    if kind == "listen":
        songs, month = data.get("songsByKey"), data.get("month")
        if (not isinstance(month, str) or not re.fullmatch(r"\d{4}-(?:0[1-9]|1[0-2])", month)
                or not isinstance(data.get("writerId"), str) or entity != f'{data["writerId"]}:{month}'
                or not integer(data.get("revision"), 1) or not isinstance(songs, dict)):
            raise ValueError("Invalid listening summary")
        for key, song in songs.items():
            if (not TRACK.fullmatch(key) or not isinstance(song, dict)
                    or not song.keys() <= {"trackKey", "listenedMs", "plays"}
                    or any(not integer(song.get(name)) for name in ("listenedMs", "plays"))
                    or "trackKey" in song and song["trackKey"] != key):
                raise ValueError("Invalid listening entry")
    for field, value in data.items():
        if field == "songsByKey" and kind == "listen":
            continue
        if not (type(value) is bool or type(value) is str and len(value) <= 4096
                or integer(value, -(2**53 - 1))):
            raise ValueError("Invalid metadata field")
    encoded = json.dumps(op, ensure_ascii=True, separators=(",", ":"), sort_keys=True)
    if len(encoded) > MAX_ITEM or len(json.dumps(data, ensure_ascii=False, separators=(",", ":"))) > 512 * 1024:
        raise ValueError("Library operation is too large")
    return encoded


class LibrarySync:
    def __init__(self, accounts):
        self.accounts = accounts

    def exchange(self, token, cursor, operations):
        if not integer(cursor) or not isinstance(operations, list) or len(operations) > MAX_BATCH:
            raise ValueError("Invalid library request")
        with self.accounts._transaction() as db:
            profile = self.accounts._authenticated_account(db, token)
            if not profile or not profile["username"]:
                return None
            owner = profile["id"]
            db.execute("""CREATE TABLE IF NOT EXISTS library_heads (
                cursor INTEGER PRIMARY KEY AUTOINCREMENT, owner TEXT NOT NULL REFERENCES accounts(id),
                kind TEXT NOT NULL, entity TEXT NOT NULL, counter INTEGER NOT NULL, writer TEXT NOT NULL,
                sequence INTEGER NOT NULL, body TEXT NOT NULL, bytes INTEGER NOT NULL,
                UNIQUE(owner,kind,entity))""")
            db.execute("CREATE INDEX IF NOT EXISTS library_cursor ON library_heads(owner,cursor)")
            rejected = 0
            for op in operations:
                try:
                    body = check_operation(op)
                except ValueError:
                    rejected += 1
                    continue
                self._save(db, owner, op, body)
            if operations:
                total = db.execute("SELECT COALESCE(sum(bytes),0) FROM library_heads WHERE owner=?",
                                   (owner,)).fetchone()[0]
                global_total = db.execute("SELECT COALESCE(sum(bytes),0) FROM library_heads").fetchone()[0]
                if total > 6 * MAX_ITEM or global_total > 100 * MAX_ITEM:
                    raise LibraryFull()
            rows = db.execute("SELECT cursor,body,bytes FROM library_heads WHERE owner=? AND cursor>? "
                              "ORDER BY cursor LIMIT ?", (owner, cursor, MAX_BATCH + 1))
            result = []
            size = 256
            more = False
            for row in rows:
                size += row["bytes"] + 1
                if len(result) == MAX_BATCH or size >= MAX_TRANSFER:
                    more = True
                    break
                result.append(json.loads(row["body"]))
                cursor = row["cursor"]
            return {"operations": result, "cursor": cursor, "more": more, "rejected": rejected}

    @staticmethod
    def _save(db, owner, op, body):
        entity = (owner, op["entityType"], op["entityId"])
        version = (op["logicalCounter"], op["writerId"], op["sequence"])
        previous = db.execute("SELECT counter,writer,sequence,body FROM library_heads "
                              "WHERE owner=? AND kind=? AND entity=?", entity).fetchone()
        if previous:
            if tuple(previous)[:3] >= version:
                return
            if op["entityType"] == "listen" and (
                    json.loads(previous["body"])["payload"]["revision"] >= op["payload"]["revision"]):
                return
            db.execute("DELETE FROM library_heads WHERE owner=? AND kind=? AND entity=?", entity)
        db.execute("""INSERT INTO library_heads(owner,kind,entity,counter,writer,sequence,body,bytes)
                      VALUES(?,?,?,?,?,?,?,?)""", (*entity, *version, body, len(body)))
