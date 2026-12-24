package app.htmlcleaner

import app.htmlcleaner.export.Block
import app.htmlcleaner.export.DocumentModel
import app.htmlcleaner.export.TextExporter
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextExportTest {

    private val base = "https://www.example.com/artikel/"

    private fun txt(html: String, header: TextExporter.Header? = null): String {
        val model = DocumentModel.build(Jsoup.parse(html, base), base)
        return TextExporter().render(model, header, TextExporter.Options(includeHeader = header != null))
    }

    @Test fun keepsDomOrderAndStructure() {
        val out = txt("""
            <html><head><title>T</title><style>.x{color:red}</style><script>var geheim = 1;</script></head>
            <body><h1>Überschrift</h1><p>Erster Absatz mit <b>fett</b> und <a href="/x">Link</a>.</p>
            <ul><li>Eins</li><li>Zwei<ul><li>Unterpunkt</li></ul></li></ul>
            <ol><li>A</li><li>B</li></ol>
            <blockquote><p>Zitat</p></blockquote>
            <table><tr><th>Name</th><th>Wert</th></tr><tr><td>Alpha</td><td>1</td></tr></table>
            <figure><img src="a.jpg" alt="Bild"><figcaption>Bildunterschrift</figcaption></figure>
            <p>Letzter<br>Absatz</p>
            <script>document.write('nie')</script></body></html>""")
        val expected = """
Überschrift
===========

Erster Absatz mit fett und Link.

• Eins
• Zwei
  • Unterpunkt
1. A
2. B

> Zitat

Name | Wert
Alpha | 1

Bildunterschrift

Letzter
Absatz
""".trimStart('\n')
        assertEquals(expected, out)
        assertFalse(out.contains("geheim")); assertFalse(out.contains("color:red")); assertFalse(out.contains("nie"))
    }

    @Test fun hiddenTextIsNotDiscarded() {
        val out = txt("""<body><div style="display:none"><p>Versteckter Premium-Inhalt</p></div>
            <div class="PremiumContent" hidden><p>Noch mehr</p></div><noscript><p>Noscript-Text</p></noscript></body>""")
        assertTrue(out.contains("Versteckter Premium-Inhalt"))
        assertTrue(out.contains("Noch mehr"))
        assertTrue(out.contains("Noscript-Text"))
    }

    @Test fun entitiesAndTypography() {
        val out = txt("<p>&bdquo;Zitat&ldquo; &ndash; &auml;&ouml;&uuml;&szlig; &euro; &amp; &lt;tag&gt; A&nbsp;B &#x1F600;</p>")
        assertEquals("„Zitat“ – äöüß € & <tag> A B 😀\n", out)
    }

    @Test fun headerBlock() {
        val out = txt("<p>Text</p>", TextExporter.Header("Titel", "Autorin", "2026-09-30", "https://example.com/a"))
        assertTrue(out.startsWith("Titel: Titel\nAutor: Autorin\nDatum: 2026-09-30\nOriginal-URL: https://example.com/a\n===="))
        assertTrue(out.endsWith("Text\n"))
    }

    @Test fun preformattedKeepsWhitespace() {
        val out = txt("<pre>  a\n    b</pre>")
        assertEquals("  a\n    b\n", out)
    }

    @Test fun imagesAreCollectedInOrder() {
        val m = DocumentModel.build(Jsoup.parse("""<p>x</p><img src="/1.jpg"><p>y</p><picture><source srcset="/2.webp 800w"><img src="/2.jpg"></picture><img data-src="/3.jpg">""", base), base)
        assertEquals(listOf("https://www.example.com/1.jpg", "https://www.example.com/2.webp", "https://www.example.com/3.jpg"), m.imageBlocks.map { it.url })
        assertTrue(m.blocks[1] is Block.Image)
    }

    @Test fun layoutTablesKeepTextStructureAndImages() {
        val page = """<table><tr><td><h1>Titel</h1><p>Erster Absatz</p><ul><li>Punkt</li></ul>
            <table><tr><td>Innen</td><td>zwei</td></tr></table> danach</td><td><img src="b.png" alt="B"><p>Rand</p></td></tr></table>"""
        assertEquals("Titel\n=====\n\nErster Absatz\n\n• Punkt\n\nInnen | zwei\n\ndanach\n\nRand\n", txt(page))
        val m = DocumentModel.build(Jsoup.parse(page, base), base)
        assertEquals(listOf("https://www.example.com/artikel/b.png"), m.imageBlocks.map { it.url })
        assertEquals("eins\n\nzwei\n", txt("<table><tr><td><p>eins</p><p>zwei</p></td></tr></table>"))
    }

    @Test fun rowsOfDataStayRowsAndWordsStaySeparate() {
        val page = """<table><tr><th colspan="2">Garten</th></tr><tr><td>Beete</td><td><div>drei</div><div>große</div></td></tr>
            <tr><td>Pflanzen</td><td><ul><li>Tomaten</li><li>Bohnen</li></ul><img src="b.png" alt="B"></td></tr></table>"""
        assertEquals("Garten\nBeete | drei große\nPflanzen | • Tomaten • Bohnen\n", txt(page))
        assertTrue(DocumentModel.build(Jsoup.parse(page, base), base).blocks.last() is Block.Image)
    }

    @Test fun deeplyNestedDocumentDoesNotOverflowStack() {
        val deep = "<div>".repeat(5000) + "tief" + "</div>".repeat(5000)
        assertTrue(txt(deep).contains("tief"))
    }
}
