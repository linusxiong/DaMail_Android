#!/usr/bin/env python3
"""Deliver a small, realistic-looking set of synthetic mail for store and README screenshots.
Everything is invented (example.* domains, made-up names); nothing comes from a real mailbox.
Run after seed.py, then run seed.py once more (or wait for the sync) so DaMail ingests it. Then add what the AI would say (the
test instance has none), so that the category tabs and the summary have something to show:
    python3 tools/testenv/seed_showcase.py
    python3 tools/testenv/seed_showcase.py --insights
"""
import smtplib
import sys
import time
from email.message import EmailMessage
from email.utils import formatdate, make_msgid

import seed_summaries

SMTP = ("127.0.0.1", 13025)

# The mail of the reading screenshot, long enough to fill the page.
ROADMAP = """Hi Alice,

Thanks for the draft, it reads well. The order of the first two months makes sense to me, and the team is happy with the scope.

Two questions on the sync milestone:

1. Can offline changes wait until February? Then the beta could start two weeks earlier.
2. Who owns the migration guide?

I also added a few comments to the timeline. The review with the whole team is on Thursday, so it would help to have the numbers for the budget page by Wednesday evening.

Can we talk tomorrow at 10?

Best,
Maya"""

# subject -> category, facts, summary per message; see seed_summaries.py. Mail without an entry stays in "Primary".
INSIGHTS = {
    "Re: Q1 roadmap draft": (
        "work",
        {"actionItems": ["Send the budget numbers by Wednesday", "Decide who owns the migration guide"]},
        ["Maya likes the roadmap, suggests moving offline changes to February for an earlier beta, and wants to talk tomorrow at 10."],
    ),
    "Your December invoice is ready": (
        "finance",
        {"amounts": [{"value": 24, "currency": "USD", "label": "Total"}], "dueDate": "2026-12-30"},
        ["December invoice over 24.00 USD, charged to the card on December 30."],
    ),
    "Your statement for November": ("finance", {"dueDate": "2026-12-22"}, ["The November statement shows a balance of 1,286.40 USD."]),
    "Issue #142: compose tips, release notes and more": ("marketing", {}, ["Tips for faster lists and reproducible builds."]),
}

# Oldest first: the last one sent ends up on top of the inbox.
MAILS = [
    ("Daniel Ortiz <daniel@team.example>", "alice@local.test", "Notes from the interviews",
     "Both candidates did well. My notes are in the shared folder; I would invite the second one for the final round."),
    ("Grace Kim <grace@legal.example>", "bob@local.test", "Contract: two small changes",
     "Two small changes in section 4, both marked. If they work for you, I can send the final version today."),
    ("陈晨 <chen.chen@studio.example>", "alice@local.test", "周末爬山，要一起吗？",
     "天气预报说周六是晴天，我们打算早上八点在东门集合，中午前下山吃饭。来的话说一声。"),
    ("Sam Rivera <sam@team.example>", "alice@local.test", "Lunch next Tuesday?",
     "I am in the office next Tuesday. Lunch at the new place around the corner, 12:30?"),
    ("Example Cloud <billing@cloud.example>", "alice@local.test", "Your December invoice is ready",
     "Hi Alice,\n\nYour invoice for December is ready: $24.00, due on December 30.\nThe card ending in 4242 will be charged automatically.\n\nExample Cloud Billing"),
    ("Open Source Weekly <news@oss.example>", "alice@local.test", "Issue #142: compose tips, release notes and more",
     "This week: faster lists in Compose, three release notes worth reading, and a short guide to reproducible builds."),
    ("周雨 <zhou.yu@studio.example>", "alice@local.test", "周五设计评审：新版首页",
     "Alice 你好：\n\n周五下午三点在 3 号会议室评审新版首页，原型链接已更新。\n请提前看一下导航栏和空状态的两个方案。\n\n周雨"),
    ("Travel Desk <trips@air.example>", "bob@local.test", "Itinerary: Shanghai → Tokyo, Jan 18",
     "Booking confirmed. Flight EX 216 departs Jan 18 at 09:40, seat 23A. Online check-in opens 24 hours before departure."),
    ("Maya Chen <maya@team.example>", "alice@local.test", "Re: Q1 roadmap draft",
     ROADMAP),
    ("物业服务中心 <service@estate.example>", "bob@local.test", "关于本周六停水的通知",
     "各位业主：本周六上午 9:00 至 12:00 进行管道检修，期间暂停供水，请提前做好储水准备。"),
    ("Example Bank <alerts@bank.example>", "alice@local.test", "Your statement for November",
     "Your November statement is available. Statement balance: $1,286.40. Minimum payment due Dec 22."),
    ("Leo Park <leo@design.example>", "alice@local.test", "Photos from the offsite 📸",
     "Uploaded about 80 photos from last week's offsite. The shared album link is inside — let me know which ones you want for the blog."),
]


def main():
    if "--insights" in sys.argv:
        seed_summaries.write(INSIGHTS)
        return
    with smtplib.SMTP(*SMTP) as smtp:
        for sender, to, subject, body in MAILS:
            m = EmailMessage()
            m["From"] = sender
            m["To"] = to
            m["Subject"] = subject
            m["Date"] = formatdate(localtime=False)
            m["Message-ID"] = make_msgid(domain="example.com")
            m.set_content(body)
            smtp.send_message(m)
            time.sleep(1.1)  # distinct Date headers, so the order in the inbox is stable
    print(f"sent {len(MAILS)} showcase messages")
    print("run seed.py once more (or wait for the sync) so DaMail ingests them")


if __name__ == "__main__":
    main()
