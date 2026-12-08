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
 * How block metadata is written. The official TCK has no test with block metadata yet;
 * the shape follows acdc's TCK adapter (github.com/nlopes/acdc).
 */
class BlockMetadataJsonTest {
    private val parser = DefaultAsciidocParser()

    private fun block(source: String, locations: Boolean = false): JsonObject {
        val json = AsgDocumentJsonSerializer(emitLocations = locations).serializeDocument(parser.parse(source).document)
        return Json.parseToJsonElement(json).jsonObject["blocks"]!!.jsonArray.first().jsonObject
    }

    private fun JsonObject.attributes(): Map<String, String> =
        this["metadata"]!!.jsonObject["attributes"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }

    @Test
    fun sourceBlockWritesItsLanguageAndThePositionalSlot() {
        assertEquals(
            mapOf("style" to "source", "$1" to "rust", "language" to "rust"),
            block("[source,rust]\n----\nx\n----").attributes(),
        )
    }

    @Test
    fun emptySlotsKeepTheirNumber() {
        assertEquals(
            mapOf("style" to "source", "$1" to "rust", "$3" to "linenums", "language" to "rust"),
            block("[source,rust,,linenums]\n----\nx\n----").attributes(),
        )
        assertEquals(
            mapOf("style" to "source", "$1" to "rust", "$2" to "linenums", "language" to "rust", "linenums" to "linenums"),
            block("[source,rust,linenums]\n----\nx\n----").attributes(),
        )
    }

    @Test
    fun fencedCodeHasALanguageButNoSlot() {
        assertEquals(mapOf("style" to "source", "language" to "ruby"), block("```ruby\nx\n```").attributes())
    }

    @Test
    fun aListingMadeFromAParagraphSaysSo() {
        val listing = block("[listing]\ntext")
        assertEquals("listing", listing["name"]!!.jsonPrimitive.content)
        assertEquals("paragraph", listing["form"]!!.jsonPrimitive.content)
        assertEquals("indented", block(" text")["form"]!!.jsonPrimitive.content)
        assertNull(block("text")["form"])
    }

    @Test
    fun aBlockStartsAtItsFirstMetadataLine() {
        val listing = block(".Title\n[source,ruby]\n----\nx\n----", locations = true)
        assertEquals(1, listing["location"]!!.jsonArray[0].jsonObject["line"]!!.jsonPrimitive.content.toInt())
        val metadata = listing["metadata"]!!.jsonObject["location"]!!.jsonArray
        assertEquals("1:1", metadata[0].jsonObject.let { "${it["line"]}:${it["col"]}" })
        assertEquals("2:13", metadata[1].jsonObject.let { "${it["line"]}:${it["col"]}" })
    }

    @Test
    fun metadataSurvivesARoundTrip() {
        val source = ".Title\n[source,rust,,linenums]\n----\nx\n----"
        val serializer = AsgDocumentJsonSerializer(emitLocations = true)
        val first = serializer.serializeDocument(parser.parse(source).document)
        val second = serializer.serializeDocument(AsgDocumentJsonDeserializer().deserializeDocument(first))
        assertEquals(first, second)
    }
}
