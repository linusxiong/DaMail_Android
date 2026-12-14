#!/usr/bin/env python3
"""Cloudflare Access look-alike in front of the local test instance, for trying the app's access-gate support.

Python standard library only; all data is synthetic. Two origins, like the real thing:

  app origin    http://127.0.0.1:18788   reverse proxy to the test instance (--upstream), guarded by the "gate"
  login origin  http://localhost:18789   the fake identity page ("team domain"); a different host name, so cookies
                                         set on one are never sent to the other (127.0.0.1 and localhost differ)

What the gate does (docs/adr/XXXX-access-gate.md has the Cloudflare facts this follows):
  * A request with a valid CF_Authorization cookie, or a valid CF-Access-Client-Id / CF-Access-Client-Secret pair,
    is proxied to the instance (SSE included: the response is streamed chunk by chunk, never buffered).
  * Anything else gets `302` to  <login origin>/cdn-cgi/access/login/<app host>?kid=stub&redirect_url=<path>
    (with --strict: `403` HTML instead, which is what strict service-token mode answers). Every response carries
    `Server: cloudflare` and a `CF-RAY` header, and the redirect sets `CF_AppSession`, like the real edge.
  * The login page asks for an email, then a one-time PIN (prefilled), then sends the browser to the app origin's
    callback  /cdn-cgi/access/authorized?code=...  which sets `CF_Authorization` (a signed JWT with `exp`) and the
    optional `CF_Binding` cookie on the *app* origin and redirects to redirect_url. The login page needs JavaScript:
    its button is disabled until a script enables it.

Control (plain GET, from the host; nothing else listens there):
  http://localhost:18789/__stub/expire         invalidate every issued cookie (mid-session expiry)
  http://localhost:18789/__stub/revoke-token    the service token stops working
  http://localhost:18789/__stub/restore-token   ... and works again
  http://localhost:18789/__stub/state           JSON: generation, token state, request counters

Usage:
  python3 tools/testenv/access_stub.py [--listen-port 18788] [--login-port 18789] [--upstream http://127.0.0.1:18787]
        [--strict] [--binding] [--lifetime 3600] [--token-id ID] [--token-secret SECRET]
Then, for the emulator:
  adb -s emulator-5554 reverse tcp:18788 tcp:18788 && adb -s emulator-5554 reverse tcp:18789 tcp:18789
and in the app use  http://127.0.0.1:18788  as the server. Stop it with Ctrl-C; do not leave it running.
"""

import argparse
import base64
import hashlib
import hmac
import html
import http.client
import json
import secrets
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, quote, unquote, urlsplit

HOP_BY_HOP = {
    "connection",
    "keep-alive",
    "proxy-authenticate",
    "proxy-authorization",
    "te",
    "trailers",
    "transfer-encoding",
    "upgrade",
}
SIGNING_KEY = secrets.token_bytes(32)  # new key per run: cookies from an earlier run are rejected, like a key rotation


class State:
    def __init__(self, args):
        self.args = args
        self.generation = 0
        self.token_ok = True
        self.counters = {"proxied": 0, "redirected": 0, "forbidden": 0, "token": 0, "cookie": 0}
        self.lock = threading.Lock()

    def count(self, key):
        with self.lock:
            self.counters[key] += 1


def b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def unb64(text: str) -> bytes:
    return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))


def sign(payload: dict) -> str:
    head = b64(json.dumps({"alg": "HS256", "typ": "JWT", "kid": "stub"}).encode())
    body = b64(json.dumps(payload).encode())
    sig = b64(hmac.new(SIGNING_KEY, f"{head}.{body}".encode(), hashlib.sha256).digest())
    return f"{head}.{body}.{sig}"


def verify(token: str):
    """The payload of a token we signed, or None."""
    try:
        head, body, sig = token.split(".")
        want = b64(hmac.new(SIGNING_KEY, f"{head}.{body}".encode(), hashlib.sha256).digest())
        if not hmac.compare_digest(sig, want):
            return None
        return json.loads(unb64(body))
    except Exception:
        return None


def cookies_of(header: str) -> dict:
    out = {}
    for part in (header or "").split(";"):
        if "=" in part:
            k, v = part.split("=", 1)
            out[k.strip()] = v.strip()
    return out


def page(title: str, body: str) -> bytes:
    return (
        "<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
        f"<title>{html.escape(title)}</title>"
        "<style>body{font:18px sans-serif;margin:2em}input,button{font:inherit;padding:.5em;width:100%;box-sizing:border-box;"
        "margin:.4em 0}button{background:#f6821f;color:#fff;border:0}button:disabled{background:#999}</style></head><body>"
        f"<h2>{html.escape(title)}</h2>{body}</body></html>"
    ).encode()


class AppHandler(BaseHTTPRequestHandler):
    """App origin: the gate and the reverse proxy."""

    protocol_version = "HTTP/1.1"
    state: State

    def log_message(self, fmt, *args):
        print(f"[app] {self.command} {self.path.split('?')[0]} -> {getattr(self, '_status', '?')}")

    def version_string(self):
        return "cloudflare"  # the only Server header, as on the real edge

    # -- helpers --
    def edge_headers(self):
        self.send_header("CF-RAY", f"{secrets.token_hex(8)}-FRA")

    def reply(self, status, body=b"", ctype="text/html; charset=utf-8", headers=()):
        self._status = status
        self.send_response(status)
        self.edge_headers()
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        for k, v in headers:
            self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def authorized(self):
        a = self.state.args
        h = self.headers
        if h.get("CF-Access-Client-Id") or h.get("CF-Access-Client-Secret"):
            ok = (
                self.state.token_ok
                and hmac.compare_digest(h.get("CF-Access-Client-Id", ""), a.token_id)
                and hmac.compare_digest(h.get("CF-Access-Client-Secret", ""), a.token_secret)
            )
            if ok:
                self.state.count("token")
                return "token"
            return None  # a wrong token is never rescued by a cookie
        jar = cookies_of(h.get("Cookie"))
        claims = verify(jar.get("CF_Authorization", ""))
        if not claims or claims.get("exp", 0) < time.time() or claims.get("gen") != self.state.generation:
            return None
        if a.binding and jar.get("CF_Binding") != claims.get("bind"):
            return None
        self.state.count("cookie")
        return "cookie"

    # -- verbs --
    def do_GET(self):
        self.handle_any()

    do_POST = do_PUT = do_PATCH = do_DELETE = do_HEAD = do_GET

    def handle_any(self):
        url = urlsplit(self.path)
        length = int(self.headers.get("Content-Length") or 0)
        self._body = self.rfile.read(length) if length else None  # always drain it: keep-alive stays in sync
        if url.path == "/cdn-cgi/access/authorized":
            return self.callback(url)
        how = self.authorized()
        if how:
            return self.proxy()
        if self.state.args.strict:
            self.state.count("forbidden")
            return self.reply(403, page("Forbidden", "<p>Access denied.</p>"))
        self.state.count("redirected")
        host = self.headers.get("Host", "127.0.0.1")
        login = f"http://localhost:{self.state.args.login_port}/cdn-cgi/access/login/{quote(host)}"
        target = f"{login}?kid=stub&redirect_url={quote(self.path, safe='')}"
        self.reply(302, headers=[("Location", target), ("Set-Cookie", f"CF_AppSession={secrets.token_hex(8)}; Path=/; HttpOnly")])

    def callback(self, url):
        """Where the real flow lands after the identity step; sets the cookies on the app origin."""
        q = parse_qs(url.query)
        claims = verify((q.get("code") or [""])[0])
        if not claims or claims.get("typ") != "code" or claims.get("exp", 0) < time.time():
            return self.reply(403, page("Forbidden", "<p>Bad or expired code.</p>"))
        a = self.state.args
        bind = secrets.token_hex(8)
        exp = int(time.time()) + a.lifetime
        jwt = sign({"aud": ["stub-app"], "email": claims["email"], "iat": int(time.time()), "exp": exp, "gen": self.state.generation, "bind": bind})
        # The real edge adds `Secure; SameSite=None` on https; plain http (this stub) cannot carry them.
        cookies = [("Set-Cookie", f"CF_Authorization={jwt}; Path=/; Expires={http_date(exp)}; HttpOnly")]
        if a.binding:
            cookies.append(("Set-Cookie", f"CF_Binding={bind}; Path=/; Expires={http_date(exp)}; HttpOnly"))
        dest = (q.get("redirect_url") or ["/"])[0]
        if not dest.startswith("/") or dest.startswith("//"):
            dest = "/"
        self.reply(302, headers=[("Location", dest), *cookies])

    def proxy(self):
        up = urlsplit(self.state.args.upstream)
        body = self._body
        headers = {k: v for k, v in self.headers.items() if k.lower() not in HOP_BY_HOP and k.lower() != "host"}
        headers["Host"] = f"{up.hostname}:{up.port}"
        headers["Cf-Access-Jwt-Assertion"] = "stub"
        conn = http.client.HTTPConnection(up.hostname, up.port, timeout=3600)
        try:
            conn.request(self.command, self.path, body=body, headers=headers)
            resp = conn.getresponse()
            self._status = resp.status
            self.send_response(resp.status)
            self.edge_headers()
            has_body = self.command != "HEAD" and resp.status not in (204, 304)
            streaming = has_body and resp.getheader("Content-Length") is None
            for k, v in resp.getheaders():
                if k.lower() in HOP_BY_HOP or k.lower() == "server":
                    continue
                self.send_header(k, v)
            if streaming:
                self.send_header("Transfer-Encoding", "chunked")
            self.end_headers()
            self.state.count("proxied")
            if not has_body:
                return
            while True:
                chunk = resp.read1(8192)  # returns as soon as some bytes arrive: SSE events are not held back
                if not chunk:
                    break
                if streaming:
                    self.wfile.write(f"{len(chunk):X}\r\n".encode() + chunk + b"\r\n")
                else:
                    self.wfile.write(chunk)
                self.wfile.flush()
            if streaming:
                self.wfile.write(b"0\r\n\r\n")
        except (BrokenPipeError, ConnectionResetError):
            self.close_connection = True
        except Exception as e:  # upstream down, etc.
            if not getattr(self, "_status", None):
                self.reply(502, page("Bad gateway", f"<p>{html.escape(str(e))}</p>"))
            self.close_connection = True
        finally:
            conn.close()


def http_date(epoch):
    return time.strftime("%a, %d %b %Y %H:%M:%S GMT", time.gmtime(epoch))


class LoginHandler(BaseHTTPRequestHandler):
    """Login origin: the fake identity page and the control endpoints."""

    protocol_version = "HTTP/1.1"
    state: State

    def log_message(self, fmt, *args):
        print(f"[login] {self.command} {self.path.split('?')[0]}")

    def send_body(self, status, body, ctype="text/html; charset=utf-8", headers=()):
        self.send_response(status)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        for k, v in headers:
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        url = urlsplit(self.path)
        q = parse_qs(url.query)
        s = self.state
        if url.path == "/__stub/expire":
            s.generation += 1
            return self.send_body(200, b'{"ok":true}', "application/json")
        if url.path == "/__stub/revoke-token":
            s.token_ok = False
            return self.send_body(200, b'{"ok":true}', "application/json")
        if url.path == "/__stub/restore-token":
            s.token_ok = True
            return self.send_body(200, b'{"ok":true}', "application/json")
        if url.path == "/__stub/state":
            state = {"generation": s.generation, "tokenOk": s.token_ok, **s.counters}
            return self.send_body(200, json.dumps(state).encode(), "application/json")
        if url.path.startswith("/cdn-cgi/access/login/"):
            app_host = unquote(url.path.rsplit("/", 1)[-1])
            redirect = (q.get("redirect_url") or ["/"])[0]
            fields = (
                f"<input type=hidden name=host value='{html.escape(app_host, quote=True)}'>"
                f"<input type=hidden name=redirect_url value='{html.escape(redirect, quote=True)}'>"
            )
            body = (
                "<p>Sign in to <b>Stub Access</b></p>"
                f"<form method=post action='/cdn-cgi/access/email'>{fields}"
                "<input name=email type=email value='alice@local.test' autocomplete=off>"
                "<button id=go disabled>Send me a code</button></form>"
                "<script>document.getElementById('go').disabled=false</script>"
            )
            return self.send_body(200, page("Stub Access", body))
        self.send_body(404, page("Not found", ""))

    def do_POST(self):
        length = int(self.headers.get("Content-Length") or 0)
        form = {k: v[0] for k, v in parse_qs(self.rfile.read(length).decode()).items()}
        if self.path == "/cdn-cgi/access/email":
            fields = "".join(
                f"<input type=hidden name={k} value='{html.escape(form.get(k, ''), quote=True)}'>" for k in ("host", "redirect_url", "email")
            )
            body = (
                f"<p>One-time PIN sent to {html.escape(form.get('email', ''))}</p>"
                f"<form method=post action='/cdn-cgi/access/pin'>{fields}"
                "<input name=pin inputmode=numeric value='424242' autocomplete=off>"
                "<button id=go disabled>Sign in</button></form>"
                "<script>document.getElementById('go').disabled=false</script>"
            )
            return self.send_body(200, page("Stub Access", body))
        if self.path == "/cdn-cgi/access/pin":
            if form.get("pin") != "424242":
                return self.send_body(403, page("Stub Access", "<p>Wrong code.</p>"))
            code = sign({"typ": "code", "email": form.get("email", "alice@local.test"), "exp": int(time.time()) + 60})
            app = f"http://{form.get('host') or '127.0.0.1:%d' % self.state.args.listen_port}"
            dest = f"{app}/cdn-cgi/access/authorized?code={quote(code)}&redirect_url={quote(form.get('redirect_url', '/'), safe='')}"
            return self.send_body(302, b"", headers=[("Location", dest)])
        self.send_body(404, page("Not found", ""))


def serve(handler, port, state):
    handler.state = state
    server = ThreadingHTTPServer(("127.0.0.1", port), handler)
    server.daemon_threads = True
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server


def main():
    p = argparse.ArgumentParser(description=__doc__.split("\n")[1])
    p.add_argument("--listen-port", type=int, default=18788)
    p.add_argument("--login-port", type=int, default=18789)
    p.add_argument("--upstream", default="http://127.0.0.1:18787")
    p.add_argument("--strict", action="store_true", help="answer 403 instead of redirecting to the login page")
    p.add_argument("--binding", action="store_true", help="also require the CF_Binding cookie, as with the binding cookie setting")
    p.add_argument("--lifetime", type=int, default=3600, help="seconds a CF_Authorization cookie stays valid")
    p.add_argument("--token-id", default="stub-client-id.access")
    p.add_argument("--token-secret", default="stub-client-secret-0123456789abcdef")
    args = p.parse_args()
    sys.stdout.reconfigure(line_buffering=True)
    state = State(args)
    serve(AppHandler, args.listen_port, state)
    serve(LoginHandler, args.login_port, state)
    print(f"app origin   http://127.0.0.1:{args.listen_port}  (gate in front of {args.upstream})")
    print(f"login origin http://localhost:{args.login_port}   control: /__stub/expire /__stub/revoke-token /__stub/restore-token /__stub/state")
    print(f"service token  CF-Access-Client-Id: {args.token_id}   CF-Access-Client-Secret: {args.token_secret}")
    try:
        while True:
            time.sleep(3600)
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
