package org.markup.poet.asciidoc.asg.serialization

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.markup.poet.asciidoc.asg.InlineReplacement
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.parser.DefaultAsciidocParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The official ASG schema has no node for a typographic replacement. In JSON it is part of
 * the text around it, with the character it stands for.
 */
class ReplacementJsonTest {
    private val document = DefaultAsciidocParser().parse("don't -- *can't* stop").document

    @Test
    fun theTreeHasReplacementNodes() {
        val paragraph = document.blocks.single() as LeafBlock
        assertTrue(paragraph.inlines.any { it is InlineReplacement })
    }

    @Test
    fun theJsonHasOnlyTextAndSpansWithTheSameLocationsAsBefore() {
        val json = Json.parseToJsonElement(AsgDocumentJsonSerializer(emitLocations = true).serializeDocument(document))
        val inlines = json.jsonObject.getValue("blocks").jsonArray.single().jsonObject.getValue("inlines").jsonArray.map { it.jsonObject }

        assertEquals(listOf("text", "span", "text"), inlines.map { it.getValue("name").jsonPrimitive.content })
        assertEquals("don’t — ", inlines[0].getValue("value").jsonPrimitive.content)
        assertEquals(listOf(1, 9), inlines[0].getValue("location").jsonArray.map { it.jsonObject.getValue("col").jsonPrimitive.content.toInt() })

        val inSpan = inlines[1].getValue("inlines").jsonArray.single().jsonObject
        assertEquals("text", inSpan.getValue("name").jsonPrimitive.content)
        assertEquals("can’t", inSpan.getValue("value").jsonPrimitive.content)
        assertEquals(" stop", inlines[2].getValue("value").jsonPrimitive.content)
    }
}
