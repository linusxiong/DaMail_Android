#!/usr/bin/env python3
"""Deliver reader-oriented test mail to the local GreenMail mailboxes: attachments, inline (cid)
images, remote images, risky links, unsubscribe headers, a multi-message thread.

All content is synthetic (example.com / local.test). Run after seed.py:
    python3 tools/testenv/seed_reader.py
"""
import smtplib
import struct
import time
import urllib.request
import zlib
from email.message import EmailMessage
from email.utils import make_msgid, formatdate

SMTP = ("127.0.0.1", 13025)
BASE = "http://127.0.0.1:18787"


def png(width, height, rgb):
    """A solid-colour PNG, built by hand so no imaging library is needed."""
    row = b"\x00" + bytes(rgb) * width
    raw = zlib.compress(row * height)

    def chunk(kind, data):
        body = kind + data
        return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body) & 0xFFFFFFFF)

    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)) + chunk(b"IDAT", raw) + chunk(b"IEND", b"")


def base(subject, sender, to="alice@local.test", **headers):
    m = EmailMessage()
    m["From"] = sender
    m["To"] = to
    m["Subject"] = subject
    m["Date"] = formatdate(localtime=False)
    m["Message-ID"] = make_msgid(domain="example.com")
    for k, v in headers.items():
        m[k.replace("_", "-")] = v
    return m


def inline_image_mail():
    m = base("Inline image and remote content", "Gallery <gallery@example.com>")
    m.set_content("Plain fallback for the gallery mail.")
    m.add_alternative(
        "<html><body style='font-family:sans-serif'><h3>Gallery</h3>"
        "<p>Inline: <img src='cid:logo@example.com' width='120' height='60' alt='logo'></p>"
        "<p>Remote: <img src='https://images.example.com/pixel.png?u=1' width='40' height='40' alt='remote'></p>"
        "<p><a href='https://example.com/gallery'>Open gallery</a> or <a href='mailto:team@example.com?subject=Hello'>write us</a></p>"
        "</body></html>",
        subtype="html",
    )
    m.get_payload()[1].add_related(png(240, 120, (22, 119, 255)), "image", "png", cid="<logo@example.com>", disposition="inline", filename="logo.png")
    return m


def attachment_mail():
    m = base("Quarterly report attached", "Reports <reports@example.com>")
    m.set_content("Please find the report attached.\nVerification code: 482913\nTotal due: 120.50 USD by 2026-12-31.")
    m.add_attachment(b"%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n", maintype="application", subtype="pdf", filename="report-Q4.pdf")
    m.add_attachment(png(64, 64, (82, 196, 26)), maintype="image", subtype="png", filename="chart.png")
    m.add_attachment(b"a,b\n1,2\n", maintype="text", subtype="csv", filename="data.csv")
    return m


def risky_link_mail():
    m = base("Verify your account now", "Example Bank <security@examp1e-bank.com>")
    m.set_content("Verify at http://203.0.113.9/login")
    m.add_alternative(
        "<html><body><p>Your account is locked. Sign in at "
        "<a href='http://203.0.113.9/login'>https://www.example.com/secure</a> immediately.</p>"
        "<p><a href='https://bit.ly/abcd'>Click here</a></p></body></html>",
        subtype="html",
    )
    return m


def unsubscribe_mail():
    m = base(
        "Weekly digest",
        "Digest <news@example.com>",
        List_Unsubscribe="<https://example.com/unsub?t=abc>, <mailto:unsub@example.com?subject=unsubscribe>",
        List_Unsubscribe_Post="List-Unsubscribe=One-Click",
        List_Id="Digest <digest.example.com>",
    )
    m.set_content("Weekly digest. Read more at https://example.com/digest and email news@example.com.")
    m.add_alternative("<html><body><h2>Digest</h2><p>Five stories this week.</p><table width='900'><tr><td>Wide table cell</td></tr></table></body></html>", subtype="html")
    return m


def thread_mails():
    first = base("Project kickoff", "Pat <pat@example.com>", to="alice@local.test, bob@local.test")
    first.set_content("Kickoff on Monday.\n\nPat")
    second = base("Re: Project kickoff", "Sam <sam@example.com>", to="pat@example.com", Cc="alice@local.test")
    second["In-Reply-To"] = first["Message-ID"]
    second["References"] = first["Message-ID"]
    second.set_content("Works for me.\n\n> Kickoff on Monday.")
    third = base("Re: Project kickoff", "Pat <pat@example.com>", to="sam@example.com", Cc="alice@local.test")
    third["In-Reply-To"] = second["Message-ID"]
    third["References"] = f"{first['Message-ID']} {second['Message-ID']}"
    third.set_content("Great, see everyone then.\n\n> Works for me.")
    third.add_alternative("<html><body><p>Great, see everyone then.</p><blockquote>Works for me.</blockquote></body></html>", subtype="html")
    return [first, second, third]


def main():
    mails = [inline_image_mail(), attachment_mail(), risky_link_mail(), unsubscribe_mail(), *thread_mails()]
    with smtplib.SMTP(*SMTP) as s:
        for m in mails:
            s.send_message(m)
    print(f"sent {len(mails)} messages")
    time.sleep(2)
    req = urllib.request.Request(BASE + "/api/auth/status")
    urllib.request.urlopen(req).read()
    print("run seed.py once more (or wait for the sync) so DaMail ingests them")


if __name__ == "__main__":
    main()
