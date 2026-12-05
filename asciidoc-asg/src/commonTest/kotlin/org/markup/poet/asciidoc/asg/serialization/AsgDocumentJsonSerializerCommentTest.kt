package org.markup.poet.asciidoc.asg.serialization

import org.markup.poet.asciidoc.parser.DefaultAsciidocParser
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Comments are not part of the ASG. A document with comments serializes to
 * the same JSON blocks as the document without them.
 */
class AsgDocumentJsonSerializerCommentTest {

    private val serializer = AsgDocumentJsonSerializer(emitLocations = false)
    private val parser = DefaultAsciidocParser()

    private fun json(source: String): String = serializer.serializeDocument(parser.parse(source).document)

    @Test
    fun lineAndBlockCommentsAreLeftOut() {
        val withComments = """
            // leading note
            first

            ////
            hidden
            ////

            * item
            // between items
            * other

            ****
            // only a comment
            ****
        """.trimIndent()
        val without = """
            first

            * item
            * other

            ****
            ****
        """.trimIndent()
        assertEquals(json(without), json(withComments))
    }
}
