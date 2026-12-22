#!/usr/bin/env python3
"""
WSGI / Phusion Passenger entry point for Plesk (e.g. IDCloudHost).

Reuses server.py's database, auth, account isolation, and chat room logic
directly without spawning a separate ThreadingHTTPServer socket.

Plesk setup:
- Application root: <domain>/server
- Application startup file: passenger_wsgi.py
- Application Entry point: application
"""
import io
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

import server as mt  # noqa: E402

mt.db.init()


class _FakeWfile:
    def __init__(self):
        self.buf = bytearray()

    def write(self, data):
        self.buf.extend(data)


class _WsgiHandler(mt.Handler):
    """Adapts server.Handler methods to execute a single WSGI request."""

    def __init__(self, environ):
        self.environ = environ
        self.path = environ.get("PATH_INFO", "/")
        qs = environ.get("QUERY_STRING", "")
        if qs:
            self.path += "?" + qs
        self.command = environ.get("REQUEST_METHOD", "GET").upper()
        self.headers = {}
        if environ.get("CONTENT_TYPE"):
            self.headers["Content-Type"] = environ["CONTENT_TYPE"]
        if environ.get("CONTENT_LENGTH"):
            self.headers["Content-Length"] = environ["CONTENT_LENGTH"]
        for key, val in environ.items():
            if key.startswith("HTTP_"):
                name = key[5:].replace("_", "-").title()
                self.headers[name] = val
        raw_body = b""
        try:
            length = int(environ.get("CONTENT_LENGTH") or 0)
            if 0 < length <= mt.MAX_BODY_BYTES:
                raw_body = environ["wsgi.input"].read(length)
        except Exception:
            raw_body = b""
        self.rfile = io.BytesIO(raw_body)
        self.wfile = _FakeWfile()
        self.response_status = "500 Internal Server Error"
        self.response_headers = []

    def address_string(self):
        return self.environ.get("REMOTE_ADDR", "127.0.0.1")

    def log_message(self, fmt, *args):
        pass

    def _send(self, code: int, obj: dict):
        reason = {
            200: "OK", 201: "Created", 204: "No Content",
            400: "Bad Request", 401: "Unauthorized", 403: "Forbidden",
            404: "Not Found", 409: "Conflict", 429: "Too Many Requests",
            500: "Internal Server Error",
        }.get(code, "Status")
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.response_status = f"{code} {reason}"
        self.response_headers = [
            ("Content-Type", "application/json; charset=utf-8"),
            ("Content-Length", str(len(body))),
            ("Access-Control-Allow-Origin", mt.CORS_ORIGIN),
            ("Access-Control-Allow-Headers", "Authorization, Content-Type"),
            ("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS"),
            ("X-Content-Type-Options", "nosniff"),
        ]
        self.wfile.write(body)


def application(environ, start_response):
    h = _WsgiHandler(environ)
    method = h.command
    if method == "OPTIONS":
        h.do_OPTIONS()
    elif method == "GET":
        h.do_GET()
    elif method == "POST":
        h.do_POST()
    elif method == "PUT":
        h.do_PUT()
    elif method == "DELETE":
        h.do_DELETE()
    else:
        h._send(404, {"error": "metode tidak didukung"})
    start_response(h.response_status, h.response_headers)
    return [bytes(h.wfile.buf)]
