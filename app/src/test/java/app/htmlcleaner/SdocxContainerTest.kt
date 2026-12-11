package app.htmlcleaner

import app.htmlcleaner.sdocx.SdocxBuilder
import app.htmlcleaner.sdocx.SdocxValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class SdocxContainerTest {

    private fun res(name: String) = File(javaClass.classLoader!!.getResource("sdocx/$name")!!.toURI())

    private val outDir = File("build/test-sdocx").apply { mkdirs() }

    @Test
    fun validatorAcceptsGenuineSamsungNotesFiles() {
        for (name in listOf("01-basic-formatting.sdocx", "03-image-placement.sdocx")) {
            val r = SdocxValidator.validate(res(name))
            assertTrue("$name: ${r.errors}", r.ok)
        }
    }

    @Test
    fun builtTextNoteIsStructurallyValid() {
        val items = listOf(
            SdocxBuilder.Item.Text("Größere Bühne für das Straßenfest im Juni", SdocxBuilder.Style.H1),
            SdocxBuilder.Item.Text(""),
            SdocxBuilder.Item.Text("Der Verein plant „mehr Platz“ für Musik – Umlaute äöüß und Emoji 😀."),
            SdocxBuilder.Item.Text(""),
            SdocxBuilder.Item.Text("• Punkt eins\n• Punkt zwei"),
        )
        val f = File(outDir, "text_only.sdocx")
        f.outputStream().use { SdocxBuilder().build("Größere Bühne für das Straßenfest", items, it) }
        val r = SdocxValidator.validate(f)
        assertTrue(r.errors.toString(), r.ok)
        ZipFile(f).use { z ->
            val names = z.entries().toList().map { it.name }
            assertTrue(names.contains("note.note"))
            assertTrue(names.contains("pageIdInfo.dat"))
            assertTrue(names.contains("media/mediaInfo.dat"))
            assertTrue(names.contains("end_tag.bin"))
            assertTrue(names.any { it.endsWith(".page") })
            assertEquals(148, z.getInputStream(z.getEntry("end_tag.bin")).readBytes().size)
        }
    }

    @Test
    fun builtNoteWithImagesAndManyPagesIsValid() {
        val red = res("red_400x300.png"); val blue = res("blue_1600x900.png")
        val items = ArrayList<SdocxBuilder.Item>()
        items.add(SdocxBuilder.Item.Text("Titel", SdocxBuilder.Style.H1))
        repeat(40) { i ->
            items.add(SdocxBuilder.Item.Text("Absatz $i: " + "Lorem ipsum dolor sit amet, consectetur adipiscing elit. ".repeat(6)))
            if (i % 7 == 0) items.add(SdocxBuilder.Item.Image(red, 400, 300))
            if (i % 11 == 0) items.add(SdocxBuilder.Item.Image(blue, 1600, 900))
        }
        val f = File(outDir, "with_images.sdocx")
        val info = f.outputStream().use { SdocxBuilder().build("Bildtest", items, it) }
        assertTrue("pages=${info.pages}", info.pages > 3)
        assertEquals(2, info.mediaFiles)
        val r = SdocxValidator.validate(f)
        assertTrue(r.errors.toString(), r.ok)
    }

    @Test
    fun validatorRejectsCorruptedFiles() {
        val f = File(outDir, "corrupt.sdocx")
        f.outputStream().use { SdocxBuilder().build("x", listOf(SdocxBuilder.Item.Text("Hallo")), it) }
        val bytes = f.readBytes()
        // cut the appended end tag
        val cut = File(outDir, "corrupt_cut.sdocx").apply { writeBytes(bytes.copyOf(bytes.size - 148)) }
        assertTrue(!SdocxValidator.validate(cut).ok)
        // not a zip at all
        val fake = File(outDir, "fake.sdocx").apply { writeText("<html>not a note</html>".repeat(20)) }
        assertTrue(!SdocxValidator.validate(fake).ok)
    }

    @Test
    fun uuidLooksLikeSamsungIds() {
        val id = SdocxBuilder().uuid()
        assertTrue(id, Regex("^[0-9a-f]{8}-[0-9a-f]{4}-1[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$").matches(id))
    }
}
