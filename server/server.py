#!/usr/bin/env python3
"""
MuseTerm Multi-Client Sync Server v3.0.

Online, public, multi-tenant backend for MuseTerm Android clients:
- Public registration & login per client (salted PBKDF2-HMAC-SHA256 passwords,
  opaque Bearer session tokens stored as SHA-256 hashes).
- Strictly isolated per-user Muse AI account metadata (/api/accounts).
  (NEVER stores Muse AI passwords or browser cookies.)
- Shared multi-client chat rooms (/api/messages?room=global&since=...).
  Server attaches verified clientUsername to prevent handle spoofing.
- Backward-compatible with legacy muse-akun-sync v2.0 ACCESS_TOKEN env var.
- Storage: Postgres (when DATABASE_URL is set, e.g. Render/Railway/Neon) or
  SQLite (stdlib sqlite3, default local file museterm.db).
"""
import hashlib
import hmac
import json
import os
import re
import secrets
import sqlite3
import sys
import threading
import time
import uuid
from collections import defaultdict, deque
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

PORT = int(os.environ.get("PORT", "8787"))
DATABASE_URL = os.environ.get("DATABASE_URL", "").strip()
SQLITE_PATH = os.environ.get(
    "SQLITE_PATH",
    os.path.join(os.path.dirname(os.path.abspath(__file__)), "museterm.db"),
)
LEGACY_ACCESS_TOKEN = os.environ.get("ACCESS_TOKEN", "").strip()
ALLOW_REGISTRATION = os.environ.get("ALLOW_REGISTRATION", "true").lower() in ("1", "true", "yes")
CORS_ORIGIN = os.environ.get("CORS_ORIGIN", "*").strip() or "*"
SESSION_TTL_MS = 30 * 24 * 60 * 60 * 1000  # 30 days
PBKDF2_ITERS = 120_000
MAX_BODY_BYTES = 2_000_000
MAX_MESSAGES_PER_ROOM = 2000

USERNAME_RE = re.compile(r"^[a-z0-9_.-]{3,32}$")
ROOM_RE = re.compile(r"^[a-z0-9_-]{1,40}$")

_pg = None
_db_lock = threading.Lock()
_rate_lock = threading.Lock()
_rate_hits = defaultdict(deque)  # ip -> timestamps


# ------------------------------------------------------------------
# Security helpers
# ------------------------------------------------------------------

def hash_password(password: str, salt_hex: str = "") -> tuple:
    salt = bytes.fromhex(salt_hex) if salt_hex else secrets.token_bytes(16)
    dk = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt, PBKDF2_ITERS)
    return salt.hex(), dk.hex()


def verify_password(password: str, salt_hex: str, expected_hex: str) -> bool:
    try:
        _, actual = hash_password(password, salt_hex)
        return hmac.compare_digest(actual, expected_hex)
    except Exception:
        return False


def hash_token(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def rate_limited(ip: str, bucket: str, limit: int = 20, window_sec: int = 60) -> bool:
    now = time.time()
    key = f"{bucket}:{ip}"
    with _rate_lock:
        q = _rate_hits[key]
        while q and now - q[0] > window_sec:
            q.popleft()
        if len(q) >= limit:
            return True
        q.append(now)
        return False


# ------------------------------------------------------------------
# Database abstraction (Postgres or SQLite)
# ------------------------------------------------------------------

def _now_ms() -> int:
    return int(time.time() * 1000)


class DB:
    def __init__(self):
        self.mode = "postgres" if DATABASE_URL else "sqlite"

    def init(self):
        if self.mode == "postgres":
            import psycopg2
            global _pg
            _pg = psycopg2
            with self._pg_conn() as conn:
                with conn.cursor() as cur:
                    cur.execute("""
                        CREATE TABLE IF NOT EXISTS mt_users (
                            id TEXT PRIMARY KEY,
                            username TEXT UNIQUE NOT NULL,
                            display_name TEXT NOT NULL,
                            pass_salt TEXT NOT NULL,
                            pass_hash TEXT NOT NULL,
                            created_at BIGINT NOT NULL
                        )
                    """)
                    cur.execute("""
                        CREATE TABLE IF NOT EXISTS mt_sessions (
                            token_hash TEXT PRIMARY KEY,
                            user_id TEXT NOT NULL REFERENCES mt_users(id) ON DELETE CASCADE,
                            created_at BIGINT NOT NULL,
                            expires_at BIGINT NOT NULL
                        )
                    """)
                    cur.execute("""
                        CREATE TABLE IF NOT EXISTS mt_accounts (
                            user_id TEXT NOT NULL REFERENCES mt_users(id) ON DELETE CASCADE,
                            id TEXT NOT NULL,
                            name TEXT NOT NULL,
                            email TEXT NOT NULL,
                            role TEXT NOT NULL,
                            status TEXT NOT NULL,
                            notes TEXT NOT NULL,
                            updated_at BIGINT NOT NULL,
                            PRIMARY KEY (user_id, id)
                        )
                    """)
                    cur.execute("""
                        CREATE TABLE IF NOT EXISTS mt_messages (
                            id TEXT PRIMARY KEY,
                            room TEXT NOT NULL,
                            user_id TEXT NOT NULL,
                            client_username TEXT NOT NULL,
                            sender TEXT NOT NULL,
                            role TEXT NOT NULL,
                            kind TEXT NOT NULL,
                            text TEXT NOT NULL,
                            created_at BIGINT NOT NULL
                        )
                    """)
                    cur.execute("CREATE INDEX IF NOT EXISTS idx_mt_msg_room_time ON mt_messages(room, created_at)")
            self._ensure_legacy_user()
            print("Storage: Postgres (DATABASE_URL)")
        else:
            with self._sqlite_conn() as conn:
                conn.executescript("""
                    PRAGMA journal_mode=WAL;
                    PRAGMA foreign_keys=ON;
                    CREATE TABLE IF NOT EXISTS mt_users (
                        id TEXT PRIMARY KEY,
                        username TEXT UNIQUE NOT NULL,
                        display_name TEXT NOT NULL,
                        pass_salt TEXT NOT NULL,
                        pass_hash TEXT NOT NULL,
                        created_at INTEGER NOT NULL
                    );
                    CREATE TABLE IF NOT EXISTS mt_sessions (
                        token_hash TEXT PRIMARY KEY,
                        user_id TEXT NOT NULL REFERENCES mt_users(id) ON DELETE CASCADE,
                        created_at INTEGER NOT NULL,
                        expires_at INTEGER NOT NULL
                    );
                    CREATE TABLE IF NOT EXISTS mt_accounts (
                        user_id TEXT NOT NULL REFERENCES mt_users(id) ON DELETE CASCADE,
                        id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        email TEXT NOT NULL,
                        role TEXT NOT NULL,
                        status TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        updated_at INTEGER NOT NULL,
                        PRIMARY KEY (user_id, id)
                    );
                    CREATE TABLE IF NOT EXISTS mt_messages (
                        id TEXT PRIMARY KEY,
                        room TEXT NOT NULL,
                        user_id TEXT NOT NULL,
                        client_username TEXT NOT NULL,
                        sender TEXT NOT NULL,
                        role TEXT NOT NULL,
                        kind TEXT NOT NULL,
                        text TEXT NOT NULL,
                        created_at INTEGER NOT NULL
                    );
                    CREATE INDEX IF NOT EXISTS idx_mt_msg_room_time ON mt_messages(room, created_at);
                """)
            self._ensure_legacy_user()
            print(f"Storage: SQLite ({SQLITE_PATH})")

    def _pg_conn(self):
        return _pg.connect(DATABASE_URL, connect_timeout=10)

    def _sqlite_conn(self):
        conn = sqlite3.connect(SQLITE_PATH, timeout=15)
        conn.row_factory = sqlite3.Row
        return conn

    def _q(self, sql: str) -> str:
        return sql.replace("?", "%s") if self.mode == "postgres" else sql

    def _ensure_legacy_user(self):
        if not LEGACY_ACCESS_TOKEN:
            return
        salt, h = hash_password(secrets.token_urlsafe(32))
        self.exec(
            "INSERT INTO mt_users (id, username, display_name, pass_salt, pass_hash, created_at) "
            "VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO NOTHING",
            ("legacy", "legacy", "Legacy Token", salt, h, _now_ms()),
        )

    def exec(self, sql: str, params: tuple = ()):
        q = self._q(sql)
        with _db_lock:
            if self.mode == "postgres":
                with self._pg_conn() as conn:
                    with conn.cursor() as cur:
                        cur.execute(q, params)
            else:
                with self._sqlite_conn() as conn:
                    conn.execute(q, params)

    def query_one(self, sql: str, params: tuple = ()):
        q = self._q(sql)
        with _db_lock:
            if self.mode == "postgres":
                with self._pg_conn() as conn:
                    with conn.cursor() as cur:
                        cur.execute(q, params)
                        row = cur.fetchone()
                        if not row:
                            return None
                        cols = [d[0] for d in cur.description]
                        return dict(zip(cols, row))
            else:
                with self._sqlite_conn() as conn:
                    row = conn.execute(q, params).fetchone()
                    return dict(row) if row else None

    def query_all(self, sql: str, params: tuple = ()):
        q = self._q(sql)
        with _db_lock:
            if self.mode == "postgres":
                with self._pg_conn() as conn:
                    with conn.cursor() as cur:
                        cur.execute(q, params)
                        cols = [d[0] for d in cur.description]
                        return [dict(zip(cols, r)) for r in cur.fetchall()]
            else:
                with self._sqlite_conn() as conn:
                    rows = conn.execute(q, params).fetchall()
                    return [dict(r) for r in rows]

    def replace_accounts(self, user_id: str, accounts: list):
        with _db_lock:
            if self.mode == "postgres":
                with self._pg_conn() as conn:
                    with conn.cursor() as cur:
                        cur.execute("DELETE FROM mt_accounts WHERE user_id = %s", (user_id,))
                        for a in accounts:
                            cur.execute(
                                "INSERT INTO mt_accounts "
                                "(user_id, id, name, email, role, status, notes, updated_at) "
                                "VALUES (%s,%s,%s,%s,%s,%s,%s,%s)",
                                (user_id, a["id"], a["name"], a["email"], a["role"],
                                 a["status"], a["notes"], a["updatedAt"]),
                            )
            else:
                with self._sqlite_conn() as conn:
                    conn.execute("DELETE FROM mt_accounts WHERE user_id = ?", (user_id,))
                    for a in accounts:
                        conn.execute(
                            "INSERT INTO mt_accounts "
                            "(user_id, id, name, email, role, status, notes, updated_at) "
                            "VALUES (?,?,?,?,?,?,?,?)",
                            (user_id, a["id"], a["name"], a["email"], a["role"],
                             a["status"], a["notes"], a["updatedAt"]),
                        )


db = DB()


# ------------------------------------------------------------------
# Input validation
# ------------------------------------------------------------------

def clean_room(raw) -> str:
    r = str(raw or "global").strip().lower()
    if not ROOM_RE.match(r):
        return "global"
    return r


def clean_account(a):
    if not isinstance(a, dict):
        return None
    name = str(a.get("name", "")).strip()[:80]
    if not name:
        return None
    status = str(a.get("status", "Aktif")).strip()
    if status not in ("Aktif", "Istirahat", "Arsip"):
        status = "Aktif"
    aid = str(a.get("id") or uuid.uuid4().hex).strip()[:80]
    return {
        "id": aid or uuid.uuid4().hex,
        "name": name,
        "email": str(a.get("email", "")).strip()[:120],
        "role": str(a.get("role", "")).strip()[:120],
        "status": status,
        "notes": str(a.get("notes", "")).strip()[:1000],
        "updatedAt": int(a.get("updatedAt") or _now_ms()),
    }


def row_to_account(r: dict) -> dict:
    return {
        "id": r["id"],
        "name": r["name"],
        "email": r["email"],
        "role": r["role"],
        "status": r["status"],
        "notes": r["notes"],
        "updatedAt": int(r["updated_at"]),
    }


def row_to_message(r: dict) -> dict:
    return {
        "id": r["id"],
        "room": r["room"],
        "clientUsername": r["client_username"],
        "sender": r["sender"],
        "role": r["role"],
        "kind": r["kind"],
        "text": r["text"],
        "createdAt": int(r["created_at"]),
    }


def create_session(user_id: str) -> str:
    token = secrets.token_urlsafe(32)
    now = _now_ms()
    db.exec(
        "INSERT INTO mt_sessions (token_hash, user_id, created_at, expires_at) VALUES (?, ?, ?, ?)",
        (hash_token(token), user_id, now, now + SESSION_TTL_MS),
    )
    return token


# ------------------------------------------------------------------
# HTTP Handler
# ------------------------------------------------------------------

class Handler(BaseHTTPRequestHandler):
    server_version = "MuseTermSync/3.0"

    def log_message(self, fmt, *args):
        print("%s %s" % (self.address_string(), fmt % args))

    def _client_ip(self) -> str:
        fwd = self.headers.get("X-Forwarded-For", "").split(",")[0].strip()
        return fwd or self.address_string()

    def _send(self, code: int, obj: dict):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Access-Control-Allow-Origin", CORS_ORIGIN)
        self.send_header("Access-Control-Allow-Headers", "Authorization, Content-Type")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.end_headers()
        self.wfile.write(body)

    def _body(self):
        raw_len = self.headers.get("Content-Length")
        if raw_len is None:
            return None
        try:
            n = int(raw_len)
        except ValueError:
            return None
        if n <= 0 or n > MAX_BODY_BYTES:
            return None
        try:
            return json.loads(self.rfile.read(n).decode("utf-8"))
        except Exception:
            return None

    def _bearer_token(self) -> str:
        h = self.headers.get("Authorization", "")
        if not h.startswith("Bearer "):
            return ""
        return h[7:].strip()

    def _auth_user(self):
        tok = self._bearer_token()
        if not tok:
            return None
        # Backward compatibility with legacy v2.0 single ACCESS_TOKEN
        if LEGACY_ACCESS_TOKEN and hmac.compare_digest(tok, LEGACY_ACCESS_TOKEN):
            return {"id": "legacy", "username": "legacy", "displayName": "Legacy Token"}
        row = db.query_one(
            "SELECT u.id, u.username, u.display_name, s.expires_at "
            "FROM mt_sessions s JOIN mt_users u ON u.id = s.user_id "
            "WHERE s.token_hash = ?",
            (hash_token(tok),),
        )
        if not row:
            return None
        if int(row["expires_at"]) < _now_ms():
            db.exec("DELETE FROM mt_sessions WHERE token_hash = ?", (hash_token(tok),))
            return None
        return {
            "id": row["id"],
            "username": row["username"],
            "displayName": row["display_name"],
        }

    def do_OPTIONS(self):
        self._send(204, {})

    def do_GET(self):
        u = urlparse(self.path)
        if u.path == "/health":
            return self._send(200, {
                "ok": True,
                "service": "museterm-sync",
                "version": "3.0",
                "storage": db.mode,
                "registration": ALLOW_REGISTRATION,
            })

        user = self._auth_user()
        if not user:
            return self._send(401, {"error": "sesi tidak valid atau belum login"})

        if u.path == "/api/auth/me":
            return self._send(200, {"user": user})

        if u.path == "/api/accounts":
            rows = db.query_all(
                "SELECT * FROM mt_accounts WHERE user_id = ? ORDER BY updated_at DESC",
                (user["id"],),
            )
            return self._send(200, {"accounts": [row_to_account(r) for r in rows]})

        if u.path == "/api/messages":
            q = parse_qs(u.query)
            room = clean_room(q.get("room", ["global"])[0])
            try:
                since = int(q.get("since", ["0"])[0])
            except ValueError:
                since = 0
            rows = db.query_all(
                "SELECT * FROM mt_messages WHERE room = ? AND created_at > ? "
                "ORDER BY created_at ASC LIMIT 500",
                (room, since),
            )
            return self._send(200, {
                "room": room,
                "messages": [row_to_message(r) for r in rows],
            })

        return self._send(404, {"error": "tidak ditemukan"})

    def do_POST(self):
        u = urlparse(self.path)
        ip = self._client_ip()

        if u.path == "/api/auth/register":
            if not ALLOW_REGISTRATION:
                return self._send(403, {"error": "pendaftaran publik dinonaktifkan"})
            if rate_limited(ip, "register", limit=10, window_sec=300):
                return self._send(429, {"error": "terlalu banyak percobaan daftar, tunggu sebentar"})
            body = self._body()
            if not isinstance(body, dict):
                return self._send(400, {"error": "body JSON tidak valid"})
            username = str(body.get("username", "")).strip().lower()
            password = str(body.get("password", ""))
            display = str(body.get("displayName", "")).strip()[:60] or username
            if not USERNAME_RE.match(username):
                return self._send(400, {"error": "username 3-32 karakter (a-z, 0-9, _ . -)"})
            if len(password) < 8 or len(password) > 128:
                return self._send(400, {"error": "password minimal 8 karakter"})
            if db.query_one("SELECT id FROM mt_users WHERE username = ?", (username,)):
                return self._send(409, {"error": "username sudah digunakan"})
            salt, h = hash_password(password)
            uid = uuid.uuid4().hex
            db.exec(
                "INSERT INTO mt_users (id, username, display_name, pass_salt, pass_hash, created_at) "
                "VALUES (?, ?, ?, ?, ?, ?)",
                (uid, username, display, salt, h, _now_ms()),
            )
            token = create_session(uid)
            return self._send(201, {
                "token": token,
                "user": {"id": uid, "username": username, "displayName": display},
            })

        if u.path == "/api/auth/login":
            if rate_limited(ip, "login", limit=20, window_sec=60):
                return self._send(429, {"error": "terlalu banyak percobaan login, tunggu 1 menit"})
            body = self._body()
            if not isinstance(body, dict):
                return self._send(400, {"error": "body JSON tidak valid"})
            username = str(body.get("username", "")).strip().lower()
            password = str(body.get("password", ""))
            row = db.query_one("SELECT * FROM mt_users WHERE username = ?", (username,))
            if not row or not verify_password(password, row["pass_salt"], row["pass_hash"]):
                return self._send(401, {"error": "username atau password salah"})
            token = create_session(row["id"])
            return self._send(200, {
                "token": token,
                "user": {
                    "id": row["id"],
                    "username": row["username"],
                    "displayName": row["display_name"],
                },
            })

        user = self._auth_user()
        if not user:
            return self._send(401, {"error": "sesi tidak valid atau belum login"})

        if u.path == "/api/auth/logout":
            tok = self._bearer_token()
            if tok:
                db.exec("DELETE FROM mt_sessions WHERE token_hash = ?", (hash_token(tok),))
            return self._send(200, {"ok": True})

        body = self._body()
        if not isinstance(body, dict):
            return self._send(400, {"error": "body JSON tidak valid"})

        if u.path == "/api/accounts":
            acc = clean_account(body)
            if not acc:
                return self._send(400, {"error": "nama akun wajib diisi"})
            db.exec(
                "INSERT INTO mt_accounts (user_id, id, name, email, role, status, notes, updated_at) "
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?) "
                "ON CONFLICT (user_id, id) DO UPDATE SET "
                "name=EXCLUDED.name, email=EXCLUDED.email, role=EXCLUDED.role, "
                "status=EXCLUDED.status, notes=EXCLUDED.notes, updated_at=EXCLUDED.updated_at",
                (user["id"], acc["id"], acc["name"], acc["email"], acc["role"],
                 acc["status"], acc["notes"], acc["updatedAt"]),
            )
            return self._send(201, {"account": acc})

        if u.path == "/api/messages":
            text = str(body.get("text", "")).strip()[:4000]
            if not text:
                return self._send(400, {"error": "teks pesan wajib diisi"})
            kind = str(body.get("kind", "pesan")).strip().lower()
            if kind not in ("pesan", "brief", "hasil"):
                kind = "pesan"
            room = clean_room(body.get("room", "global"))
            sender = str(body.get("sender", user["displayName"])).strip()[:80] or user["displayName"]
            role = str(body.get("role", "client")).strip()[:80]
            mid = str(body.get("id") or uuid.uuid4().hex)[:80]
            now = _now_ms()
            db.exec(
                "INSERT INTO mt_messages "
                "(id, room, user_id, client_username, sender, role, kind, text, created_at) "
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO NOTHING",
                (mid, room, user["id"], user["username"], sender, role, kind, text, now),
            )
            msg = {
                "id": mid,
                "room": room,
                "clientUsername": user["username"],
                "sender": sender,
                "role": role,
                "kind": kind,
                "text": text,
                "createdAt": now,
            }
            return self._send(201, {"message": msg})

        return self._send(404, {"error": "tidak ditemukan"})

    def do_PUT(self):
        u = urlparse(self.path)
        user = self._auth_user()
        if not user:
            return self._send(401, {"error": "sesi tidak valid atau belum login"})
        body = self._body()
        if u.path == "/api/accounts" and isinstance(body, dict):
            items = body.get("accounts")
            if not isinstance(items, list):
                return self._send(400, {"error": "accounts harus berupa daftar"})
            cleaned = [c for c in (clean_account(a) for a in items[:500]) if c]
            db.replace_accounts(user["id"], cleaned)
            return self._send(200, {"accounts": cleaned, "count": len(cleaned)})
        return self._send(404, {"error": "tidak ditemukan"})

    def do_DELETE(self):
        u = urlparse(self.path)
        user = self._auth_user()
        if not user:
            return self._send(401, {"error": "sesi tidak valid atau belum login"})
        if u.path.startswith("/api/accounts/"):
            aid = u.path.rsplit("/", 1)[-1]
            db.exec("DELETE FROM mt_accounts WHERE user_id = ? AND id = ?", (user["id"], aid))
            return self._send(200, {"ok": True, "id": aid})
        return self._send(404, {"error": "tidak ditemukan"})


def main():
    try:
        db.init()
    except Exception as e:
        print(f"ERROR init database: {e}", file=sys.stderr)
        sys.exit(1)
    srv = ThreadingHTTPServer(("0.0.0.0", PORT), Handler)
    print(f"MuseTerm Sync Server v3.0 listening on http://0.0.0.0:{PORT}")
    print(f"Public registration: {ALLOW_REGISTRATION}")
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        print("\nStopped.")


if __name__ == "__main__":
    main()
