#!/usr/bin/env python3
"""Tiny OpenAI-compatible chat stub for exercising the DaMail assistant stream by hand.

It answers `POST /v1/chat/completions` (stream: true) the way a real model would: the first round of a
question asks for the `search_emails` tool, the second round (after the tool result) streams a markdown
answer that cites a message with `[#<id>]`, slowly enough to try "stop". All text is synthetic.

Usage:  python3 tools/assistant-stub/stub.py [--port 19099] [--cite 1] [--delay 0.05]
Then point a channel of the test instance at http://<docker gateway, e.g. 172.20.0.1>:19099/v1
(PUT /api/admin/ai, provider "openai"). Stop it with Ctrl-C; do not leave it running.
"""

import argparse
import json
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


def chunk(delta, finish=None, usage=None):
    body = {"id": "stub", "object": "chat.completion.chunk", "model": "stub-model", "choices": []}
    if delta is not None:
        body["choices"] = [{"index": 0, "delta": delta, "finish_reason": finish}]
    if usage is not None:
        body["usage"] = usage
    return f"data: {json.dumps(body)}\n\n".encode()


class Handler(BaseHTTPRequestHandler):
    cite = 1
    delay = 0.05

    def log_message(self, fmt, *args):
        pass

    def _json(self, code, payload):
        data = json.dumps(payload).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path.rstrip("/").endswith("/models"):
            self._json(200, {"object": "list", "data": [{"id": "stub-model", "object": "model"}]})
        else:
            self._json(404, {"error": "not found"})

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        request = json.loads(self.rfile.read(length) or b"{}")
        if not self.path.endswith("/chat/completions"):
            return self._json(404, {"error": "not found"})
        messages = request.get("messages", [])
        after_tool = any(m.get("role") == "tool" for m in messages)
        title_request = "title" in json.dumps(messages[:1]).lower() and not request.get("tools")
        if not request.get("stream"):
            text = '{"title": "Stub chat"}' if title_request else "ok"
            return self._json(200, {"id": "stub", "object": "chat.completion", "choices": [{"index": 0, "message": {"role": "assistant", "content": text}, "finish_reason": "stop"}], "usage": {"prompt_tokens": 5, "completion_tokens": 3, "total_tokens": 8}})

        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Cache-Control", "no-cache")
        self.end_headers()
        out = self.wfile
        try:
            if not after_tool:
                out.write(chunk({"role": "assistant", "content": "Let me look. "}))
                args = json.dumps({"query": "is:unread", "limit": 3})
                call = {"index": 0, "id": "call_1", "type": "function", "function": {"name": "search_emails", "arguments": args}}
                out.write(chunk({"tool_calls": [call]}, finish="tool_calls"))
                out.write(chunk(None, usage={"prompt_tokens": 40, "completion_tokens": 12, "total_tokens": 52}))
            else:
                pieces = [
                    "You have a **new message** ", f"[#{self.cite}]", ".\n\n",
                    "- First point\n", "- Second point with `code`\n\n",
                    "```python\n", "print('hello')\n", "```\n\n",
                    "A link: [example](https://example.com). ", "Done.",
                ]
                out.write(chunk({"role": "assistant", "content": ""}))
                for piece in pieces:
                    for ch in piece:
                        out.write(chunk({"content": ch}))
                        out.flush()
                        time.sleep(self.delay / 5)
                out.write(chunk({}, finish="stop"))
                out.write(chunk(None, usage={"prompt_tokens": 80, "completion_tokens": 40, "total_tokens": 120}))
            out.write(b"data: [DONE]\n\n")
            out.flush()
        except (BrokenPipeError, ConnectionResetError):
            pass


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=19099)
    parser.add_argument("--cite", type=int, default=1, help="message id the answer cites")
    parser.add_argument("--delay", type=float, default=0.05)
    args = parser.parse_args()
    Handler.cite, Handler.delay = args.cite, args.delay
    ThreadingHTTPServer(("0.0.0.0", args.port), Handler).serve_forever()


if __name__ == "__main__":
    main()
