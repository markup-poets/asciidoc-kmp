package org.markup.poet.tck.adapter

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Block tests whose input has preprocessor directives. */
class BlockPreprocessingTest {
    private fun handle(request: String): JsonObject =
        Json.parseToJsonElement(Adapter(emitLocations = true).handle(request)).jsonObject

    private fun JsonObject.blocks() = getValue("blocks").jsonArray.map { it.jsonObject }

    private fun JsonObject.text() = getValue("inlines").jsonArray.single().jsonObject.getValue("value").jsonPrimitive.content

    private fun JsonObject.start() = getValue("location").jsonArray.first().jsonObject

    @Test
    fun conditionalsAreEvaluatedAndLinesKeepTheirNumbers() {
        val request = """{"type":"block","path":"in.adoc","contents":":on:\n\nifdef::on[]\nshown\nendif::[]\nifdef::off[]\nhidden\nendif::[]\n\nlast","options":{}}"""
        val blocks = handle(request).blocks()
        assertEquals(listOf("shown", "last"), blocks.map { it.text() })
        assertEquals(4, blocks[0].start().getValue("line").jsonPrimitive.content.toInt())
        assertEquals(10, blocks[1].start().getValue("line").jsonPrimitive.content.toInt())
        assertNull(blocks[0].start()["file"])
    }

    @Test
    fun includedLinesNameTheirFileAndTakeTheLevelOffset() {
        val request = """{"type":"block","path":"in.adoc","contents":"= Main\n\ninclude::part.adoc[leveloffset=+1]\n\nafter","options":{},
            "additionalFiles":[{"path":"part.adoc","contents":"= Part\n\ninside"}]}"""
        val section = handle(request).blocks().single()
        assertEquals("section", section.getValue("name").jsonPrimitive.content)
        assertEquals(1, section.getValue("level").jsonPrimitive.content.toInt())
        val inside = section.blocks().first()
        assertEquals("inside", inside.text())
        assertEquals(3, inside.start().getValue("line").jsonPrimitive.content.toInt())
        assertEquals("part.adoc", inside.start().getValue("file").jsonArray.single().jsonPrimitive.content)
        val after = section.blocks().last()
        assertEquals(5, after.start().getValue("line").jsonPrimitive.content.toInt())
        assertFalse("file" in after.start())
    }

    @Test
    fun documentWithoutDirectivesIsParsedAsItIs() {
        val request = """{"type":"block","path":"in.adoc","contents":"one\n\ntwo","options":{}}"""
        assertEquals(listOf("one", "two"), handle(request).blocks().map { it.text() })
    }
}
