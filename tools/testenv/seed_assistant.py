#!/usr/bin/env python3
"""Realistic assistant conversations for the local test instance (all synthetic: example.com, no real data).

The test instance has no AI provider, so answers are written straight into `assistant_conversations`
(through the test database container). They follow the shapes the real prompts produce
(server/src/catalog/prompts.ts): a table of mails with `subject [#id]` in the first column, inline
citations in paragraphs and lists, a citation the server does not know, a web link, a code block.
Citations use real message ids from the local database, so a tap can open a real thread.

Run after seed.py:
    python3 tools/testenv/seed_assistant.py
Idempotent: conversations with these titles are replaced.
"""
import json
import subprocess
import sys

DB = ["docker", "exec", "-i", "damail-testenv-db-1", "psql", "-U", "damail", "-d", "damail", "-v", "ON_ERROR_STOP=1", "-At"]
UNKNOWN_ID = 999999


def psql(sql, params=None):
    cmd = list(DB)
    for k, v in (params or {}).items():
        cmd += ["-v", f"{k}={v}"]
    out = subprocess.run(cmd, input=sql, capture_output=True, text=True)
    if out.returncode != 0:
        sys.exit(out.stderr)
    return out.stdout


def message_ids(n):
    rows = psql("select id from messages order by id limit %d;" % n).split()
    if len(rows) < n:
        sys.exit("run seed.py first: not enough messages")
    return [int(r) for r in rows]


def content_zh(ids):
    a, b, c, d, e, f = ids[:6]
    return f"""本周共找到 4 封与账单相关的邮件，其中 2 封需要尽快处理 [#{a}] [#{b}]。

## 账单与订阅

| 邮件 | 发件人 | 时间 | 要点 |
|---|---|---|---|
| Acme Sound Beacon Premium 年度订阅即将自动续费 [#{a}] | Acme Billing | 12-14 09:12 | 12-20 扣款 $119.00，可在账户页取消 |
| Example Web Analytics Business 套餐账单 [#{b}] | Example Analytics | 昨天 | 本月 $49.00，已用 82% 的事件额度 |
| 云存储 2 TB 套餐账单与发票下载链接 [#{c}] | Cloud Storage | 12-12 18:40 | 下次扣款 2027-01-02，金额 ¥218.00 |
| 域名续费提醒 [#{d}] | Registrar | 12-10 | 两个域名将在 30 天内到期 |

## 需要处理

1. 续费确认：Acme Sound Beacon 将在 12 月 20 日自动扣款，见 [#{a}]
2. 套餐用量接近上限，建议升级或清理事件，见 [#{b}]
3. 已经不再使用的订阅可以取消，参考 [#{c}]，也可以先看看[官方说明](https://mail.example.com/help/billing)

- 域名邮件 [#{d}] 里有两个到期日，较早的是 2027-01-09
- 另有一封邮件 [#{UNKNOWN_ID}] 服务器上已经找不到
- 上个月的对账单 [#{e}]，[#{f}]

结论：先处理前两项，其余可以放到下周。"""


def content_en(ids):
    a, b, c = ids[:3]
    return f"""Three newsletters look safe to unsubscribe from [#{a}] [#{b}] [#{c}].

| Email | From | Time | Note |
|---|---|---|---|
| Weekly digest of everything that happened in the open source ecosystem this week [#{a}] | Digest | Yesterday | 41 issues, never opened |
| Quarterly report attached [#{b}] | Finance | 11-02 12:33 | One click unsubscribe |

```
POST /api/v1/unsubscribe
```
"""


CONVERSATIONS = [
    ("本周账单（含表格与引用）", content_zh, "本周有哪些账单需要处理？"),
    ("Newsletters that can go (tables)", content_en, "Which newsletters can I unsubscribe from?"),
]


def main():
    ids = message_ids(8)
    user_id = int(psql("select id from users order by id limit 1;").strip())
    for title, build, question in CONVERSATIONS:
        messages = [
            {"role": "user", "content": question},
            {
                "role": "assistant",
                "content": build(ids),
                "steps": [{"id": "s1", "label": "search_mail", "status": "ok", "summary": "4 results"}],
            },
        ]
        psql(
            "delete from assistant_conversations where title = :'title';"
            " insert into assistant_conversations (user_id, title, messages) values (:'uid', :'title', :'msgs'::jsonb);",
            {"title": title, "uid": user_id, "msgs": json.dumps(messages, ensure_ascii=False)},
        )
    print(f"seeded {len(CONVERSATIONS)} conversations with citations of messages {ids[:6]} and unknown {UNKNOWN_ID}")


main()
