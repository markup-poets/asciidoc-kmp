package org.markup.poet.asciidoc.asg.serialization

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.markup.poet.asciidoc.parser.DefaultAsciidocParser
import org.markup.poet.asciidoc.parser.ParseOptions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IncludedFileLocationJsonTest {
    private val files = mapOf("part.adoc" to "from the part\n")
    private val document = DefaultAsciidocParser()
        .parse("in the document\n\ninclude::part.adoc[]", ParseOptions("main.adoc", readFile = { files[it] }))
        .document

    private fun blocks(json: String) = Json.parseToJsonElement(json).jsonObject.getValue("blocks").jsonArray.map { it.jsonObject }

    private fun positions(node: JsonElement): List<JsonObject> = when (node) {
        is JsonObject -> node.flatMap { (key, value) ->
            if (key == "location") value.jsonArray.map { it.jsonObject } else positions(value)
        }
        is JsonArray -> node.flatMap(::positions)
        else -> emptyList()
    }

    @Test
    fun aPositionInAnIncludedFileNamesTheFile() {
        val (inDocument, fromPart) = blocks(AsgDocumentJsonSerializer(emitLocations = true).serializeDocument(document))

        assertTrue(positions(inDocument).isNotEmpty())
        assertTrue(positions(inDocument).none { "file" in it })

        val included = positions(fromPart)
        assertTrue(included.isNotEmpty())
        for (position in included) {
            assertEquals(listOf("part.adoc"), position.getValue("file").jsonArray.map { it.jsonPrimitive.content })
            assertEquals(1, position.getValue("line").jsonPrimitive.content.toInt())
        }
    }

    @Test
    fun withoutLocationsNoFileIsWritten() {
        assertFalse("part.adoc" in AsgDocumentJsonSerializer(emitLocations = false).serializeDocument(document))
    }

    @Test
    fun theFileComesBackWhenTheJsonIsRead() {
        val json = AsgDocumentJsonSerializer(emitLocations = true).serializeDocument(document)
        val read = AsgDocumentJsonDeserializer().deserializeDocument(json)
        assertEquals(listOf("part.adoc"), read.blocks[1].location?.start?.file)
        assertEquals(null, read.blocks[0].location?.start?.file)
    }
}
