#!/usr/bin/env python3
"""A fake OpenAI-compatible model for the local test instance, so assistant answers really stream.

The test instance has no AI provider. This stub answers `POST /v1/chat/completions` like an OpenAI chat model:
- first turn of a question: a few "reasoning" deltas, then one tool call (the first tool whose name contains
  "search", with arguments filled from its JSON schema), so the app shows a running and a finished step;
- after the tool result: a long markdown answer (headings, paragraphs, a table, lists, a quote, a code block)
  that cites the message ids found in the tool result as `[#id]`, streamed in small pieces;
- non-streaming calls that want JSON (the analysis of a mail, "Summarize" in the app): a fixed analysis after three seconds;
- other non-streaming calls (titles and the like): a short fixed text.
Everything is synthetic. Use it only with the local test instance (tools/testenv), never with a real server.

    python3 tools/testenv/llm_stub.py [--host 172.20.0.1] [--port 18995] [--delay 0.05] [--chunk 6]

Then point a model channel at it (provider "openai", base URL http://<host>:<port>/v1, any key, model "stub-model"),
e.g. with `PUT /api/admin/ai` on the test instance (see docs/spec/testing.md).
"""
import argparse
import json
import re
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MODEL = "stub-model"

REASONING = ["先看用户问的是哪类邮件，", "再用搜索工具找最近的账单，", "最后按到期时间整理成表格。"]


# What the server's analysis of one mail expects back (every field of its schema).
INSIGHT = {
    "category": "work",
    "priority": "normal",
    "summary": "A synthetic summary from the stub: the sender asks for a reply before Friday and attaches the figures.",
    "needs_reply": True,
    "verification_codes": [],
    "amounts": [],
    "due_date": None,
    "tracking_numbers": [],
    "action_items": ["Reply before Friday"],
}


def answer(ids):
    a, b, c, d = (ids + [0, 0, 0, 0])[:4]
    return f"""本周找到 {len(ids) or 4} 封和账单相关的邮件，其中两封需要尽快处理 [#{a}] [#{b}]。下面按到期时间整理。

## 需要处理

| 邮件 | 发件人 | 到期 | 金额 |
|---|---|---|---|
| 年度订阅即将自动续费 [#{a}] | Acme Billing | 12-20 | $119.00 |
| 套餐账单 [#{b}] | Example Analytics | 12-28 | $49.00 |
| 云存储套餐与发票 [#{c}] | Cloud Storage | 2027-01-02 | ¥218.00 |

1. **续费确认**：Acme 会在 12 月 20 日自动扣款，不需要的话先在账户页取消，见 [#{a}]。
2. **用量接近上限**：本月已用 82% 的事件额度，可以升级或清理旧事件 [#{b}]。
3. 云存储账单里有发票下载链接，报销时需要 [#{c}]。

## 可以稍后

- 域名续费提醒 [#{d}]：两个域名将在 30 天内到期，较早的是 2027-01-09。
- 上个月的对账单已经结清，不用处理。

> 提示：自动续费的订阅最好在扣款前 3 天确认，很多服务在扣款后不再退款。

如果要批量导出这些账单，可以在网页端的搜索里用下面的条件：

```text
category:finance after:2026-12-01 has:attachment
```

### 结论

先处理前两项；云存储和域名可以放到下周。需要的话我可以帮你起草一封取消订阅的邮件。"""


def schema_args(schema):
    props = (schema or {}).get("properties", {})
    out = {}
    for name in (schema or {}).get("required", list(props)[:1]):
        kind = props.get(name, {}).get("type", "string")
        # "Test" matches the subjects seed.py creates ("Test message N"), so the tool finds real messages to cite.
        out[name] = {"string": "Test", "integer": 5, "number": 5, "boolean": False, "array": [], "object": {}}.get(kind, "Test")
    return out


class Handler(BaseHTTPRequestHandler):
    def version_string(self):
        return "llm-stub"

    def log_message(self, fmt, *args):
        print("%s %s" % (self.command, self.path))

    def send_json(self, body, code=200):
        data = json.dumps(body, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path.rstrip("/").endswith("/models"):
            self.send_json({"object": "list", "data": [{"id": MODEL, "object": "model", "owned_by": "stub"}]})
        else:
            self.send_json({"error": "not found"}, 404)

    def do_POST(self):
        length = int(self.headers.get("Content-Length") or 0)
        req = json.loads(self.rfile.read(length) or b"{}")
        if not self.path.rstrip("/").endswith("/chat/completions"):
            return self.send_json({"error": "not found"}, 404)
        if not req.get("stream"):
            wants_json = bool(req.get("response_format"))
            if wants_json:
                time.sleep(3)  # long enough to see the app wait
            return self.send_json(
                {
                    "id": "stub",
                    "object": "chat.completion",
                    "model": MODEL,
                    "choices": [{"index": 0, "message": {"role": "assistant", "content": json.dumps(INSIGHT) if wants_json else "本周账单整理"}, "finish_reason": "stop"}],
                    "usage": {"prompt_tokens": 10, "completion_tokens": 5, "total_tokens": 15},
                }
            )
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Cache-Control", "no-cache")
        self.end_headers()
        messages = req.get("messages", [])
        tool_results = [m for m in messages if m.get("role") == "tool"]
        tools = [t.get("function", {}) for t in req.get("tools", [])]
        if tools and not tool_results:
            self.stream_tool_call(tools)
        else:
            text = " ".join(str(m.get("content", "")) for m in tool_results)
            ids = list(dict.fromkeys(int(x) for x in re.findall(r'"id"\s*:\s*(\d+)', text)))[:6]
            self.stream_text(answer(ids))

    def chunk(self, delta, finish=None):
        body = {"id": "stub", "object": "chat.completion.chunk", "model": MODEL, "choices": [{"index": 0, "delta": delta, "finish_reason": finish}]}
        self.wfile.write(("data: " + json.dumps(body, ensure_ascii=False) + "\n\n").encode())
        self.wfile.flush()

    def done(self):
        usage = {"id": "stub", "object": "chat.completion.chunk", "model": MODEL, "choices": [], "usage": {"prompt_tokens": 1200, "completion_tokens": 400, "total_tokens": 1600}}
        self.wfile.write(("data: " + json.dumps(usage) + "\n\ndata: [DONE]\n\n").encode())
        self.wfile.flush()

    def stream_tool_call(self, tools):
        tool = next((t for t in tools if "search" in t.get("name", "")), tools[0])
        for part in REASONING:
            self.chunk({"role": "assistant", "reasoning_content": part})
            time.sleep(ARGS.delay * 6)
        call = {"index": 0, "id": "call_stub_1", "type": "function", "function": {"name": tool["name"], "arguments": json.dumps(schema_args(tool.get("parameters")), ensure_ascii=False)}}
        self.chunk({"role": "assistant", "tool_calls": [call]})
        self.chunk({}, "tool_calls")
        self.done()

    def stream_text(self, text):
        for i in range(0, len(text), ARGS.chunk):
            self.chunk({"role": "assistant", "content": text[i : i + ARGS.chunk]})
            time.sleep(ARGS.delay)
        self.chunk({}, "stop")
        self.done()


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--host", default="172.20.0.1")
    p.add_argument("--port", type=int, default=18995)
    p.add_argument("--delay", type=float, default=0.05, help="seconds between text pieces")
    p.add_argument("--chunk", type=int, default=6, help="characters per text piece")
    ARGS = p.parse_args()
    print(f"llm stub on http://{ARGS.host}:{ARGS.port}/v1")
    ThreadingHTTPServer((ARGS.host, ARGS.port), Handler).serve_forever()
