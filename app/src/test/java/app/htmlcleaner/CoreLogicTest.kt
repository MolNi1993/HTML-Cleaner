package app.htmlcleaner

import app.htmlcleaner.core.FileNames
import app.htmlcleaner.core.HtmlChunkTransfer
import app.htmlcleaner.core.HtmlNormalizer
import app.htmlcleaner.core.OutputDirectoryManager
import app.htmlcleaner.core.ResourceResolver
import app.htmlcleaner.core.UrlInputManager
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.Date

class UrlNormalizationTest {
    private fun ok(input: String) = (UrlInputManager.normalize(input) as UrlInputManager.Result.Valid).url

    @Test fun addsHttpsAndPath() {
        assertEquals("https://example.com/", ok("example.com"))
        assertEquals("https://www.example.com/a/b?c=1#x", ok("  https://www.example.com/a/b?c=1#x  "))
        assertEquals("http://example.com/", ok("http://EXAMPLE.com"))
    }

    @Test fun exampleUrlFromSpec() {
        val u = "https://news.example.org/region/new-playground-opens-in-city-park-w123456-7000000001/"
        assertEquals(u, ok(u))
    }

    @Test fun idnAndUmlautPath() {
        assertEquals("https://xn--mnchen-3ya.de/stra%C3%9Fe", ok("münchen.de/straße"))
    }

    @Test fun extractsUrlFromSharedText() {
        assertEquals("https://example.com/artikel", ok("Lies das: https://example.com/artikel (via App)"))
        assertEquals("https://example.com/x", UrlInputManager.extractFromSharedText("Titel – https://example.com/x."))
    }

    @Test fun rejectsInvalid() {
        assertTrue(UrlInputManager.normalize("") is UrlInputManager.Result.Invalid)
        assertTrue(UrlInputManager.normalize("ftp://example.com") is UrlInputManager.Result.Invalid)
        assertTrue(UrlInputManager.normalize("nohost") is UrlInputManager.Result.Invalid)
        assertTrue(UrlInputManager.normalize("javascript:alert(1)") is UrlInputManager.Result.Invalid)
    }
}

class ChunkTransferTest {
    private val tmp = File("build/test-chunks").apply { mkdirs() }

    private fun jsSha(s: String): String {
        // what TextEncoder + crypto.subtle produce: UTF-8 with U+FFFD for lone surrogates
        val enc = Charsets.UTF_8.newEncoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
            .replaceWith(byteArrayOf(0xEF.toByte(), 0xBF.toByte(), 0xBD.toByte()))
        val bb = enc.encode(java.nio.CharBuffer.wrap(s)); val arr = ByteArray(bb.remaining()); bb.get(arr)
        return HtmlChunkTransfer.sha256Hex(arr)
    }

    private fun roundTrip(s: String, chunk: Int): HtmlChunkTransfer.Result {
        val parts = HtmlChunkTransfer.splitLikeJs(s, chunk)
        val f = File(tmp, "t_${s.length}_$chunk.html")
        val t = HtmlChunkTransfer(f, s.length, parts.size)
        parts.forEachIndexed { i, p -> t.append(i, p) }
        return t.finish(jsSha(s))
    }

    @Test fun reassemblesExactlyWithUmlautsQuotesAndEmoji() {
        val s = buildString { repeat(20_000) { append("<p>Grüße „Zitat“ – äöüß 😀 € ${it}</p>\n") } }
        for (size in listOf(128 * 1024, 256 * 1024, 512 * 1024, 7, 1000)) {
            val r = roundTrip(s, size)
            assertTrue("size $size", r.verified)
            assertEquals(s, r.file.readText(Charsets.UTF_8))
        }
    }

    @Test fun surrogatePairSplitAcrossChunksIsPreserved() {
        val s = "a".repeat(9) + "😀" + "b".repeat(20)   // pair at index 9/10
        val parts = listOf(s.substring(0, 10), s.substring(10))   // forced split inside the pair
        val f = File(tmp, "split.html")
        val t = HtmlChunkTransfer(f, s.length, 2)
        parts.forEachIndexed { i, p -> t.append(i, p) }
        val r = t.finish(jsSha(s))
        assertTrue(r.verified)
        assertEquals(s, f.readText())
    }

    @Test fun largeDocuments() {
        for (mb in listOf(1, 5, 20)) {
            val unit = "<div class=\"x\">Größentest äöü – ${"x".repeat(60)}</div>\n"
            val s = buildString(mb * 1_048_576 + unit.length) { while (length < mb * 1_048_576) append(unit) }
            val r = roundTrip(s, 256 * 1024)
            assertTrue("$mb MB", r.verified)
            assertEquals(s.length.toLong(), r.charCount)
            assertEquals(s.toByteArray(Charsets.UTF_8).size.toLong(), r.byteCount)
        }
    }

    @Test fun detectsMissingOrWrongChunks() {
        val f = File(tmp, "bad.html")
        val t = HtmlChunkTransfer(f, 10, 2)
        t.append(0, "abcde")
        try { t.append(0, "abcde"); fail("duplicate chunk accepted") } catch (e: HtmlChunkTransfer.TransferException) { }
        try { t.finish(null); fail("incomplete transfer accepted") } catch (e: HtmlChunkTransfer.TransferException) { }
    }

    @Test fun detectsHashMismatchAndLengthMismatch() {
        val f = File(tmp, "hash.html")
        val t = HtmlChunkTransfer(f, 5, 1)
        t.append(0, "abcde")
        val r = t.finish("00".repeat(32))
        assertFalse(r.hashOk!!)
        assertFalse(r.verified)
        val t2 = HtmlChunkTransfer(File(tmp, "len.html"), 6, 1)
        t2.append(0, "abcde")
        assertFalse(t2.finish(null).verified)
    }

    @Test fun sha256MatchesReference() {
        // SHA-256("abc")
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", HtmlChunkTransfer.sha256Hex("abc".toByteArray()))
        val f = File(tmp, "abc.txt").apply { writeText("abc") }
        assertEquals(HtmlChunkTransfer.sha256Hex("abc".toByteArray()), HtmlChunkTransfer.sha256Hex(f))
        assertEquals(MessageDigest.getInstance("SHA-256").digest("äöü".toByteArray()).joinToString("") { "%02x".format(it) }, HtmlChunkTransfer.sha256Hex("äöü".toByteArray()))
    }
}

class EncodingTest {
    @Test fun utf8WithAndWithoutBom() {
        val text = "<html><body>Grüße aus Düsseldorf – „ok“</body></html>"
        assertEquals(text, HtmlNormalizer.decodeBytes(text.toByteArray(Charsets.UTF_8)).first)
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(Charsets.UTF_8)
        val (t, enc) = HtmlNormalizer.decodeBytes(bom)
        assertEquals(text, t); assertTrue(enc.contains("BOM"))
    }

    @Test fun latin1DeclaredCharset() {
        val text = "<html><head><meta charset=\"iso-8859-1\"></head><body>Käse</body></html>"
        val (t, enc) = HtmlNormalizer.decodeBytes(text.toByteArray(Charsets.ISO_8859_1))
        assertEquals(text, t)
        assertTrue(enc.uppercase().contains("8859"))
    }

    @Test fun repairsMojibake() {
        val good = "Grüße aus Düsseldorf: schön, größer, Straße, „Zitat“ – äöü ÄÖÜ ß"
        val broken = String(good.toByteArray(Charsets.UTF_8), charset("windows-1252"))
        assertEquals(good, HtmlNormalizer.repairMojibake(broken))
        assertNull(HtmlNormalizer.repairMojibake(good))
    }
}

class NormalizerTest {
    private val tmp = File("build/test-norm").apply { mkdirs() }

    @Test fun addsMissingStructureAndKeepsAllContent() {
        val raw = "\uFEFF<p>Teaser</p><div class=\"PremiumContent\" style=\"display:none\">Geheimer Absatz</div><article><p>Artikel</p></article>"
        val out = File(tmp, "n1.html")
        val r = HtmlNormalizer().normalizeString(raw, "UTF-8", out, "https://www.example.com/artikel/test/")
        val html = out.readText()
        assertTrue(html.contains("<html")); assertTrue(html.contains("<head")); assertTrue(html.contains("<body"))
        assertTrue(html.contains("Geheimer Absatz")); assertTrue(html.contains("PremiumContent")); assertTrue(html.contains("Teaser"))
        assertFalse(html.startsWith("\uFEFF"))
        assertTrue(r.changes.any { it.contains("BOM") })
    }

    @Test fun resolvesRelativeUrlsAndLazyImages() {
        val raw = """<html><head></head><body>
            <img src="/bilder/test.jpg"><img src="data:image/gif;base64,R0lGODlhAQABAAAAACw=" data-src="lazy/a.jpg" loading="lazy">
            <img srcset="s.jpg 480w, /l.jpg 1080w"><a href="../x.html">x</a></body></html>"""
        val out = File(tmp, "n2.html")
        HtmlNormalizer().normalizeString(raw, "UTF-8", out, "https://www.example.com/artikel/test/")
        val doc = Jsoup.parse(out, "UTF-8")
        val imgs = doc.select("img")
        assertEquals("https://www.example.com/bilder/test.jpg", imgs[0].attr("src"))
        assertEquals("https://www.example.com/artikel/test/lazy/a.jpg", imgs[1].attr("src"))
        assertEquals("eager", imgs[1].attr("loading"))
        assertTrue(imgs[1].attr("data-hx-orig-src").startsWith("data:image/gif"))
        assertEquals("https://www.example.com/artikel/test/s.jpg 480w, https://www.example.com/l.jpg 1080w", imgs[2].attr("srcset"))
        assertEquals("https://www.example.com/artikel/x.html", doc.selectFirst("a")!!.attr("href"))
    }

    @Test fun respectsBaseElement() {
        val raw = """<html><head><base href="https://cdn.example.org/static/"></head><body><img src="pic.png"></body></html>"""
        val out = File(tmp, "n3.html")
        val r = HtmlNormalizer().normalizeString(raw, "UTF-8", out, "https://www.example.com/a/")
        assertEquals("https://cdn.example.org/static/", r.meta.baseUrl)
        assertTrue(r.meta.hadBaseElement)
        assertEquals("https://cdn.example.org/static/pic.png", Jsoup.parse(out, "UTF-8").selectFirst("img")!!.attr("src"))
    }

    @Test fun extractsMetadata() {
        val raw = """<html lang="de"><head><title>Größere Bühne für das Straßenfest im Juni</title>
            <meta property="og:title" content="OG Titel"><meta name="author" content="Max Muster">
            <meta property="article:published_time" content="2026-09-30T10:00:00+02:00"></head><body></body></html>"""
        val r = HtmlNormalizer().normalizeString(raw, "UTF-8", File(tmp, "n4.html"), "https://news.example.org/x/")
        assertEquals("Größere Bühne für das Straßenfest im Juni", r.meta.title)
        assertEquals("OG Titel", r.meta.ogTitle)
        assertEquals("Max Muster", r.meta.author)
        assertEquals("2026-09-30T10:00:00+02:00", r.meta.published)
        assertEquals("de", r.meta.lang)
    }

    @Test fun malformedHtmlIsParsedLikeABrowser() {
        val raw = "<div><p>eins<p>zwei<b>fett<i>kursiv</b> weiter</div><table><tr><td>zelle"
        val out = File(tmp, "n5.html")
        HtmlNormalizer().normalizeString(raw, "UTF-8", out, "https://example.com/")
        val t = Jsoup.parse(out, "UTF-8").text()
        listOf("eins", "zwei", "fett", "kursiv", "weiter", "zelle").forEach { assertTrue(it, t.contains(it)) }
    }

    @Test fun detectsCanonicalUrlOfSavedPages() {
        assertEquals("https://example.com/a", HtmlNormalizer.detectOriginalUrl("""<head><link rel="canonical" href="https://example.com/a"></head>"""))
        assertEquals("https://example.com/b?x=1&y=2", HtmlNormalizer.detectOriginalUrl("""<meta property="og:url" content="https://example.com/b?x=1&amp;y=2">"""))
        assertNull(HtmlNormalizer.detectOriginalUrl("<p>nichts</p>"))
    }
}

class ResourceResolverTest {
    private val base = "https://www.example.com/artikel/test/"

    @Test fun baseUrlResolution() {
        assertEquals("https://www.example.com/bilder/test.jpg", ResourceResolver.resolve(base, "/bilder/test.jpg"))
        assertEquals("https://www.example.com/artikel/test/a.jpg", ResourceResolver.resolve(base, "a.jpg"))
        assertEquals("https://www.example.com/artikel/b.jpg", ResourceResolver.resolve(base, "../b.jpg"))
        assertEquals("https://www.example.com/c.jpg", ResourceResolver.resolve(base, "../../../../c.jpg"))
        assertEquals("https://cdn.example.org/x.png", ResourceResolver.resolve(base, "//cdn.example.org/x.png"))
        assertEquals("https://other.org/y", ResourceResolver.resolve(base, "https://other.org/y"))
        assertEquals("https://www.example.com/artikel/test/?q=1", ResourceResolver.resolve(base, "?q=1"))
        assertEquals("https://www.example.com/bilder/%C3%A4.jpg", ResourceResolver.resolve(base, "/bilder/ä.jpg"))
        assertNull(ResourceResolver.resolve(base, "#top"))
        assertNull(ResourceResolver.resolve(base, "javascript:void(0)"))
    }

    @Test fun effectiveBaseWithBaseElement() {
        assertEquals("https://www.example.com/static/", ResourceResolver.effectiveBaseUrl(base, "/static/"))
        assertEquals(base, ResourceResolver.effectiveBaseUrl(base, null))
    }

    @Test fun srcsetParsingAndBestCandidate() {
        val c = ResourceResolver.parseSrcset("a.jpg 480w, b.jpg 1080w, c.jpg 3000w")
        assertEquals(3, c.size); assertEquals(1080, c[1].width)
        assertEquals("b.jpg", ResourceResolver.bestFromSrcset("a.jpg 480w, b.jpg 1080w, c.jpg 3000w")!!.url)
        assertEquals("c.jpg", ResourceResolver.bestFromSrcset("a.jpg 3000w, c.jpg 2600w")!!.url)
        assertEquals("hi.jpg", ResourceResolver.bestFromSrcset("lo.jpg 1x, hi.jpg 2x")!!.url)
        // CDN URLs containing commas
        val cdn = ResourceResolver.parseSrcset("https://img.x.de/w_480,h_320/pic.jpg 480w, https://img.x.de/w_1200,h_800/pic.jpg 1200w")
        assertEquals(2, cdn.size); assertEquals("https://img.x.de/w_1200,h_800/pic.jpg", cdn[1].url)
    }

    @Test fun collectsAllImageKinds() {
        val html = """<body>
          <img src="/a.jpg" alt="A">
          <picture><source type="image/webp" srcset="/b-800.webp 800w, /b-1600.webp 1600w"><img src="/b-small.jpg"></picture>
          <img data-src="/c.jpg" src="data:image/gif;base64,R0lGOD">
          <img data-lazy-src="/d.jpg"><img data-original="/e.jpg">
          <div style="background-image:url('/f.jpg')"></div>
          <div style="background: #fff url(g.png) no-repeat"></div>
        </body>"""
        val urls = ResourceResolver.collectImages(Jsoup.parse(html, base), base).map { it.url }
        assertEquals(listOf(
            "https://www.example.com/a.jpg", "https://www.example.com/b-1600.webp", "https://www.example.com/c.jpg",
            "https://www.example.com/d.jpg", "https://www.example.com/e.jpg", "https://www.example.com/f.jpg",
            "https://www.example.com/artikel/test/g.png",
        ), urls)
    }
}

class FileNameTest {
    @Test fun priorityAndSanitizing() {
        assertEquals("Größere Bühne für das Straßenfest im Juni",
            FileNames.baseName("Größere Bühne für das Straßenfest im Juni", "x", "y", "https://a.de"))
        assertEquals("Titel aus title", FileNames.baseName(null, "Titel aus title", "og", "https://a.de"))
        assertEquals("OG", FileNames.baseName("  ", null, "OG", "https://a.de"))
        assertEquals("a b c d e f g h i", FileNames.sanitize("a/b\\c:d*e?f\"g<h>i"))
        assertEquals("Frage „Warum“ – Antwort", FileNames.sanitize("Frage „Warum“ – Antwort"))
        assertEquals("zeile eins zwei", FileNames.sanitize("zeile\neins\tzwei"))
        assertTrue(FileNames.sanitize("x".repeat(400)).length <= 150)
        assertEquals("_CON", FileNames.sanitize("CON"))
    }

    @Test fun domainAndTimestampFallback() {
        val n = FileNames.baseName(null, null, null, "https://news.example.org/x", Date(0))
        assertTrue(n, n.startsWith("news.example.org_19"))
        assertFalse(n.contains(':'))
    }

    @Test fun counterSuffix() {
        assertEquals("Name.pdf", FileNames.withCounter("Name", "pdf", 1))
        assertEquals("Name (2).pdf", FileNames.withCounter("Name", "pdf", 2))
    }
}

class OutputFolderLogicTest {
    private val r = OutputDirectoryManager.Resolver

    @Test fun configuredOutputAlwaysWins() {
        assertEquals(OutputDirectoryManager.Reason.CONFIGURED_OUTPUT to "out", r.resolve("out", "in", "last"))
    }

    @Test fun inputFolderIsDefaultForLocalFiles() {
        assertEquals(OutputDirectoryManager.Reason.INPUT_FOLDER to "in", r.resolve(null, "in", "last"))
    }

    @Test fun urlWorkflowFallbackOrder() {
        assertEquals(OutputDirectoryManager.Reason.LAST_EXPLICIT_OUTPUT to "last", r.resolve(null, null, "last"))
        assertEquals(OutputDirectoryManager.Reason.DOWNLOADS_FALLBACK to null, r.resolve(null, null, null))
    }

    // ---- corrections of version 3.1 ------------------------------------------------------
    private fun metaOf(html: String) = org.jsoup.Jsoup.parse(html, "https://example.com/").let { HtmlNormalizer.extractMeta(it, "https://example.com/", false) }

    @Test fun titleOutsideHeadIsFound() {
        assertEquals("Der Titel", metaOf("<html><head></head><body><svg><title>Symbol</title></svg><div><title> Der\n Titel </title></div><p>x</p></body></html>").title)
        assertEquals("Vorn", metaOf("<title>Vorn</title><body><title>Hinten</title></body>").title)
        assertEquals(null, metaOf("<body><svg><title>Symbol</title></svg></body>").title)
    }

    @Test fun jsonLdNamesAreDecoded() {
        fun author(name: String) = metaOf("""<script type="application/ld+json">{"author":[{"@type":"Person","name":"$name"}],"datePublished":"2026-09-30"}</script>""")
        assertEquals("Zoë Brontë", author("Zo\\u00eb Bront\\u00EB").author)
        assertEquals("Ann \"AJ\" Lee / Bo", author("Ann \\\"AJ\\\" Lee \\/ Bo").author)
        assertEquals("2026-09-30", author("A").published)
    }

    @Test fun jsonInLazyAttributesIsNotAnAddress() {
        val img = org.jsoup.Jsoup.parse("""<img src="/klein.jpg" data-src='{"default":"//cdn.example.com/a.jpg"}'>""", "https://example.com/").selectFirst("img")!!
        assertEquals("/klein.jpg", ResourceResolver.bestImgSource(img))
        assertTrue(ResourceResolver.isLazySource("/gross.jpg"))
        assertFalse(ResourceResolver.isLazySource(" [\"a.jpg\"]")); assertFalse(ResourceResolver.isLazySource("")); assertFalse(ResourceResolver.isLazySource(null))
    }

    @Test fun addressesAreResolvedLikeInBrowsers() {
        val base = "https://example.com/a/b/page.html?q=1"
        for ((ref, expected) in listOf(
            "/img/fetch/https://cdn.example.org/ä b.jpg" to "https://example.com/img/fetch/https://cdn.example.org/%C3%A4%20b.jpg",
            "fetch//https://cdn.example.org/x.jpg" to "https://example.com/a/b/fetch//https://cdn.example.org/x.jpg",
            "../c/./d.jpg" to "https://example.com/a/c/d.jpg", "../../../e.jpg" to "https://example.com/e.jpg", ".." to "https://example.com/a/",
            "mein foto.jpg" to "https://example.com/a/b/mein%20foto.jpg", "x[1].jpg?y[]=1" to "https://example.com/a/b/x%5B1%5D.jpg?y[]=1",
            "100%.jpg" to "https://example.com/a/b/100%25.jpg", "/a%20b/😀.png" to "https://example.com/a%20b/%F0%9F%98%80.png",
            "//cdn.example.org/f.jpg" to "https://cdn.example.org/f.jpg", "?p=2" to "https://example.com/a/b/page.html?p=2",
            "g.jpg?u=../h#i" to "https://example.com/a/b/g.jpg?u=../h#i", "http://other.example/x/../y.jpg" to "http://other.example/y.jpg",
        )) assertEquals(expected, ResourceResolver.resolve(base, ref))
        assertEquals("https://example.com/k.jpg", ResourceResolver.resolve("https://example.com", "k.jpg"))
    }
}
