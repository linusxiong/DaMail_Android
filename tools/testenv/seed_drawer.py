#!/usr/bin/env python3
"""Fill the local test instance with the data the navigation drawer needs to look realistic.

Synthetic only. Run after seed.py (admin user, alice and bob). Idempotent: existing labels, accounts and
folders are reused.

  - labels: two dozen, some with very long names in both languages, a few not pinned (the drawer hides those),
    spread over the existing mail so the unread and total counters differ
  - categories: message insights for part of the mail (the test instance has no AI), so the category rows have counters
  - mailboxes: carol, dave (a very long name) and erin (wrong password: shows as a failed mailbox)
  - folders: Sent, Drafts, Junk, Trash, Archive and two custom ones (one with a long name) on alice, with a few mails

Usage: python3 tools/testenv/seed_drawer.py [--accounts] [--folders] [--labels] [--categories]  (default: all)
"""
import http.cookiejar
import json
import smtplib
import subprocess
import sys
import time
import urllib.request
import zlib
from email.message import EmailMessage

BASE = "http://127.0.0.1:18787"
ADMIN = {"username": "admin", "password": "admin-pass-123"}
DB_CONTAINER = "damail-testenv-db-1"
APP_CONTAINER = "damail-testenv-app-1"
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


LABELS = [
    # (en, zh, color, pinned); the server caps a name at 20 characters and allows only the Ant Design presets
    ("Invoices", "发票", "blue", True),
    ("Receipts", "收据", "orange", True),
    ("Team", "团队", "purple", True),
    ("Family and friends", "家人朋友", "cyan", True),
    ("Travel and bookings", "旅行行程与预订安排", "green", True),
    ("Taxes 2026", "2026 税务", "magenta", True),
    ("Later", "稍后", "gold", True),
    ("Atlas Q4 planning", "阿特拉斯项目季度规划", "geekblue", True),
    ("Subscriptions", "订阅", "volcano", True),
    ("Bank statements 2026", "银行对账单与信用卡账单通知提醒", "lime", True),
    ("Recipes", "食谱", "orange", True),
    ("Reading list", "阅读清单", "cyan", True),
    ("Home and garden", "家居园艺", "green", True),
    ("Health", "健康", "magenta", True),
    ("Kids school", "孩子学校", "orange", True),
    ("Insurance", "保险", "blue", True),
    ("Open source", "开源", "purple", True),
    ("Meetups, conferences", "2026 年线下聚会与行业大会", "gold", True),
    ("Warranty", "保修", "volcano", True),
    ("Pets", "宠物", "lime", True),
    ("Legal", "法务", "geekblue", True),
    ("Archive 2024", "2024 归档", "blue", True),
    ("Scratch", "草稿箱外", "cyan", False),
    ("Hidden helper", "隐藏辅助", "cyan", False),
]
# The server reads extracted.codes.length when it lists threads: all fields must exist.
EXTRACTED = '{"codes":[],"amounts":[],"dueDate":null,"trackingNumbers":[],"actionItems":[]}'
CATEGORIES = ["work", "personal", "finance", "shipping", "notification", "social", "marketing", "verification"]
EXTRA_ACCOUNTS = [
    # (name, user, password, color)
    ("Carol", "carol@local.test", "carol@local.test", "#13A8A8"),
    ("Atlas Project Operations and Compliance Shared Mailbox", "dave@local.test", "dave@local.test", None),
    ("Erin (wrong password)", "erin@local.test", "not-the-password", None),
]
FOLDERS = ["Sent", "Drafts", "Junk", "Trash", "Archive", "Projects", "Atlas Q4 planning and compliance review archive 2026"]


def psql(sql):
    out = subprocess.run(
        ["docker", "exec", DB_CONTAINER, "psql", "-U", "damail", "-At", "-c", sql], capture_output=True, text=True, check=False
    )
    if out.returncode != 0:
        print("psql failed:", out.stderr.strip())
    return out.stdout


def labels():
    existing = {i["name"] for i in call("GET", "/api/admin/labels")[1].get("items", [])}
    for en, zh, color, pinned in LABELS:
        if en in existing or zh in existing:
            continue
        code, res = call("POST", "/api/admin/labels", {
            "i18n": {"en": {"name": en, "description": f"Synthetic label {en}"}, "zh-CN": {"name": zh, "description": f"合成标签 {zh}"}},
            "color": color,
            "pinned": pinned,
        })
        print("label", en, code, res.get("error", ""))
    items = call("GET", "/api/admin/labels")[1].get("items", [])
    ids = [i["id"] for i in items]
    code, page = call("GET", "/api/v1/threads?view=all&limit=100")
    mails = [t["latestMessageId"] for t in page.get("items", [])] if isinstance(page, dict) else []
    if not mails:
        print("no mail to label yet")
        return
    # Label n goes on (n % 6) + 1 consecutive mails, so counters range from 1 to 6 and the unread part differs.
    for n, label_id in enumerate(ids):
        start = (n * 5) % max(1, len(mails))
        chosen = [mails[(start + k) % len(mails)] for k in range((n % 6) + 1)]
        for mid in chosen:
            call("PUT", f"/api/v1/messages/{mid}/labels", {"add": [label_id]})
    print("labels assigned:", len(ids))


def categories():
    code, page = call("GET", "/api/v1/threads?view=all&limit=100")
    mails = [t["latestMessageId"] for t in page.get("items", [])] if isinstance(page, dict) else []
    rows = []
    for n, mid in enumerate(mails):
        if n % 4 == 3:
            continue  # some mail stays uncategorised
        rows.append(f"({int(mid)}, '{CATEGORIES[n % len(CATEGORIES)]}', 'normal', 'Synthetic summary', false, '{EXTRACTED}'::jsonb, 'test')")
    if rows:
        psql(
            "insert into message_insights (message_id, category, priority, summary, needs_reply, extracted, model) values "
            + ",".join(rows)
            + " on conflict (message_id) do nothing"
        )
    print("insights:", len(rows))
    # Some read mail, so a few counters are plain totals (not bold) and the unread ones differ from them.
    read = [mid for n, mid in enumerate(mails) if n % 3 == 0]
    if read:
        print("mark read", len(read), call("POST", "/api/v1/messages/batch", {"ids": read, "action": "read"})[0])


def smtp_touch(addresses):
    """GreenMail creates a mailbox (login = password = the address) on the first delivery."""
    with smtplib.SMTP("127.0.0.1", 13025) as s:
        for address in addresses:
            m = EmailMessage()
            m["From"] = "Seeder <seed@example.com>"
            m["To"] = address
            m["Subject"] = f"Hello {address}"
            m.set_content("Synthetic message.")
            s.send_message(m)


def accounts():
    smtp_touch([a[1] for a in EXTRA_ACCOUNTS])
    existing = {a["email"] for a in call("GET", "/api/admin/accounts")[1]}
    for name, email, secret, color in EXTRA_ACCOUNTS:
        if email in existing:
            continue
        body = {
            "name": name, "email": email, "provider": "custom",
            "imapHost": "127.0.0.1", "imapPort": 3143, "imapSecure": False,
            "smtpHost": "127.0.0.1", "smtpPort": 3025, "smtpSecure": False,
            "username": email, "secret": secret, "syncSinceDays": 0,
        }
        if color:
            body["color"] = color
        code, res = call("POST", "/api/admin/accounts", body)
        print("account", email, code, res.get("error", ""))


def imap(commands):
    """Plain IMAP to GreenMail through the app container (its network namespace). commands: [(line, literal or None)]."""
    proc = subprocess.Popen(
        ["docker", "exec", "-i", APP_CONTAINER, "nc", "127.0.0.1", "3143"],
        stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, bufsize=1,
    )

    def read_until(tag):
        while True:
            line = proc.stdout.readline()
            if not line or line.startswith(tag) or line.startswith("+"):
                return line

    proc.stdout.readline()  # greeting
    for i, (line, literal) in enumerate(commands, start=1):
        tag = f"a{i}"
        proc.stdin.write(f"{tag} {line}\r\n")
        proc.stdin.flush()
        reply = read_until(tag)
        if literal is not None and reply.startswith("+"):
            proc.stdin.write(literal + "\r\n")
            proc.stdin.flush()
            reply = read_until(tag)
        if "NO" in reply.split(" ")[1:2] or "BAD" in reply.split(" ")[1:2]:
            print("imap:", line.split(" ")[0], reply.strip())
    proc.stdin.write("z LOGOUT\r\n")
    proc.stdin.flush()
    proc.stdin.close()
    try:
        proc.wait(timeout=5)
    except subprocess.TimeoutExpired:
        proc.kill()  # nc does not always leave when the server hangs up


def message(subject, sender, to="alice@local.test"):
    return (
        f"From: {sender}\r\nTo: {to}\r\nSubject: {subject}\r\nDate: Mon, 14 Dec 2026 10:00:00 +0000\r\n"
        f"Message-ID: <{zlib.crc32(subject.encode())}.drawer@example.com>\r\nContent-Type: text/plain; charset=utf-8\r\n\r\nSynthetic message."
    )


def folders():
    commands = [("LOGIN alice alice-pass", None)]
    for name in FOLDERS:
        commands.append((f'CREATE "{name}"', None))
    for folder, count in (("Sent", 3), ("Projects", 4), ("Atlas Q4 planning and compliance review archive 2026", 2), ("Junk", 2)):
        for i in range(count):
            body = message(f"{folder} message {i + 1}", "Synthetic Sender <sender@example.com>")
            flags = "(\\Seen)" if folder == "Sent" else "()"
            commands.append((f'APPEND "{folder}" {flags} {{{len(body)}}}', body))
    imap(commands)
    time.sleep(1)
    print("folders created; syncing")
    call("POST", "/api/admin/accounts/sync")


def main():
    status = call("GET", "/api/auth/status")[1]
    if status.get("needsSetup"):
        sys.exit("run seed.py first")
    print("login", call("POST", "/api/auth/login", ADMIN)[0])
    wanted = {a for a in sys.argv[1:] if a.startswith("--")} or {"--accounts", "--folders", "--labels", "--categories"}
    if "--folders" in wanted:
        folders()
    if "--accounts" in wanted:
        accounts()
        call("POST", "/api/admin/accounts/sync")
    if "--labels" in wanted:
        labels()
    if "--categories" in wanted:
        categories()


if __name__ == "__main__":
    main()
