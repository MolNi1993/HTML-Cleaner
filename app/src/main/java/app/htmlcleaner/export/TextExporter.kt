package app.htmlcleaner.export

import java.io.File
import java.io.Writer

/**
 * Plain-text export of the complete rendered document in DOM order.
 * Headings, paragraphs, lists, blockquotes, tables and captions are kept,
 * separated by sensible blank lines. No tags, no CSS, no JavaScript.
 */
class TextExporter {

    data class Header(
        val title: String?,
        val author: String?,
        val date: String?,
        val url: String?,
    )

    data class Options(
        val includeHeader: Boolean = true,
        val includeImageAlt: Boolean = false,
        val lineSeparator: String = "\n",
        val labels: Labels = Labels(),
    )

    /** Field names in the file header (defaults: German, as used by the unit tests). */
    data class Labels(
        val title: String = "Titel",
        val author: String = "Autor",
        val date: String = "Datum",
        val url: String = "Original-URL",
        val image: String = "Bild",
    ) {
        companion object {
            fun localized() = Labels(
                app.htmlcleaner.core.Str.s(app.htmlcleaner.R.string.txt_title),
                app.htmlcleaner.core.Str.s(app.htmlcleaner.R.string.txt_author),
                app.htmlcleaner.core.Str.s(app.htmlcleaner.R.string.txt_date),
                app.htmlcleaner.core.Str.s(app.htmlcleaner.R.string.txt_url),
                app.htmlcleaner.core.Str.s(app.htmlcleaner.R.string.txt_image),
            )
        }
    }

    fun render(model: DocumentModel, header: Header?, options: Options = Options()): String {
        val sb = StringBuilder()
        write(model, header, options, sb)
        return sb.toString()
    }

    fun writeTo(file: File, model: DocumentModel, header: Header?, options: Options = Options()): Long {
        file.bufferedWriter(Charsets.UTF_8).use { w -> write(model, header, options, w) }
        return file.length()
    }

    private fun write(model: DocumentModel, header: Header?, options: Options, w: Appendable) {
        val nl = options.lineSeparator
        var first = true
        var prevKind: String? = null

        fun gap(kind: String) {
            if (first) { first = false; prevKind = kind; return }
            val tight = (kind == prevKind && (kind == "li" || kind == "tr"))
            w.append(nl)
            if (!tight) w.append(nl)
            prevKind = kind
        }

        if (options.includeHeader && header != null) {
            val lines = buildList {
                header.title?.takeIf { it.isNotBlank() }?.let { add("${options.labels.title}: $it") }
                header.author?.takeIf { it.isNotBlank() }?.let { add("${options.labels.author}: $it") }
                header.date?.takeIf { it.isNotBlank() }?.let { add("${options.labels.date}: $it") }
                header.url?.takeIf { it.isNotBlank() }?.let { add("${options.labels.url}: $it") }
            }
            if (lines.isNotEmpty()) {
                w.append(lines.joinToString(nl)).append(nl).append("=".repeat(60))
                first = false; prevKind = "header"
            }
        }

        for (b in model.blocks) {
            when (b) {
                is Block.Heading -> {
                    gap("h")
                    w.append(b.text)
                    if (b.level <= 2) w.append(nl).append((if (b.level == 1) "=" else "-").repeat(b.text.length.coerceIn(3, 80)))
                }
                is Block.Paragraph -> { gap("p"); w.append(quote(b.text, b.quoteDepth, nl)) }
                is Block.ListItem -> {
                    gap("li")
                    val indent = "  ".repeat(b.depth)
                    val body = b.text.replace("\n", nl + indent + " ".repeat(b.marker.length + 1))
                    w.append(quote("$indent${b.marker} $body", b.quoteDepth, nl))
                }
                is Block.TableRow -> { gap("tr"); w.append(b.cells.joinToString(" | ")) }
                is Block.Caption -> { gap("cap"); w.append(b.text) }
                is Block.Preformatted -> { gap("pre"); w.append(b.text.replace("\n", nl)) }
                is Block.Image -> if (options.includeImageAlt && b.alt.isNotBlank()) { gap("img"); w.append("[${options.labels.image}: ").append(b.alt).append("]") }
                Block.Separator -> { gap("hr"); w.append("-".repeat(40)) }
            }
        }
        if (!first) w.append(nl)
    }

    private fun quote(text: String, depth: Int, nl: String): String {
        if (depth <= 0) return text.replace("\n", nl)
        val p = "> ".repeat(depth)
        return text.split('\n').joinToString(nl) { p + it }
    }

}
