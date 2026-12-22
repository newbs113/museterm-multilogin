#!/usr/bin/env python3
"""End-to-end integration test for MuseTerm Sync Server v3.0."""
import json
import os
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request

PORT = 18789
BASE = f"http://127.0.0.1:{PORT}"


def req(method, path, body=None, token=None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    headers = {"Accept": "application/json"}
    if data is not None:
        headers["Content-Type"] = "application/json"
    if token:
        headers["Authorization"] = f"Bearer {token}"
    r = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(r, timeout=5) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read().decode("utf-8"))


def main():
    with tempfile.TemporaryDirectory() as tmp:
        env = os.environ.copy()
        env["PORT"] = str(PORT)
        env["SQLITE_PATH"] = os.path.join(tmp, "test.db")
        env["ALLOW_REGISTRATION"] = "true"
        env["ACCESS_TOKEN"] = "legacy-secret-123"
        proc = subprocess.Popen(
            [sys.executable, os.path.join(os.path.dirname(__file__), "server.py")],
            env=env,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
        )
        try:
            for _ in range(30):
                try:
                    code, data = req("GET", "/health")
                    if code == 200:
                        break
                except Exception:
                    time.sleep(0.1)
            else:
                raise RuntimeError("Server did not start")

            assert code == 200 and data["version"] == "3.0" and data["ok"] is True

            # Register Alice & Bob
            c, a_reg = req("POST", "/api/auth/register", {
                "username": "alice", "password": "password123", "displayName": "Alice"
            })
            assert c == 201 and a_reg["user"]["username"] == "alice", (c, a_reg)
            tok_a = a_reg["token"]

            # Duplicate username rejected
            c, _ = req("POST", "/api/auth/register", {
                "username": "alice", "password": "password123"
            })
            assert c == 409, c

            # Weak password rejected
            c, _ = req("POST", "/api/auth/register", {
                "username": "charlie", "password": "123"
            })
            assert c == 400, c

            c, b_reg = req("POST", "/api/auth/register", {
                "username": "bob", "password": "password456", "displayName": "Bob"
            })
            assert c == 201, (c, b_reg)
            tok_b = b_reg["token"]

            # Wrong password rejected
            c, _ = req("POST", "/api/auth/login", {"username": "alice", "password": "wrong"})
            assert c == 401, c

            # Account isolation: Alice puts 2, Bob sees 0
            c, res = req("PUT", "/api/accounts", {
                "accounts": [
                    {"id": "a1", "name": "Muse Utama", "role": "Riset"},
                    {"id": "a2", "name": "Muse Studio", "role": "Konten"},
                ]
            }, token=tok_a)
            assert c == 200 and res["count"] == 2, (c, res)

            c, b_accs = req("GET", "/api/accounts", token=tok_b)
            assert c == 200 and len(b_accs["accounts"]) == 0, (c, b_accs)

            c, _ = req("POST", "/api/accounts", {"id": "b1", "name": "Bob Muse"}, token=tok_b)
            assert c == 201
            c, a_accs = req("GET", "/api/accounts", token=tok_a)
            assert c == 200 and len(a_accs["accounts"]) == 2

            # Multi-client chat room
            c, m1 = req("POST", "/api/messages", {
                "sender": "Muse Utama", "kind": "brief", "room": "global", "text": "Halo semua!"
            }, token=tok_a)
            assert c == 201 and m1["message"]["clientUsername"] == "alice"

            c, m2 = req("POST", "/api/messages", {
                "sender": "Bob Muse", "kind": "pesan", "room": "private-b", "text": "Room lain"
            }, token=tok_b)
            assert c == 201 and m2["message"]["room"] == "private-b"

            c, g_msgs = req("GET", "/api/messages?room=global", token=tok_b)
            assert c == 200 and len(g_msgs["messages"]) == 1 and g_msgs["messages"][0]["clientUsername"] == "alice"

            # Legacy token backward compatibility
            c, leg = req("GET", "/api/auth/me", token="legacy-secret-123")
            assert c == 200 and leg["user"]["id"] == "legacy"

            # Logout revokes session
            c, _ = req("POST", "/api/auth/logout", {}, token=tok_b)
            assert c == 200
            c, _ = req("GET", "/api/auth/me", token=tok_b)
            assert c == 401

            print("ALL SERVER V3.0 INTEGRATION TESTS PASSED (14/14)")
        finally:
            proc.terminate()
            proc.wait(timeout=5)


if __name__ == "__main__":
    main()
