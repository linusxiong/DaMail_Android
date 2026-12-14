#!/usr/bin/env python3
"""Seed the local test instance: admin user, two GreenMail mailboxes, sample mail.

Credentials are test-only and documented in docs/dev/testenv.md.
"""
import http.cookiejar
import json
import smtplib
import sys
import time
import urllib.request
from email.message import EmailMessage

BASE = "http://127.0.0.1:18787"
ADMIN = {"username": "admin", "password": "admin-pass-123"}
jar = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))


def call(method, path, body=None):
    req = urllib.request.Request(BASE + path, method=method)
    req.add_header("x-damail", "1")
    data = None
    if body is not None:
        data = json.dumps(body).encode()
        req.add_header("content-type", "application/json")
    try:
        with opener.open(req, data) as r:
            return r.status, json.loads(r.read() or b"{}")
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read() or b"{}")


status = call("GET", "/api/auth/status")[1]
if status.get("needsSetup"):
    print("setup", call("POST", "/api/auth/setup", {**ADMIN, "locale": "zh-CN"})[0])
else:
    print("login", call("POST", "/api/auth/login", ADMIN)[0])

existing = {a["email"] for a in call("GET", "/api/admin/accounts")[1]}
for user in ("alice", "bob"):
    email = f"{user}@local.test"
    if email in existing:
        continue
    code, res = call("POST", "/api/admin/accounts", {
        "name": user.title(), "email": email, "provider": "custom",
        "imapHost": "127.0.0.1", "imapPort": 3143, "imapSecure": False,
        "smtpHost": "127.0.0.1", "smtpPort": 3025, "smtpSecure": False,
        "username": user, "secret": f"{user}-pass", "syncSinceDays": 0,
    })
    print("account", email, code, res.get("error", ""))

if "--mail" in sys.argv or not existing:
    with smtplib.SMTP("127.0.0.1", 13025) as s:
        for i in range(30):
            m = EmailMessage()
            m["From"] = f"Sender {i % 5} <sender{i % 5}@example.com>"
            m["To"] = "alice@local.test" if i % 3 else "bob@local.test"
            m["Subject"] = f"Test message {i}"
            m.set_content(f"Plain body {i}\n\nYour verification code is {100000 + i}.")
            m.add_alternative(f"<p>HTML body <b>{i}</b></p><p><a href='https://example.com/{i}'>link</a></p>", subtype="html")
            s.send_message(m)
        print("sent 30 messages")
    time.sleep(2)
    call("POST", "/api/admin/accounts/sync")
