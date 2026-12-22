package app.damail.android.feature.reader.html

import app.damail.android.core.model.AttachmentMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlPreparerTest {
    private fun att(index: Int, cid: String?, type: String = "image/png") = AttachmentMeta(
        index = index,
        filename = "f$index",
        contentType = type,
        cid = cid,
        inline =
        cid != null,
    )

    @Test
    fun `csp meta is the first thing in the document and blocks remote images by default`() {
        val doc = HtmlPreparer.prepare("<p>hi</p>", 7, emptyList(), allowRemoteImages = false).document
        val csp = doc.indexOf("Content-Security-Policy")
        assertTrue(csp in 0 until doc.indexOf("<p>hi</p>"))
        assertTrue(doc.startsWith("<!doctype html>"))
        assertTrue("default-src 'none'" in doc)
        assertTrue("img-src data: cid: https://damail.invalid;" in doc)
        assertFalse(" https:;" in doc)
        assertTrue("form-action 'none'" in doc)
        assertTrue("base-uri https://damail.invalid\"" in doc)
    }

    @Test
    fun `the viewport does not pin the zoom, so wide mail is fitted to the screen`() {
        val letter = HtmlPreparer.prepare("<p>Hello</p>", 7, emptyList(), allowRemoteImages = false).document
        assertTrue("""<meta name="viewport" content="width=device-width">""" in letter)
        val doc = HtmlPreparer.prepare(
            "<table width=720><tr><td>wide</td></tr></table>",
            7,
            emptyList(),
            allowRemoteImages = false,
        ).document
        // A fixed design is laid out at its own width and scaled as a whole, so its 100 % is the screen (LayoutScannerTest).
        assertTrue("""<meta name="viewport" content="width=720">""" in doc)
        // initial-scale=1 made Chromium report document heights that kept growing for mail with a wide table (ADR XXXX).
        assertFalse("initial-scale" in doc)
    }

    @Test
    fun `allowing remote images only widens img-src`() {
        val csp = HtmlPreparer.contentSecurityPolicy(allowRemoteImages = true)
        assertTrue("img-src data: cid: https://damail.invalid https:;" in csp)
        assertTrue("style-src 'unsafe-inline'" in csp)
        assertTrue("font-src data:" in csp)
        assertTrue("default-src 'none'" in csp)
        assertFalse("script" in csp)
    }

    @Test
    fun `relative addresses lead to the placeholder host, whatever base the mail wants`() {
        val mail = """<base href="https://example.com/"><p>hi</p><img src="//cdn.example.com/a.png">"""
        val doc = HtmlPreparer.prepare(mail, 7, emptyList(), allowRemoteImages = true).document
        assertEquals(1, Regex("<base").findAll(doc).count())
        // Behind the policy, before anything it applies to.
        val base = doc.indexOf("""<base href="https://damail.invalid/">""")
        assertTrue(base > doc.indexOf("Content-Security-Policy"))
        assertTrue(base < doc.indexOf("<img"))
    }

    @Test
    fun `cid references become absolute urls on the placeholder host`() {
        val html = """<img src="cid:Logo@Example.com"><img src='cid:two'>"""
        val prepared = HtmlPreparer.prepare(html, 31, listOf(att(0, "logo@example.com"), att(1, "<two>", "image/jpeg")), false)
        assertTrue("""src="https://damail.invalid/api/v1/messages/31/attachments/0?inline=1"""" in prepared.document)
        assertTrue("""src='https://damail.invalid/api/v1/messages/31/attachments/1?inline=1'""" in prepared.document)
        assertEquals(mapOf(0 to "image/png", 1 to "image/jpeg"), prepared.inlineImages)
        assertFalse("cid:Logo" in prepared.document)
    }

    @Test
    fun `unknown cids stay as they are and percent-encoded ones match`() {
        val out = HtmlPreparer.rewriteCids("""<img src="cid:nope"><img src="cid:a%40b.com">""", listOf(att(3, "a@b.com"))) {
            "X${it.index}"
        }
        assertEquals("""<img src="cid:nope"><img src="X3">""", out)
    }

    @Test
    fun `srcset candidates are rewritten individually`() {
        val out = HtmlPreparer.rewriteCids("""<img srcset="cid:a 1x,cid:b 2x">""", listOf(att(0, "a"), att(1, "b"))) { "U${it.index}" }
        assertEquals("""<img srcset="U0 1x,U1 2x">""", out)
    }

    @Test
    fun `html without cid is returned untouched by the rewrite`() {
        val html = "<p>cid is not a url</p>"
        assertEquals(html, HtmlPreparer.rewriteCids(html, listOf(att(0, "x"))) { "never" })
    }

    @Test
    fun `remote content is detected in src background srcset and css urls`() {
        assertTrue(HtmlPreparer.hasRemoteContent("""<img src="https://t.example.com/p.gif">"""))
        assertTrue(HtmlPreparer.hasRemoteContent("""<img src=//t.example.com/p.gif>"""))
        assertTrue(HtmlPreparer.hasRemoteContent("""<td background="http://x.example.com/bg.png">"""))
        assertTrue(HtmlPreparer.hasRemoteContent("""<div style="background:url('https://x.example.com/a.png')">"""))
        assertTrue(HtmlPreparer.hasRemoteContent("""<img srcset="https://x.example.com/a.png 2x">"""))
        assertFalse(HtmlPreparer.hasRemoteContent("""<a href="https://example.com">link</a>"""))
        assertFalse(HtmlPreparer.hasRemoteContent("""<img src="cid:logo">"""))
        assertFalse(HtmlPreparer.hasRemoteContent("""<img src="data:image/png;base64,AAAA">"""))
    }

    @Test
    fun `inline images do not count as remote content`() {
        val prepared = HtmlPreparer.prepare("""<img src="cid:logo">""", 1, listOf(att(0, "logo")), false)
        assertFalse(prepared.hasRemoteContent)
    }

    @Test
    fun `meta refresh, base and the senders doctype are removed`() {
        val html =
            """<!DOCTYPE html PUBLIC "-//W3C//DTD XHTML 1.0 Transitional//EN"><html><head>""" +
                """<META HTTP-EQUIV="Refresh" content="0;url=https://evil.example.com"><base href="https://evil.example.com/">""" +
                """</head><body>text</body></html>"""
        val doc = HtmlPreparer.prepare(html, 1, emptyList(), false).document
        assertFalse("evil.example.com" in doc)
        assertFalse("XHTML" in doc)
        assertTrue("text" in doc)
        // exactly one doctype: ours
        assertEquals(1, Regex("<!doctype", RegexOption.IGNORE_CASE).findAll(doc).count())
    }

    @Test
    fun `link tags that could phone home are removed`() {
        val html =
            """<link rel="preconnect" href="https://t.example.com">""" +
                """<link rel=stylesheet href="https://x.example.com/a.css"><p>x</p>"""
        val doc = HtmlPreparer.prepare(html, 1, emptyList(), false).document
        assertFalse("t.example.com" in doc)
        assertFalse("x.example.com" in doc)
        assertTrue("<p>x</p>" in doc)
    }

    @Test
    fun `the senders own markup comes after the reading defaults so it wins`() {
        val doc = HtmlPreparer.prepare("<style>body{padding:0}</style><p>x</p>", 1, emptyList(), false).document
        assertTrue(doc.indexOf("-webkit-text-size-adjust") < doc.indexOf("body{padding:0}"))
    }

    @Test
    fun `pathological input does not make preparation quadratic`() {
        val inputs =
            listOf(
                "<meta ".repeat(150_000),
                "<link ".repeat(150_000),
                "src=" + " ".repeat(300_000) + "x",
                "url(" + " ".repeat(300_000) + "x",
                "<!doctype ".repeat(100_000),
                "cid:".repeat(150_000),
            )
        val seconds = cpuSeconds { inputs.forEach { HtmlPreparer.prepare(it, 1, listOf(att(0, "x")), false) } }
        assertTrue("took ${seconds}s", seconds < 10)
    }
}
