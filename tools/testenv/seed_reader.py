#!/usr/bin/env python3
"""Deliver reader-oriented test mail to the local GreenMail mailboxes: attachments, inline (cid)
images, remote images, risky links, unsubscribe headers, a multi-message thread.

All content is synthetic (example.com / local.test). Run after seed.py:
    python3 tools/testenv/seed_reader.py          # the whole set
    python3 tools/testenv/seed_reader.py --long   # only the long mails
    python3 tools/testenv/seed_reader.py --layouts   # only the page-layout samples (full-bleed designs, letters)
"""
import smtplib
import struct
import sys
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


LOREM = (
    "Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do eiusmod tempor incididunt ut labore et dolore "
    "magna aliqua. Ut enim ad minim veniam, quis nostrud exercitation ullamco laboris nisi ut aliquip ex ea commodo "
    "consequat. Duis aute irure dolor in reprehenderit in voluptate velit esse cillum dolore eu fugiat nulla pariatur."
)


def long_newsletter_mail():
    """A long newsletter: a wide fixed-width table, an inline image, many paragraphs, links near the bottom."""
    rows = "".join(
        f"<tr><td style='border:1px solid #ccc;padding:6px'>Item {i}</td><td style='border:1px solid #ccc;padding:6px'>{LOREM[:60]}</td>"
        f"<td style='border:1px solid #ccc;padding:6px'>{i * 7}.00</td></tr>"
        for i in range(1, 9)
    )
    paragraphs = "".join(f"<h3>Section {i}</h3><p>{LOREM}</p><p>{LOREM}</p>" for i in range(1, 25))
    m = base("Long newsletter with a wide table", "Newsroom <news@example.com>")
    m.set_content("Long newsletter. Plain fallback.")
    m.add_alternative(
        "<html><body style='font-family:sans-serif'>"
        "<table width='720' style='border-collapse:collapse'>" + rows + "</table>"
        "<p><img src='cid:banner@example.com' width='600' height='200' alt='banner'></p>"
        + paragraphs +
        "<p>The end: <a href='https://example.com/read-more'>read more</a></p>"
        "</body></html>",
        subtype="html",
    )
    m.get_payload()[1].add_related(png(600, 200, (250, 140, 22)), "image", "png", cid="<banner@example.com>", disposition="inline", filename="banner.png")
    return m


def long_plain_mail():
    body = "\n\n".join(f"Paragraph {i}. {LOREM}" for i in range(1, 40))
    m = base("Long plain-text mail", "Plain Sender <plain@example.com>")
    m.set_content(body + "\n\nLast line, see https://example.com/last")
    return m


def long_thread_mails():
    """Three long HTML messages in one thread, to expand several at once."""
    out = []
    prev = None
    for n, who in enumerate(["Ann <ann@example.com>", "Ben <ben@example.com>", "Cy <cy@example.com>"], start=1):
        m = base("Long thread " + "with a rather long subject line that wraps " * 2, who, to="alice@local.test")
        if prev is not None:
            m["In-Reply-To"] = prev["Message-ID"]
            m["References"] = prev["Message-ID"]
        paragraphs = "".join(f"<p>Message {n}, paragraph {i}. {LOREM}</p>" for i in range(1, 14))
        quote = "<blockquote>Earlier text quoted here.<br>" + LOREM + "</blockquote>" if prev is not None else ""
        m.set_content(f"Message {n}")
        m.add_alternative(f"<html><body>{paragraphs}{quote}<p>End of message {n}.</p></body></html>", subtype="html")
        out.append(m)
        prev = m
    return out


def own_mail():
    """Mail from the account to itself: counts as the user's own, so the follow-up reminder shows."""
    m = base("Waiting for your answer: contract draft", "Alice <alice@local.test>", to="alice@local.test")
    m.set_content("Could you confirm the contract draft by Friday?\n\nAlice")
    return m


def html_mail(subject, sender, html, text="Plain fallback."):
    m = base(subject, sender)
    m.set_content(text)
    m.add_alternative(html, subtype="html")
    return m


STORY = (
    "<tr><td style='padding:20px 24px;border-bottom:1px solid #e5e5ea'><img src='https://images.example.com/story-{0}.jpg' width='552' "
    "height='200' alt='Story {0}' style='display:block'><h2 style='font-size:20px;margin:16px 0 6px'>Story number {0}</h2>"
    "<p style='margin:0;font-size:15px;line-height:22px;color:#444'>" + LOREM + " <a href='https://example.com/story-{0}'>Read on</a></p></td></tr>"
)


def fixed_newsletter_mail():
    """The classic 600 px table on a tinted page: the tint and the header bar must reach both screen edges."""
    stories = "".join(STORY.format(i) for i in range(1, 4))
    return html_mail(
        "Layout: 600 px newsletter",
        "Table Weekly <weekly@example.com>",
        "<html><head><meta name='viewport' content='width=device-width, initial-scale=1'><title>Weekly</title></head>"
        "<body style='margin:0;padding:0;background-color:#e8eefc'>"
        "<div style='display:none;max-height:0;overflow:hidden'>Hidden preview text of the newsletter</div>"
        "<table width='100%' cellpadding='0' cellspacing='0' border='0' bgcolor='#e8eefc'><tr><td align='center'>"
        "<table width='600' cellpadding='0' cellspacing='0' border='0' align='center' bgcolor='#ffffff'>"
        "<tr><td bgcolor='#1a56db' style='padding:28px 24px;color:#ffffff;font-size:26px;font-weight:bold'>Table Weekly</td></tr>"
        + stories +
        "<tr><td bgcolor='#111827' style='padding:20px 24px;color:#9ca3af;font-size:12px'>You get this because you signed up. "
        "<a href='https://example.com/unsubscribe' style='color:#9ca3af'>Unsubscribe</a></td></tr>"
        "</table></td></tr></table></body></html>",
    )


def fluid_newsletter_mail():
    """A responsive template: it has its own small-screen rules, so it is laid out at the width of the phone."""
    return html_mail(
        "Layout: responsive newsletter",
        "Fluid Times <fluid@example.com>",
        "<html><head><style>.w{width:600px} @media only screen and (max-width:600px){.w{width:100%!important} h1{font-size:24px!important}}"
        "</style></head><body style='margin:0;background:#fff4e5'><center><table class='w' align='center' cellpadding='0' cellspacing='0' "
        "bgcolor='#ffffff'><tr><td bgcolor='#c2410c' style='padding:24px;color:#fff'><h1 style='margin:0'>Fluid Times</h1></td></tr>"
        "<tr><td style='padding:24px'><p>" + LOREM + "</p><p><a href='https://example.com/more' style='background:#c2410c;color:#fff;"
        "padding:12px 20px;border-radius:8px;text-decoration:none;display:inline-block'>Read more</a></p></td></tr></table></center></body></html>",
    )


def invoice_mail():
    rows = "".join(
        f"<tr><td style='padding:10px 0;border-bottom:1px solid #eee'>Service {i}</td>"
        f"<td align='right' style='padding:10px 0;border-bottom:1px solid #eee'>{i * 8}.00 USD</td></tr>"
        for i in range(1, 6)
    )
    return html_mail(
        "Layout: invoice table",
        "Example Cloud <billing@example.com>",
        "<html><body><table width='100%' cellpadding='0' cellspacing='0'><tr><td bgcolor='#0f766e' style='padding:20px 24px;color:#fff'>"
        "<b>Invoice 1042</b></td></tr><tr><td style='padding:16px 24px'><table width='100%' cellspacing='0'>" + rows + "</table></td></tr>"
        "</table></body></html>",
    )


def picture_mail():
    m = html_mail("Layout: picture only", "Poster <poster@example.com>", "<html><body><a href='https://example.com/poster'>"
                  "<img src='cid:poster@example.com' width='640' alt=''></a></body></html>")
    m.get_payload()[1].add_related(png(640, 900, (99, 60, 180)), "image", "png", cid="<poster@example.com>", disposition="inline", filename="poster.png")
    return m


def letter_mail():
    """What a person writes: text at the page margin, a signature with a small logo and table."""
    m = html_mail(
        "Layout: letter with signature",
        "Nora Lind <nora@example.com>",
        "<div dir='ltr'>Hi Alice,<div><br></div><div>Thanks for the call this morning. I have put the figures into the shared document; "
        "could you check the second page before Friday?</div><div><br></div><div>Best,<br>Nora</div><div><br></div>"
        "<table cellpadding='0' cellspacing='0' border='0'><tr><td style='padding-right:12px'><img src='cid:sig@example.com' width='48' height='48'></td>"
        "<td style='font-size:13px;color:#666'>Nora Lind<br>Example Studio &middot; <a href='https://example.com'>example.com</a></td></tr></table></div>",
    )
    m.get_payload()[1].add_related(png(96, 96, (13, 148, 136)), "image", "png", cid="<sig@example.com>", disposition="inline", filename="logo.png")
    return m


def short_mail():
    m = base("Layout: short plain text", "Omar Reyes <omar@example.com>")
    m.set_content("Running ten minutes late.\nStart without me, the slides are at https://example.com/slides\n\nOmar")
    return m


def main():
    long_mails = [long_newsletter_mail(), long_plain_mail(), *long_thread_mails(), own_mail()]
    layouts = [fixed_newsletter_mail(), fluid_newsletter_mail(), invoice_mail(), picture_mail(), letter_mail(), short_mail()]
    # --long, --layouts: only that group, without repeating the base set.
    mails = long_mails if "--long" in sys.argv else layouts if "--layouts" in sys.argv else [
        inline_image_mail(),
        attachment_mail(),
        risky_link_mail(),
        unsubscribe_mail(),
        *thread_mails(),
        *long_mails,
        *layouts,
    ]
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
