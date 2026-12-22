#!/usr/bin/env python3
"""Give some mail of the local test instance an AI summary with facts (codes, amounts, a due date, a tracking number,
things to do). The test instance has no AI, so the rows go straight into its database.

Run after seed.py and seed_reader.py, once the mail is synced. Everything is synthetic; mail that is not there is skipped.
    python3 tools/testenv/seed_summaries.py
"""
import json
import subprocess

DB_CONTAINER = "damail-testenv-db-1"

# subject (exact) -> category, facts, summary per message of the conversation (oldest first; "" = none)
MAILS = {
    "Layout: invoice table": (
        "finance",
        {"amounts": [{"value": 120, "currency": "USD", "label": "Total"}], "dueDate": "2026-12-28", "actionItems": ["Pay invoice 1042"]},
        ["Invoice 1042 covers five services and totals 120.00 USD, due on December 28."],
    ),
    "Layout: letter with signature": (
        "work",
        {"codes": ["402913"], "trackingNumbers": ["EX123456789US"]},
        ["Nora sends the sign-in code for the shared folder and the tracking number of the parcel with the printed contracts."],
    ),
    "Re: Project kickoff": (
        "work",
        {},
        [
            "Proposes to start the project on Monday and asks who can join.",
            "Can join from ten and will bring the budget.",
            "Confirms Monday at ten; the agenda follows tonight.",
        ],
    ),
}


def psql(sql):
    out = subprocess.run(
        ["docker", "exec", DB_CONTAINER, "psql", "-U", "damail", "-At", "-c", sql], capture_output=True, text=True, check=False
    )
    if out.returncode != 0:
        print("psql failed:", out.stderr.strip())
    return out.stdout


def text(value):
    return "'" + value.replace("'", "''") + "'"


def write(mails):
    """Categories, facts and summaries for [mails] (same shape as MAILS) into the database."""
    empty = {"codes": [], "amounts": [], "dueDate": None, "trackingNumbers": [], "actionItems": []}
    for subject, (category, facts, summaries) in mails.items():
        ids = psql(
            f"select id from messages where thread_id = (select thread_id from messages where subject = {text(subject)} "
            "order by date desc limit 1) order by date, id"
        ).split()
        extracted = text(json.dumps({**empty, **facts}))
        for mid, summary in zip(ids, summaries):
            psql(
                "insert into message_insights (message_id, category, priority, summary, needs_reply, extracted, model) values "
                f"({int(mid)}, '{category}', 'normal', {text(summary)}, false, {extracted}::jsonb, 'test') "
                "on conflict (message_id) do update set category = excluded.category, summary = excluded.summary, "
                "extracted = excluded.extracted"
            )
        print(subject, "->", len(ids), "messages")


if __name__ == "__main__":
    write(MAILS)
