#!/usr/bin/env python3
"""Worst-case data for visual passes on the local test instance (all synthetic: example.com / local.test).

Adds, on top of seed.py:
  * mail with a very long display name and address, an unbreakable 200-character subject, a CJK + emoji subject,
    an empty subject, a sender without a name, and a long single-line body
  * a thread of eight messages from eight long-named participants
  * a message that carries eight labels (some long names) and a star
  * eighteen newsletters with long names and a List-Unsubscribe header, 1..9 mails each (subscription sorting)

Run after seed.py, then wait for the sync (or POST /api/admin/accounts/sync):
    python3 tools/testenv/seed_polish.py
"""
import http.cookiejar
import json
import smtplib
import sys
import time
import urllib.error
import urllib.request
from email.message import EmailMessage
from email.utils import formatdate, make_msgid

BASE = "http://127.0.0.1:18787"
SMTP = ("127.0.0.1", 13025)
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


def mail(subject, sender, to="alice@local.test", body="Synthetic body.", **headers):
    m = EmailMessage()
    m["From"] = sender
    m["To"] = to
    m["Subject"] = subject
    m["Date"] = formatdate(localtime=False)
    m["Message-ID"] = make_msgid(domain="example.com")
    for k, v in headers.items():
        m[k.replace("_", "-")] = v
    m.set_content(body)
    return m


LONG_NAME = "Maximilian Alexander von Hohenzollern-Sigmaringen-Wolfeschlegelsteinhausenbergerdorff the Third"
UNBROKEN = "UnbreakableSubject" + "Z" * 190
SENDERS = [
    "Dr. Alexandria Montgomery-Fitzgerald",
    "Ludwig van Beethoven Foundation Press Office",
    "x",
    "Zhang Wei 张伟（市场部·华东区域负责人）",
    "Support Team (do-not-reply)",
    "Bjorn Ironside <bjorn.ironside.and.the.very.long.address.of.the.north@subdomain.example.com>",
    "Élodie Brûlé-Duchêne",
    "山田太郎",
]
LABELS = [
    ("Invoices", "发票", "blue"),
    ("Travel and bookings", "旅行行程与预订安排", "green"),
    ("Receipts", "收据", "orange"),
    ("Team", "团队", "purple"),
    ("Family and friends", "家人朋友", "cyan"),
    ("Taxes 2026", "2026 税务", "magenta"),
    ("Later", "稍后", "gold"),
    ("Atlas Q4 planning", "阿特拉斯项目季度规划", "geekblue"),
]
NEWSLETTERS = [
    ("The Daily Planet Morning Briefing and Weekend Reads", "briefing"),
    ("Acme", "acme"),
    ("Hardware Weekly", "hardware"),
    ("北京周报 · 每周精选", "beijing"),
    ("Gardening Digest", "garden"),
    ("Mega Corporation International Holdings Limited Customer Newsletter", "mega"),
    ("Deals", "deals"),
    ("Rust Times", "rust"),
    ("Orbit", "orbit"),
    ("Cooking With Fire", "fire"),
    ("Pixel Pushers", "pixel"),
    ("Daily Stoic", "stoic"),
    ("ビジネスニュース", "biz"),
    ("Quarterly Report Digest", "quarterly"),
    ("Night Owl", "owl"),
    ("Tiny", "tiny"),
    ("Open Source Monthly", "oss"),
    ("Coupon Cabin", "coupon"),
]


def build():
    out = [
        mail("Polish: long sender", f'"{LONG_NAME}" <{"very.long.local.part." * 3}x@a-really-long-subdomain.example.com>',
             body="A very long line without breaks: " + "word" * 300),
        mail("Polish: " + UNBROKEN, "Plain Sender <plain@example.com>"),
        mail("Polish: 中文很长很长的主题，包含表情符号 😀🎉 和 English mixed in, 还有一些很长的内容用来测试省略号",
             "李小龙 <lee@example.com>", body="这是一封测试邮件。验证码：738201。"),
        mail("", "Nameless <nameless@example.com>", body="No subject on this one."),
        mail("Polish: address only", "bare@example.com", body="Sender without a display name."),
        mail("Polish: many labels and a star", "Label Lover <labels@example.com>", body="Eight labels, one star."),
    ]
    first = mail("Polish: eight participants", f"{SENDERS[0]} <p0@example.com>", to="alice@local.test, bob@local.test")
    out.append(first)
    prev = first
    for i, name in enumerate(SENDERS[1:], start=1):
        m = mail("Re: Polish: eight participants", f"{name} <p{i}@example.com>" if "<" not in name else name, to="alice@local.test",
                 body=f"Reply number {i}.")
        m["In-Reply-To"] = prev["Message-ID"]
        m["References"] = prev["Message-ID"]
        out.append(m)
        prev = m
    for n, (name, slug) in enumerate(NEWSLETTERS):
        for k in range(1 + (n * 7) % 9):
            out.append(mail(
                f"{name}: issue {k + 1}", f'"{name}" <news@{slug}.example.com>',
                body=f"Issue {k + 1} of {name}. Read more at https://{slug}.example.com/{k}.",
                List_Unsubscribe=f"<https://{slug}.example.com/unsub?t={k}>",
                List_Id=f"{name} <{slug}.example.com>",
            ))
    return out


def label_ids():
    ids = []
    existing = {i["name"] for i in call("GET", "/api/admin/labels")[1].get("items", [])}
    for en, zh, color in LABELS:
        if en in existing or zh in existing:
            continue
        code, res = call("POST", "/api/admin/labels", {
            "i18n": {"en": {"name": en, "description": f"Synthetic label {en}"}, "zh-CN": {"name": zh, "description": f"合成标签 {zh}"}},
            "color": color,
            "pinned": True,
        })
        print("label", en, code, res.get("error", ""))
    return [i["id"] for i in call("GET", "/api/admin/labels")[1].get("items", [])]


def decorate():
    code, page = call("GET", "/api/v1/threads?view=all&limit=100&q=Polish")
    items = page.get("items", []) if isinstance(page, dict) else []
    target = next((t for t in items if "many labels" in t.get("subject", "")), None)
    if not target:
        print("labelled mail not synced yet; run again after the sync")
        return
    mid = target.get("latestMessageId")
    ids = label_ids()
    print("labels on", mid, call("PUT", f"/api/v1/messages/{mid}/labels", {"add": ids[:8]})[0])
    print("star", call("POST", "/api/v1/messages/batch", {"ids": [mid], "action": "star"})[0])


def main():
    status = call("GET", "/api/auth/status")[1]
    if status.get("needsSetup"):
        sys.exit("run seed.py first")
    call("POST", "/api/auth/login", ADMIN)
    if "--decorate-only" not in sys.argv:
        mails = build()
        with smtplib.SMTP(*SMTP) as s:
            for m in mails:
                s.send_message(m)
        print(f"sent {len(mails)} messages")
        time.sleep(2)
        call("POST", "/api/admin/accounts/sync")
        time.sleep(8)
    decorate()
    print("done; the sync may need another minute before every list shows everything")


if __name__ == "__main__":
    main()
