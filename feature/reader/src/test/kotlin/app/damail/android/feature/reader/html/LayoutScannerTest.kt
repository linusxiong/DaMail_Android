package app.damail.android.feature.reader.html

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which mail fills the page edge to edge, which keeps the reading margin, and how wide each is laid out. */
class LayoutScannerTest {
    private fun layout(html: String) = HtmlPreparer.layoutOf(html)

    private fun designed(html: String) = assertTrue("expected a design", layout(html).designed)

    private fun text(html: String) = assertFalse("expected written text", layout(html).designed)

    // ---- designs ----

    private val newsletter =
        """
        <!DOCTYPE html PUBLIC "-//W3C//DTD XHTML 1.0 Transitional//EN"><html><head><title>Weekly</title>
        <style>p{margin:0}</style></head><body style="margin:0;background-color:#f4f4f4">
        <div style="display:none;max-height:0;overflow:hidden">Preview text nobody sees&nbsp;&zwnj;</div>
        <table width="100%" cellpadding="0" cellspacing="0" bgcolor="#f4f4f4"><tr><td align="center">
        <table width="600" cellpadding="0" cellspacing="0" align="center" bgcolor="#ffffff"><tr><td style="padding:24px">
        <h1>Weekly</h1><p>Five stories this week.</p></td></tr></table></td></tr></table></body></html>
        """

    @Test fun `a newsletter built from tables fills the page and is laid out at its own width`() {
        assertEquals(MailLayout(designed = true, viewportWidth = 600, colored = true), layout(newsletter))
    }

    @Test fun `a fluid template with its own small-screen rules is laid out at the screen width`() {
        val html =
            """<style>@media only screen and (max-width: 480px){.w{width:100%!important}}</style>
            <center><table class="w" width="600" style="width:600px"><tr><td style="padding:0 20px">Hello</td></tr></table></center>"""
        assertEquals(MailLayout(designed = true, viewportWidth = null), layout(html))
    }

    @Test fun `titles, styles and scripts are not text`() {
        val html = """<title>Weekly</title><style>p{margin:0}</style><script>x</script><table width="600"><tr><td>Hi</td></tr></table>"""
        assertEquals(MailLayout(designed = true, viewportWidth = 600), layout(html))
    }

    @Test fun `a component template with a max-width container is a design without a fixed width`() {
        val html =
            """<body style="word-spacing:normal;background-color:#f5f5f5;"><div style="background-color:#f5f5f5;">
            <!--[if mso | IE]><table align="center" width="600"><tr><td><![endif]-->
            <div style="margin:0px auto;max-width:600px;"><table align="center" border="0" cellpadding="0" cellspacing="0"
            role="presentation" style="width:100%;"><tbody><tr>
            <td style="direction:ltr;font-size:0px;padding:20px 0;text-align:center;"><div style="font-size:16px">Welcome</div>
            </td></tr></tbody></table></div></div></body>"""
        assertEquals(MailLayout(designed = true, viewportWidth = null, colored = true), layout(html))
    }

    @Test fun `an invoice in a full-width padded table is a design`() {
        val html =
            """<html><body bgcolor="#ffffff"><table width="100%" border="0" cellpadding="0" cellspacing="0"><tr>
            <td style="padding: 16px 24px; border-bottom: 1px solid #eee"><b>Invoice 1042</b></td></tr><tr><td style="padding:16px 24px">
            <table width="100%"><tr><td>Plan</td><td align="right">24.00</td></tr></table></td></tr></table></body></html>"""
        assertEquals(MailLayout(designed = true, viewportWidth = null), layout(html))
    }

    @Test fun `a page background behind a padded box is a design`() {
        designed("""<body style="background:#1a73e8 url(https://x.example.com/bg.png)"><div style="padding:20px">Hi</div></body>""")
        designed("""<div style="background-color:#eef; padding: 24px"><p>Your code is 482913</p></div>""")
    }

    @Test fun `a picture-only mail fills the page, a tracking pixel does not make one`() {
        designed("""<a href="https://example.com"><img src="cid:hero" width="640"></a>""")
        designed("""<html><body><div><img src="cid:photo"></div>&nbsp;</body></html>""")
        text("""<img src="https://t.example.com/p.gif" width="1" height="1">""")
    }

    @Test fun `a narrow fixed card is laid out at its width so that it fills the screen`() {
        val html = """<table width="380" align="center" bgcolor="#fafafa"><tr><td style="padding:20px">482913</td></tr></table>"""
        assertEquals(MailLayout(designed = true, viewportWidth = 380, colored = true), layout(html))
    }

    // ---- written text ----

    @Test fun `mail written in Gmail keeps the margin`() {
        text("""<div dir="ltr">Hi Alice,<div><br></div><div>See you on Friday.</div></div>""")
    }

    @Test fun `a reply keeps the margin although it quotes a newsletter, and leaves room for both`() {
        val html =
            """<div dir="ltr">Have you seen this? It is worth reading.</div><br><div class="gmail_quote"><div dir="ltr">On Monday Newsroom
            wrote:<br></div><blockquote class="gmail_quote" style="margin:0 0 0 .8ex;border-left:1px #ccc solid;padding-left:1ex">
            $newsletter</blockquote></div>"""
        assertEquals(MailLayout(designed = false, viewportWidth = 632, colored = true), layout(html))
    }

    @Test fun `mail written in Outlook keeps the margin`() {
        text(
            """<html xmlns:o="urn:schemas-microsoft-com:office:office"><head><meta name="Generator" content="Microsoft Word 15">
            <!--[if !mso]><style>v\:* {behavior:url(#default#VML);}</style><![endif]--><style><!--
            @page WordSection1 {size:8.5in 11.0in; margin:1.0in 1.0in 1.0in 1.0in;} p.MsoNormal {margin:0in;font-size:11.0pt;} --></style>
            </head><body lang="EN-US" bgcolor="white" link="#0563C1"><div class="WordSection1"><p class="MsoNormal">Hi all,</p>
            <p class="MsoNormal">The minutes are attached.</p><table border="0" cellpadding="0" width="500"><tr><td>Pat, Sales</td></tr>
            </table></div></body></html>""",
        )
    }

    @Test fun `mail written in Apple Mail keeps the margin`() {
        text(
            """<html><head><meta http-equiv="content-type" content="text/html; charset=utf-8"></head><body style="overflow-wrap:
            break-word; -webkit-nbsp-mode: space; line-break: after-white-space;">Can’t wait to see everyone!<div><br></div><div>Thanks,<br>
            Ashley</div><div><img src="cid:photo" width="1200"></div></body></html>""",
        )
    }

    @Test fun `plain text turned into html, and nothing at all, keep the margin`() {
        text("""<pre style="font-family:monospace">Hello,\n\nYour parcel has shipped.\n</pre>""")
        text("Just words, no tags at all")
        text("")
        text("<html><body> &nbsp; </body></html>")
    }

    @Test fun `a data table is not a layout`() {
        text("""<p>Hello,</p><p>the amounts:</p><table width="640"><tr><td>Plan</td><td>24.00</td></tr></table>""")
        text("""<table border="1" width="500"><tr><th>Item</th><th>Price</th></tr><tr><td>Plan</td><td>24.00</td></tr></table>""")
        text("""<table><tr><td>Plan</td><td>24.00</td></tr></table>""")
    }

    @Test fun `a letter that opens with an external-sender banner keeps the margin`() {
        val html =
            """<table border="0" cellspacing="0" cellpadding="0" width="100%"><tr><td style="background:#ffb900;padding:5pt 2pt"></td>
            <td style="background:#fff8e5;padding:5pt 4pt 5pt 12pt">You don't often get email from this address.</td></tr></table>
            <div>Hello Alice, thank you for the call this morning. I have put the figures we talked about into the shared document, and Sam
            will add the open points tomorrow. Could you check the second page before Friday?</div>"""
        text(html)
    }

    @Test fun `a white background and a vertical padding are not a layout`() {
        text("""<div style="background-color: rgb(255, 255, 255); padding: 12px 0">Hello</div>""")
        text("""<body style="background:#fff none repeat scroll 0 0"><div style="padding:8px">Hello</div></body>""")
    }

    // ---- paper ----

    @Test fun `mail that only paints white lets the page show through, one color anywhere keeps the design`() {
        val white =
            listOf(
                """<body bgcolor="#FFFFFF" style="background: #fff none repeat scroll 0 0"><table bgcolor="white"><tr><td>Hi</td></tr></table>""",
                """<style>body{background-color:#ffffff;margin:0} .x{background:transparent}</style><p>Hi</p>""",
                """<p style="background-color: rgb(255, 255, 255)">Hi</p>""",
                "<p>Hi</p>",
            )
        for (html in white) {
            assertFalse(html, layout(html).colored)
            assertTrue(html, "background:transparent!important" in HtmlPreparer.prepare(html, 1, emptyList(), false).document)
        }
        val colored =
            listOf(
                """<p>Hi <span style="background:yellow">there</span></p>""",
                """<style>.btn{color:#fff;background:#c00}</style><a class="btn">Go</a>""",
                """<p>Hi</p><table><tr><td bgcolor="#eeeeee">Total</td></tr></table>""",
                """<style>td{background:var(--card)}</style><p>Hi</p>""",
            )
        for (html in colored) {
            assertTrue(html, layout(html).colored)
            assertFalse(html, "background:transparent!important" in HtmlPreparer.prepare(html, 1, emptyList(), false).document)
        }
    }

    // ---- the document it ends up in ----

    @Test fun `only written text gets the page margin, and the sender's viewport is dropped`() {
        val design = HtmlPreparer.prepare(newsletter, 1, emptyList(), false).document
        assertFalse("body{padding:" in design)
        assertTrue("""content="width=600"""" in design)

        val html = """<meta name="viewport" content="width=device-width, initial-scale=1"><p>Hello</p>"""
        val letter = HtmlPreparer.prepare(html, 1, emptyList(), false).document
        assertTrue("body{padding:8px 16px 16px}" in letter)
        assertEquals(1, Regex("viewport").findAll(letter).count())
        assertFalse("initial-scale" in letter)
    }

    @Test fun `hostile markup is scanned in one pass`() {
        val inputs =
            listOf(
                "<".repeat(900_000),
                "<div ".repeat(180_000),
                "<div style='".repeat(80_000),
                "<div style=\"" + "padding:".repeat(100_000),
                "<!--".repeat(220_000),
                "<style>".repeat(120_000),
                "<style>" + "@media ".repeat(120_000),
                "<style>" + "padding:0 ".repeat(90_000) + "</style>",
                "<div style='display:none'>".repeat(35_000),
                "<table width=".repeat(70_000),
                "<p>" + "&".repeat(900_000),
            )
        val seconds = cpuSeconds { inputs.forEach(::layout) }
        assertTrue("took ${seconds}s", seconds < 5)
    }
}
