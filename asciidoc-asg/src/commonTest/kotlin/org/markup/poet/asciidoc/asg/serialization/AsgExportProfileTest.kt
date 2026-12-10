package org.markup.poet.asciidoc.asg.serialization

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.markup.poet.asciidoc.parser.DefaultAsciidocParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The export profile decides what an ASG export contains beyond the parsed
 * tree; the parser output is the same for both.
 */
class AsgExportProfileTest {

    private val parser = DefaultAsciidocParser()

    private fun blocks(source: String, profile: AsgExportProfile): List<JsonObject> {
        val serializer = AsgDocumentJsonSerializer(emitLocations = false, profile = profile)
        val document = Json.parseToJsonElement(serializer.serializeDocument(parser.parse(source).document)).jsonObject
        return document["blocks"]!!.jsonArray.map { it.jsonObject }
    }

    private fun JsonObject.id(): String? = this["id"]?.jsonPrimitive?.content

    @Test
    fun tckProfileLeavesGeneratedSectionIdsOut() {
        val section = blocks("== Section 1\n\ntext", AsgExportProfile.TCK).single()
        assertNull(section.id())
    }

    @Test
    fun fullProfileExportsGeneratedSectionIds() {
        val source = "== Section 1\n\n=== Section 1.1\n\ntext\n\n== Section 1"
        val (first, second) = blocks(source, AsgExportProfile.FULL)
        assertEquals("_section_1", first.id())
        assertEquals("_section_1_1", first["blocks"]!!.jsonArray.first().jsonObject.id())
        assertEquals("_section_1_2", second.id())
    }

    @Test
    fun tckProfileKeepsAGeneratedIdACrossReferencePointsAt() {
        val source = "== First\n\nSee <<_second>>.\n\n== Second\n\ntext"
        val (first, second) = blocks(source, AsgExportProfile.TCK)
        assertNull(first.id())
        assertEquals("_second", second.id())
    }

    @Test
    fun declaredIdsAreExportedOnTheBlockInBothProfiles() {
        for (profile in AsgExportProfile.entries) {
            val (section) = blocks("[#top.lead]\n== Title\n\n[[note]]\ntext", profile)
            assertEquals("top", section.id(), "$profile")
            val metadata = section["metadata"]!!.jsonObject
            assertNull(metadata["attributes"], "the id is not repeated inside metadata ($profile)")
            assertEquals("lead", metadata["roles"]!!.jsonArray.single().jsonPrimitive.content)
            assertEquals("note", section["blocks"]!!.jsonArray.single().jsonObject.id(), "$profile")
        }
    }

    @Test
    fun discreteHeadingsGetGeneratedIdsOnlyInTheFullProfile() {
        val source = "[discrete]\n== Aside"
        assertNull(blocks(source, AsgExportProfile.TCK).single().id())
        assertEquals("_aside", blocks(source, AsgExportProfile.FULL).single().id())
    }

    @Test
    fun documentCanSwitchGeneratedIdsOff() {
        val section = blocks(":sectids!:\n\n== Section", AsgExportProfile.FULL).single()
        assertNull(section.id())
    }

    @Test
    fun reftextIsExportedOnTheBlock() {
        val section = blocks("[#top,reftext=The top]\n== Title", AsgExportProfile.TCK).single()
        assertEquals("The top", section["reftext"]!!.jsonArray.single().jsonObject["value"]!!.jsonPrimitive.content)
        assertNull(section["metadata"]!!.jsonObject["attributes"])
    }

    @Test
    fun exportedIdsSurviveTheRoundTrip() {
        val serializer = AsgDocumentJsonSerializer(emitLocations = false)
        val json = serializer.serializeDocument(parser.parse("[#top]\n== Title\n\ntext").document)
        val decoded = AsgDocumentJsonDeserializer().deserializeDocument(json)
        assertEquals(json, serializer.serializeDocument(decoded))
    }

    private fun targets(source: String, profile: AsgExportProfile): List<String> =
        blocks(source, profile).first()["inlines"]!!.jsonArray.map { it.jsonObject }
            .filter { it["name"]?.jsonPrimitive?.content == "ref" }
            .map { it["target"]!!.jsonPrimitive.content }

    @Test
    fun referenceBySectionTitlePointsAtTheSectionId() {
        val source = "<<Second Part>>, <<Named>>, <<named-id>>, <<Missing One>>\n\n== Second Part\n\n[#named-id]\n== Named"
        for (profile in AsgExportProfile.entries) {
            assertEquals(listOf("_second_part", "named-id", "named-id", "Missing One"), targets(source, profile))
        }
        val (_, second, named) = blocks(source, AsgExportProfile.TCK)
        assertEquals("_second_part", second.id())
        assertEquals("named-id", named.id())
    }

    @Test
    fun anIdWinsOverATitleWithTheSameText() {
        val source = "<<intro>>\n\n== intro\n\n[#intro]\n== Other"
        assertEquals(listOf("intro"), targets(source, AsgExportProfile.FULL))
    }

    @Test
    fun videoPositionalAttributesArePosterWidthAndHeight() {
        fun attributes(source: String) =
            blocks(source, AsgExportProfile.TCK).single()["metadata"]!!.jsonObject["attributes"]!!.jsonObject
                .mapValues { it.value.jsonPrimitive.content }
        assertEquals(mapOf("poster" to "youtube"), attributes("video::abc[youtube]"))
        assertEquals(
            mapOf("$1" to "300", "$2" to "400", "poster" to "Alt", "width" to "300", "height" to "400"),
            attributes("video::a.mp4[Alt,300,400]"),
        )
        assertEquals(
            mapOf("$1" to "300", "poster" to "Alt", "width" to "500"),
            attributes("video::a.mp4[Alt,300,width=500]"),
        )
        assertEquals(mapOf("style" to "x"), attributes("audio::a.mp3[x]"))
    }

    @Test
    fun breakIsExportedWithItsMetadata() {
        val block = blocks("[#last.print]\n<<<", AsgExportProfile.TCK).single()
        assertEquals("last", block.id())
        assertEquals("print", block["metadata"]!!.jsonObject["roles"]!!.jsonArray.single().jsonPrimitive.content)
    }

    @Test
    fun sourceBlockNamedByLanguageExportsStyleAndLanguage() {
        val attributes = blocks("[,ruby]\n----\nputs 1\n----", AsgExportProfile.TCK).single()["metadata"]!!.jsonObject["attributes"]!!.jsonObject
        assertEquals("source", attributes["style"]!!.jsonPrimitive.content)
        assertEquals("ruby", attributes["language"]!!.jsonPrimitive.content)
    }

    @Test
    fun linenumsOptionOfASourceBlockIsAlsoAnAttribute() {
        val metadata = blocks("[source,rust,options=linenums]\n----\nx\n----", AsgExportProfile.TCK).single()["metadata"]!!.jsonObject
        assertEquals("", metadata["attributes"]!!.jsonObject["linenums"]!!.jsonPrimitive.content)
        assertEquals("linenums", metadata["options"]!!.jsonArray.single().jsonPrimitive.content)
    }

    @Test
    fun blockTitleAboveASectionHeadingIsNotTheSectionTitle() {
        val section = blocks(".Block title\n== Section\n\ntext", AsgExportProfile.TCK).single()
        assertEquals("Section", section["title"]!!.jsonArray.single().jsonObject["value"]!!.jsonPrimitive.content)
    }

    @Test
    fun passthroughBlockContentIsExportedAsRaw() {
        val block = blocks("++++\n<b>x</b>\n// kept\n++++", AsgExportProfile.TCK).single()
        val inline = block["inlines"]!!.jsonArray.single().jsonObject
        assertEquals("raw", inline["name"]!!.jsonPrimitive.content)
        assertEquals("<b>x</b>\n// kept", inline["value"]!!.jsonPrimitive.content)
        val listing = blocks("----\nx\n----", AsgExportProfile.TCK).single()
        assertEquals("text", listing["inlines"]!!.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
    }
}
