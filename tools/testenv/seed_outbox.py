#!/usr/bin/env python3
"""Fill the outbox of the local test instance with one mail of every state, for looking at the outbox and the composer.

Synthetic only. Run after seed.py and seed_drawer.py --accounts (erin's wrong password makes the failed one). Every run adds
the mails again; nothing is deleted.

  - drafts (with and without a recipient, one with files), awaiting approval (written through an API key), scheduled,
    failed (erin), rejected with a reason, sent
  - a signature on alice's mailbox

Usage: python3 tools/testenv/seed_outbox.py
"""
import http.cookiejar
import json
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone

BASE = "http://127.0.0.1:18787"
ADMIN = {"username": "admin", "password": "admin-pass-123"}
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))


def call(method, path, body=None, key=None, raw=None):
    req = urllib.request.Request(BASE + path, method=method)
    req.add_header("x-damail", "1")
    data = None
    if key:
        req.add_header("authorization", f"Bearer {key}")
    if raw is not None:
        data = raw
        req.add_header("content-type", "multipart/form-data; boundary=seed")
    elif body is not None:
        data = json.dumps(body).encode()
        req.add_header("content-type", "application/json")
    # An API key must not travel with the session cookie, or the mail counts as written on the web.
    send = urllib.request.urlopen if key else opener.open
    try:
        with send(req, data) as r:
            return json.loads(r.read() or b"{}")
    except urllib.error.HTTPError as e:
        raise SystemExit(f"{method} {path}: {e.code} {e.read()[:300]}")


def draft(account, to, subject, body, key=None, **extra):
    fields = {"mode": "new", "accountId": account, "subject": subject, "body": body, **({"to": to} if to else {}), **extra}
    return call("POST", "/api/v1/drafts", fields, key)["id"]


def attach(draft_id, name, content_type, size):
    head = f'--seed\r\ncontent-disposition: form-data; name="file"; filename="{name}"\r\ncontent-type: {content_type}\r\n\r\n'
    call("POST", f"/api/v1/drafts/{draft_id}/attachments", raw=head.encode() + b"x" * size + b"\r\n--seed--\r\n")


def main():
    call("POST", "/api/auth/login", ADMIN)
    accounts = {a["email"]: a["id"] for a in call("GET", "/api/admin/accounts")}
    alice, bob = accounts["alice@local.test"], accounts["bob@local.test"]
    call("PUT", f"/api/admin/accounts/{alice}/signature", {"signatureHtml": "<p>Alice Example<br>Product, Example Inc.</p>"})
    agent = call("POST", "/api/admin/api-keys", {"name": "Seed agent", "scopes": ["draft"]})["key"]

    notes = draft(alice, "Bob <bob@local.test>, Carol <carol@local.test>", "Notes from the design review",
                  "Hi both,\n\nthe slides and the photos of the whiteboard are attached. The open questions are on the last page.")
    attach(notes, "design-review-2026-12.pdf", "application/pdf", 482_000)
    attach(notes, "whiteboard.jpg", "image/jpeg", 1_240_000)
    draft(bob, None, "Ideas for the offsite", "Hiking, or the pottery workshop again?")

    for subject, body, to in [
        ("Re: Q1 roadmap draft", "Hi Maya, thanks for the comments. I moved the sync milestone to February and added the owners you asked for.",
         "Maya Chen <maya@team.example>"),
        ("Invoice 2026-118", "Please find the corrected invoice below. The due date stays the same.", "Example Cloud <billing@cloud.example>"),
    ]:
        call("POST", f"/api/v1/drafts/{draft(alice, to, subject, body, agent)}/submit", {"note": "Answers the mail from this morning"}, agent)

    tomorrow = (datetime.now(timezone.utc) + timedelta(days=1)).strftime("%Y-%m-%dT08:00:00Z")
    later = draft(alice, "Leo Park <leo@team.example>", "Happy birthday, Leo!", "Have a great day. Cake is in the kitchen at three.")
    call("POST", f"/api/v1/drafts/{later}/send", {"sendAt": tomorrow})

    if "erin@local.test" in accounts:
        broken = draft(accounts["erin@local.test"], "Dana <dana@team.example>", "Contract, signed copy", "Here is the signed copy.")
        call("POST", f"/api/v1/drafts/{broken}/send", {})

    rejected = draft(alice, "Example Bank <service@bank.example>", "Close my account", "Please close the account.", agent)
    call("POST", f"/api/v1/drafts/{rejected}/submit", {}, agent)
    call("POST", f"/api/v1/drafts/{rejected}/reject", {"reason": "Not before the last transfer has arrived"})

    sent = draft(alice, "Bob <bob@local.test>", "Lunch on Friday?", "Noon at the usual place.")
    call("POST", f"/api/v1/drafts/{sent}/send", {})
    time.sleep(1)
    print("outbox seeded; the sent and the failed one leave the queue after the undo window")


if __name__ == "__main__":
    main()
