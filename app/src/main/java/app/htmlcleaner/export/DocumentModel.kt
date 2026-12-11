package app.htmlcleaner.export

import app.htmlcleaner.core.ResourceResolver
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeFilter
import org.jsoup.select.NodeTraversor

/**
 * Linear, DOM-ordered block model of the complete rendered document.
 * Built from the full DOM (no article extraction). Only non-textual nodes
 * (script, style, template, svg graphics …) are skipped. Elements hidden by CSS
 * are intentionally kept – their text belongs to the document.
 */
sealed class Block {
    data class Heading(val level: Int, val text: String) : Block()
    data class Paragraph(val text: String, val quoteDepth: Int = 0) : Block()
    data class ListItem(val text: String, val marker: String, val depth: Int, val quoteDepth: Int = 0) : Block()
    data class TableRow(val cells: List<String>, val header: Boolean) : Block()
    data class Caption(val text: String) : Block()
    data class Preformatted(val text: String) : Block()
    data class Image(val url: String, val alt: String) : Block()
    data object Separator : Block()
}

class DocumentModel(val blocks: List<Block>) {

    val imageBlocks: List<Block.Image> get() = blocks.filterIsInstance<Block.Image>()

    companion object {
        private val SKIP = setOf(
            "script", "style", "template", "head", "svg", "math", "canvas", "object", "embed",
            "iframe", "frame", "frameset", "select", "option", "datalist", "input", "textarea",
            "audio", "video", "source", "track", "map", "param", "link", "meta", "base", "title",
        )
        private val BLOCK = setOf(
            "address", "article", "aside", "blockquote", "details", "dialog", "dd", "div", "dl", "dt",
            "fieldset", "figcaption", "figure", "footer", "form", "h1", "h2", "h3", "h4", "h5", "h6",
            "header", "hgroup", "hr", "li", "main", "nav", "ol", "p", "pre", "section", "table", "ul",
            "tr", "summary", "caption", "center", "body", "html", "noscript", "menu", "legend", "thead",
            "tbody", "tfoot", "picture", "label",
        )
        private val WS = Regex("[\\s\\u00A0\\u2007\\u202F\\u200B\\uFEFF]+")

        fun build(doc: Document, baseUrl: String): DocumentModel {
            val b = Builder(baseUrl)
            NodeTraversor.filter(b, doc.body() ?: doc)
            b.flush()
            return DocumentModel(b.out)
        }

        fun collapse(s: String): String = WS.replace(s, " ").trim()
    }

    private class Builder(val baseUrl: String) : NodeFilter {
        val out = ArrayList<Block>()
        private val buf = StringBuilder()
        private var quoteDepth = 0
        private val lists = ArrayList<IntArray>() // [ordered(1/0), counter]
        private var pendingLi: String? = null     // marker of the current <li>, emitted with first text
        private var inPre = 0
        private var headingLevel = 0
        private var inCaption = 0
        private var tableRow: ArrayList<String>? = null
        private var rowHeader = false
        private var cellBuf: StringBuilder? = null

        override fun head(node: Node, depth: Int): NodeFilter.FilterResult {
            when (node) {
                is TextNode -> {
                    val target = cellBuf ?: buf
                    target.append(if (inPre > 0) node.wholeText else node.text())
                    return NodeFilter.FilterResult.CONTINUE
                }
                is Element -> {
                    val n = node.normalName()
                    if (n in SKIP) return NodeFilter.FilterResult.SKIP_ENTIRELY
                    when (n) {
                        "br" -> { (cellBuf ?: buf).append('\n'); return NodeFilter.FilterResult.CONTINUE }
                        "img" -> {
                            val src = ResourceResolver.bestImgSource(node)
                            val abs = ResourceResolver.resolve(baseUrl, src)
                            if (abs != null && !(abs.startsWith("data:") && abs.length < 200)) {
                                if (cellBuf == null) { flush(); out.add(Block.Image(abs, collapse(node.attr("alt")))) }
                            }
                            return NodeFilter.FilterResult.CONTINUE
                        }
                        "tr" -> { flush(); tableRow = ArrayList(); rowHeader = true }
                        "td", "th" -> {
                            if (tableRow != null) { cellBuf = StringBuilder(); if (n == "td") rowHeader = false }
                        }
                        "pre" -> { flush(); inPre++ }
                        "blockquote" -> { flush(); quoteDepth++ }
                        "ul", "ol", "menu" -> { flush(); lists.add(intArrayOf(if (n == "ol") 1 else 0, node.attr("start").toIntOrNull()?.minus(1) ?: 0)) }
                        "li" -> {
                            flush()
                            val l = lists.lastOrNull()
                            pendingLi = if (l != null && l[0] == 1) { l[1]++; "${l[1]}." } else "•"
                        }
                        "h1", "h2", "h3", "h4", "h5", "h6" -> { flush(); headingLevel = n[1] - '0' }
                        "figcaption", "caption" -> { flush(); inCaption++ }
                        "hr" -> { flush(); out.add(Block.Separator) }
                        else -> if (n in BLOCK) flush()
                    }
                }
            }
            return NodeFilter.FilterResult.CONTINUE
        }

        override fun tail(node: Node, depth: Int): NodeFilter.FilterResult {
            if (node !is Element) return NodeFilter.FilterResult.CONTINUE
            when (val n = node.normalName()) {
                "td", "th" -> {
                    val cb = cellBuf
                    if (cb != null) { tableRow?.add(collapse(cb.toString())); cellBuf = null }
                }
                "tr" -> {
                    val row = tableRow
                    if (row != null && row.any { it.isNotEmpty() }) out.add(Block.TableRow(row, rowHeader))
                    tableRow = null
                }
                "pre" -> {
                    val t = buf.toString().trimEnd().trimStart('\n')
                    buf.setLength(0)
                    if (t.isNotBlank()) out.add(Block.Preformatted(t))
                    inPre = (inPre - 1).coerceAtLeast(0)
                }
                "blockquote" -> { flush(); quoteDepth = (quoteDepth - 1).coerceAtLeast(0) }
                "ul", "ol", "menu" -> { flush(); if (lists.isNotEmpty()) lists.removeAt(lists.size - 1) }
                "li" -> { flush(); pendingLi = null }
                "h1", "h2", "h3", "h4", "h5", "h6" -> { flush(); headingLevel = 0 }
                "figcaption", "caption" -> { flush(); inCaption = (inCaption - 1).coerceAtLeast(0) }
                else -> if (n in BLOCK) flush()
            }
            return NodeFilter.FilterResult.CONTINUE
        }

        fun flush() {
            if (inPre > 0) return
            if (buf.isEmpty()) return
            val raw = buf.toString()
            buf.setLength(0)
            // keep explicit <br> line breaks, collapse everything else
            val lines = raw.split('\n').map { collapse(it) }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) return
            val text = lines.joinToString("\n")
            val marker = pendingLi
            when {
                headingLevel > 0 -> out.add(Block.Heading(headingLevel, text.replace('\n', ' ')))
                inCaption > 0 -> out.add(Block.Caption(text))
                marker != null -> { out.add(Block.ListItem(text, marker, (lists.size - 1).coerceAtLeast(0), quoteDepth)); pendingLi = null }
                else -> out.add(Block.Paragraph(text, quoteDepth))
            }
        }
    }
}
