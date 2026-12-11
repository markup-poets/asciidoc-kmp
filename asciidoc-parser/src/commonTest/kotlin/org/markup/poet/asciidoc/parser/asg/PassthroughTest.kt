package org.markup.poet.asciidoc.parser.asg

import org.markup.poet.asciidoc.asg.Inline
import org.markup.poet.asciidoc.asg.InlineRaw
import org.markup.poet.asciidoc.asg.InlineSpan
import org.markup.poet.asciidoc.asg.InlineText
import org.markup.poet.asciidoc.asg.SpanVariant
import org.markup.poet.asciidoc.asg.plainText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Inline passthroughs, with the rules of Asciidoctor. The shape of the nodes was
 * cross-checked against acdc (github.com/nlopes/acdc).
 */
class PassthroughTest {
    private val parser = BlockTreeParser()

    private fun inlines(source: String): List<Inline> = parser.parseInline(source)

    /** Text nodes as `t:value`, raw nodes as `r:value`, spans as `variant(...)`. */
    private fun shape(inlines: List<Inline>): String = inlines.joinToString(" | ") {
        when (it) {
            is InlineText -> "t:${it.value}"
            is InlineRaw -> "r:${it.content}"
            is InlineSpan -> "${it.variant.name.lowercase()}(${shape(it.inlines)})"
            else -> it::class.simpleName.orEmpty()
        }
    }

    @Test
    fun passMacroIsRaw() {
        val nodes = inlines("Use pass:[<u>*x*</u>] here.")
        assertEquals("t:Use  | r:<u>*x*</u> | t: here.", shape(nodes))
        assertEquals(InlineRaw.PASSTHROUGH, assertIs<InlineRaw>(nodes[1]).format)
    }

    @Test
    fun triplePlusIsRaw() {
        assertEquals("t:a  | r:<em>raw</em> | t: b", shape(inlines("a +++<em>raw</em>+++ b")))
    }

    @Test
    fun doublePlusAndSinglePlusAreLiteralText() {
        assertEquals("t:a <b>*x*</b> b", shape(inlines("a ++<b>*x*</b>++ b")))
        assertEquals("t:a *x* b", shape(inlines("a +*x*+ b")))
        assertEquals("t:in*side*word", shape(inlines("in++*side*++word")))
    }

    @Test
    fun literalTextGetsNoTypographicReplacements() {
        assertEquals("t:a (C) ... -> b", shape(inlines("a +(C) ... ->+ b")))
    }

    @Test
    fun aPlusBetweenWordsOrBeforeASpaceIsNoPassthrough() {
        assertEquals("t:1 + 2 + 3", shape(inlines("1 + 2 + 3")))
        assertEquals("t:a+b+c", shape(inlines("a+b+c")))
    }

    @Test
    fun marksInsideAPassthroughCloseNoSpan() {
        val span = assertIs<InlineSpan>(inlines("*a +*+ b*").single())
        assertEquals(SpanVariant.STRONG, span.variant)
        assertEquals("a * b", plainText(span.inlines))
    }

    @Test
    fun passthroughInsideCodeSpan() {
        val span = assertIs<InlineSpan>(inlines("`+{name}+`").single())
        assertEquals(SpanVariant.CODE, span.variant)
        assertEquals("t:{name}", shape(span.inlines))
    }

    @Test
    fun passMacroWithQuotesParsesSpansAndKeepsTheRestRaw() {
        assertEquals(
            "t:The  | r:<del>strike  | strong(r:this) | r:</del> | t: end",
            shape(inlines("The pass:q[<del>strike *this*</del>] end")),
        )
    }

    @Test
    fun passMacroWithoutMacrosLeavesLinksAlone() {
        assertEquals("r:link:https://example.org[Label]", shape(inlines("pass:q[link:https://example.org[Label\\]]")))
    }

    @Test
    fun passMacroWithSpecialCharsGivesText() {
        assertEquals("t:<b> & co", shape(inlines("pass:c[<b> & co]")))
    }

    @Test
    fun escapedBracketInPassMacro() {
        assertEquals("r:one]two", shape(inlines("pass:[one\\]two]")))
    }

    @Test
    fun aBackslashKeepsThePassthroughMarks() {
        assertEquals("t:+not literal+", shape(inlines("\\+not literal+")))
        assertEquals("t:pass:[x]", shape(inlines("\\pass:[x]")))
    }

    @Test
    fun unclosedPassthroughIsText() {
        assertEquals("t:a +++b", shape(inlines("a +++b")))
        assertEquals("t:pass:[open", shape(inlines("pass:[open")))
    }

    @Test
    fun plainTextIncludesPassthroughContent() {
        assertEquals("a <b> c", plainText(inlines("a pass:[<b>] c")))
    }
}
