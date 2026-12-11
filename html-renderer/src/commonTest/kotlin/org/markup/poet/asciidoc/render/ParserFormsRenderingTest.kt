package org.markup.poet.asciidoc.render

import org.markup.poet.asciidoc.parser.DefaultAsciidocParser
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** How forms the parser reads (the `xref:` and `mailto:` macros, styles, built-in attributes) come out as HTML. */
class ParserFormsRenderingTest {

    private fun render(source: String): String {
        val document = DefaultAsciidocParser().parse(source).document
        val builder = DefaultHtmlBuilder(DefaultHtmlEscaper())
        val inlineRenderer = DefaultInlineRenderer(builder)
        return DefaultHtmlRenderer(DefaultBlockRenderer(builder, inlineRenderer), inlineRenderer)
            .render(document, RenderConfig())
            .getOrThrow()
    }

    @Test
    fun `reference without text shows the title of its target`() {
        val html = render("[[target]]\n== Target <section>\n\nSee xref:target[] and <<target>>.")
        assertTrue("See <a href=\"#target\">Target &lt;section&gt;</a> and <a href=\"#target\">Target &lt;section&gt;</a>." in html, html)
    }

    @Test
    fun `reference with text keeps its text`() {
        val html = render("[[target]]\n== Target\n\nSee xref:target[*here*].")
        assertTrue("<a href=\"#target\"><strong>here</strong></a>" in html, html)
    }

    @Test
    fun `reference to an unknown id shows the id`() {
        val html = render("See xref:nowhere[].")
        assertTrue("<a href=\"#nowhere\">nowhere</a>" in html, html)
    }

    @Test
    fun `reference to another document links to its page`() {
        val html = render("See xref:other.adoc#part[Other] and xref:dir/more.adoc[More].")
        assertTrue("<a href=\"other.html#part\">Other</a>" in html, html)
        assertTrue("<a href=\"dir/more.html\">More</a>" in html, html)
    }

    @Test
    fun `mailto macro is a link with subject in the address`() {
        val html = render("mailto:me@example.org[Me,Hi there]")
        assertTrue("<a href=\"mailto:me@example.org?subject=Hi%20there\">Me</a>" in html, html)
    }

    @Test
    fun `listing block named by its language has the language class`() {
        val html = render("[,ruby]\n----\nputs 1\n----")
        assertTrue("<code class=\"language-ruby\">puts 1</code>" in html, html)
    }

    @Test
    fun `comment style hides the block`() {
        val html = render("[comment]\n--\nHidden.\n--\n\nShown.")
        assertFalse("Hidden" in html, html)
        assertTrue("Shown." in html, html)
    }

    @Test
    fun `break carries its id and roles`() {
        val html = render("[#cut.fancy]\n'''\n\n[.sheet]\n<<<")
        assertTrue("<hr id=\"cut\" class=\"fancy\"/>" in html, html)
        assertTrue("<div class=\"sheet\" style=\"page-break-after: always;\"></div>" in html, html)
        assertTrue("<hr/>" in render("'''"))
    }

    @Test
    fun `built-in attributes are escaped where HTML needs it`() {
        val html = render("A{sp}B {lt}b{gt} {amp} {asterisk}x{asterisk} {startsb}y{endsb}")
        assertTrue("A B &lt;b&gt; &amp; *x* [y]" in html, html)
    }

    @Test
    fun `source block with linenums is marked`() {
        for (attributes in listOf("[source,ruby,linenums]", "[source%linenums,ruby]", "[source,ruby,linenums=true]")) {
            val html = render("$attributes\n----\nputs 1\n----")
            assertTrue(Regex("<pre class=\"[^\"]*\\blinenums\\b").containsMatchIn(html), "$attributes: $html")
        }
        val started = render("[source,ruby,linenums,start=10]\n----\nputs 1\n----")
        assertTrue("data-start=\"10\"" in started, started)
    }

    @Test
    fun `source block without linenums is not marked`() {
        val html = render("[source,ruby]\n----\nputs 1\n----\n\n[listing,x,linenums]\n----\nputs 1\n----")
        assertFalse("linenums" in html, html)
    }
}
