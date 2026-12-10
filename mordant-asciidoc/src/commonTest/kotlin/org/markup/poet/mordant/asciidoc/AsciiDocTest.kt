package org.markup.poet.mordant.asciidoc

import com.github.ajalt.mordant.rendering.AnsiLevel
import com.github.ajalt.mordant.rendering.TextStyle
import com.github.ajalt.mordant.rendering.TextStyles.Companion.hyperlink
import com.github.ajalt.mordant.rendering.TextStyles.bold
import com.github.ajalt.mordant.rendering.TextStyles.dim
import com.github.ajalt.mordant.rendering.Theme
import com.github.ajalt.mordant.terminal.Terminal
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlin.js.JsName
import kotlin.test.Test

// Header rules are styled by removing the bold from the theme style
private val TextStyle.colorOnly get() = TextStyle(color, bgColor)

class AsciiDocTest {
    private val strong = Theme.Default.style("markdown.strong")
    private val emph = Theme.Default.style("markdown.emph")
    private val code = Theme.Default.style("markdown.code.span")
    private val codeBlock = Theme.Default.style("markdown.code.block")
    private val quote = Theme.Default.style("markdown.blockquote")
    private val h1 = Theme.Default.style("markdown.h1")
    private val linkText = Theme.Default.style("markdown.link.text")
    private val imgAlt = Theme.Default.style("markdown.img.alt-text")
    private val mark = AsciiDocStyles.defaults.getValue(AsciiDocStyles.MARK)
    private val blockTitle = AsciiDocStyles.defaults.getValue(AsciiDocStyles.BLOCK_TITLE)
    private val note = AsciiDocStyles.defaults.getValue(AsciiDocStyles.ADMONITION_NOTE)
    private val muted = Theme.Default.muted

    @[Test JsName("default_style_is_colored")]
    fun `default style is colored`() {
        AsciiDocStyles.defaults.size shouldBe 7
        AsciiDocStyles.defaults.values.forEach { it shouldNotBe TextStyle() }
    }

    @Test
    fun empty() = doTest("", "")

    @Test
    fun paragraphs() = doTest(
        """
Paragraph one
wrapped line.

Paragraph two.
""", """
Paragraph one wrapped line.

Paragraph two.
"""
    )

    @[Test JsName("paragraph_wrapping")]
    fun `paragraph wrapping`() = doTest(
        """
one two three four five six
""", """
one two
three four
five six
""", width = 10
    )

    @[Test JsName("crlf_line_endings")]
    fun `crlf line endings`() = doTest("one\r\n\r\ntwo", "one\n\ntwo")

    @[Test JsName("inline_styles")]
    fun `inline styles`() = doTest(
        """
*strong* _emph_ `code` #mark# H~2~O x^2^ **un**constrained *_nested_*
""", """
${strong("strong")} ${emph("emph")} ${code("code")} ${mark("mark")} H2O x2 ${strong("un")}constrained ${strong(emph("nested"))}
"""
    )

    @[Test JsName("hard_line_break")]
    fun `hard line break`() = doTest(
        """
one +
two
""", """
one
two
""", theme = Theme.Plain
    )

    @[Test JsName("links_without_hyperlinks")]
    fun `links without hyperlinks`() = doTest(
        """
https://example.com[Example] and https://example.com/bare
""", """
${linkText("Example${dim("(https://example.com)")}")} and ${linkText("https://example.com/bare")}
"""
    )

    @[Test JsName("links_with_hyperlinks")]
    fun `links with hyperlinks`() = doTest(
        """
https://example.com[Example] and https://example.com/bare
""", """
${(linkText + hyperlink("https://example.com"))("Example")} and ${(linkText + hyperlink("https://example.com/bare"))("https://example.com/bare")}
""", hyperlinks = true
    )

    @Test
    fun xrefs() = doTest(
        """
<<target>> <<target,Text>> xref:other[Macro]
""", """
${linkText("target")} ${linkText("Text")} ${linkText("Macro")}
"""
    )

    @[Test JsName("xref_without_text_shows_the_section_title")]
    fun `xref without text shows the section title`() = doTest(
        """
See <<_setup>> and <<install>> and <<missing>>.

== Setup

[#install]
=== Install *it*
""", """
See Setup and Install it and missing.

─────────────── Setup ────────────────

              Install it              ░
""", width = 38, theme = Theme.Plain
    )

    @[Test JsName("inline_macros")]
    fun `inline macros`() = doTest(
        """
kbd:[Ctrl+C] btn:[OK] menu:File[Save As] image:icon.png[Icon] image:icon.png[] note.footnote:[One, two.] pass:[<b>] foo:bar[baz]
""", """
${code("Ctrl+C")} ${code("OK")} ${code("File › Save As")} 🖼️ ${imgAlt("Icon")} 🖼️ ${imgAlt("icon.png")} note.${muted("[One, two.]")} <b> foo:bar[baz]
""", width = 200
    )

    @[Test JsName("document_title")]
    fun `document title`() = doTest(
        """
= Title

para
""", """
═══════════ Title ════════════

para
""", width = 30, theme = Theme.Plain
    )

    @[Test JsName("document_title_style")]
    fun `document title style`() = doTest(
        """
= Title
""", """
${h1.colorOnly("═══ ${bold("Title")} ═══")}
""", width = 13
    )

    @Test
    fun sections() = doTest(
        """
== Section

para

=== Three

==== Four
""", """
────────── Section ───────────

para

            Three             ░

             Four             ░
""", width = 30, theme = Theme.Plain
    )

    @[Test JsName("sections_ascii")]
    fun `sections ascii`() = doTest(
        """
= Title

== Section
""", """
=========== Title ============

---------- Section -----------
""", width = 30, theme = Theme.PlainAscii
    )

    @[Test JsName("discrete_heading")]
    fun `discrete heading`() = doTest(
        """
[discrete]
== Discrete

text
""", """
────────── Discrete ──────────

text
""", width = 30, theme = Theme.Plain
    )

    @[Test JsName("unordered_list")]
    fun `unordered list`() = doTest(
        """
* a
* b
** c
* d
""", """
 • a
 • b
    • c
 • d
""", theme = Theme.Plain
    )

    @[Test JsName("ordered_list")]
    fun `ordered list`() = doTest(
        """
. a
. b
.. c
""", """
 1. a
 2. b
     1. c
""", theme = Theme.Plain
    )

    @Test
    fun checklist() = doTest(
        """
* [x] done
* [ ] todo
* plain
""", """
 • ☑ done
 • ☐ todo
 • plain
""", theme = Theme.Plain
    )

    @[Test JsName("checklist_ascii")]
    fun `checklist ascii`() = doTest(
        """
* [*] done
* [ ] todo
""", """
 * [x] done
 * [ ] todo
""", theme = Theme.PlainAscii
    )

    @[Test JsName("list_continuation")]
    fun `list continuation`() = doTest(
        """
* item
+
----
code
----
""", """
 • item
   ╭────╮
   │code│
   ╰────╯
""", theme = Theme.Plain
    )

    @[Test JsName("description_list")]
    fun `description list`() = doTest(
        """
term:: desc
other::
more
""", """
${strong("term")}
    desc
${strong("other")}
    more
"""
    )

    @[Test JsName("callout_list")]
    fun `callout list`() = doTest(
        """
----
code <1>
----
<1> first
<2> second
""", """
╭────────╮
│code <1>│
╰────────╯

<1> first ░
<2> second
""", theme = Theme.Plain
    )

    @[Test JsName("admonition_paragraph")]
    fun `admonition paragraph`() = doTest(
        """
NOTE: Be careful.
""", """
${note("NOTE")} Be careful.
"""
    )

    @[Test JsName("admonition_styles")]
    fun `admonition styles`() {
        for (name in listOf("NOTE", "TIP", "IMPORTANT", "WARNING", "CAUTION")) {
            val style = AsciiDocStyles.defaults.getValue("asciidoc.admonition.${name.lowercase()}")
            doTest("$name: text", "${style(name)} text")
        }
    }

    @[Test JsName("theme_overrides_default_style")]
    fun `theme overrides default style`() {
        val style = TextStyle(bold = true)
        val theme = Theme(Theme.Default) { styles[AsciiDocStyles.MARK] = style }
        doTest("#marked#", style("marked"), theme = theme)
    }

    @[Test JsName("table_row_span_cell_alignment_and_footer")]
    fun `table row span cell alignment and footer`() = doTest(
        """
[%header%footer,cols="1,1"]
|===
|A |B

.2+|tall |one
>|two

|sum |3
|===
""", """
┌──────┬─────┐
│ A    │ B   │
╞══════╪═════╡
│ tall │ one │
│      ├─────┤
│      │ two │
╞══════╪═════╡
│ sum  │ 3   │
└──────┴─────┘
""", theme = Theme.Plain
    )

    @[Test JsName("table_cell_styles")]
    fun `table cell styles`() = doTest(
        """
|===
s|strong e|emph m|mono
|===
""", """
┌────────┬──────┬──────┐
│ ${strong("strong")} │ ${emph("emph")} │ ${code("mono")} │
└────────┴──────┴──────┘
"""
    )

    @[Test JsName("admonition_block")]
    fun `admonition block`() = doTest(
        """
[WARNING]
====
One.

Two.
====
""", """
WARNING One.
            ░
        Two.
""", theme = Theme.Plain
    )

    @[Test JsName("admonition_style_on_paragraph")]
    fun `admonition style on paragraph`() = doTest(
        """
[TIP]
A tip.
""", """
TIP A tip.
""", theme = Theme.Plain
    )

    @[Test JsName("listing_block")]
    fun `listing block`() = doTest(
        """
----
val x = 1
  *indented*
----
""", """
╭────────────╮
│${codeBlock("val x = 1   ")}│
│${codeBlock("  *indented*")}│
╰────────────╯
"""
    )

    @[Test JsName("listing_block_without_border")]
    fun `listing block without border`() = doTest(
        """
----
val x = 1
----
""", """
val x = 1
""", theme = Theme(Theme.Plain) { flags["markdown.code.block.border"] = false }
    )

    @[Test JsName("source_block_language")]
    fun `source block language`() = doTest(
        """
[source,kotlin]
----
val x = 1
----
""", """
╭─ kotlin ╮
│val x = 1│
╰─────────╯
""", theme = Theme.Plain
    )

    @[Test JsName("listing_block_title")]
    fun `listing block title`() = doTest(
        """
.Title
[source,kotlin]
----
code
----
""", """
╭─ Title ╮
│code   │
╰───────╯
""", theme = Theme.Plain
    )

    @[Test JsName("literal_block")]
    fun `literal block`() = doTest(
        """
....
lit  eral
....
""", """
╭─────────╮
│lit  eral│
╰─────────╯
""", theme = Theme.Plain
    )

    @[Test JsName("quote_block")]
    fun `quote block`() = doTest(
        """
____
Quoted.
____
""", """
${quote("▎ Quoted.")}
"""
    )

    @[Test JsName("quote_attribution")]
    fun `quote attribution`() = doTest(
        """
[quote, Someone, Somewhere]
____
Quoted.
____
""", """
▎ Quoted.
▎ — Someone, Somewhere
""", theme = Theme.Plain
    )

    @[Test JsName("quote_wrapping")]
    fun `quote wrapping`() = doTest(
        """
____
one two three four
____
""", """
| one two
| three
| four
""", width = 9, theme = Theme.PlainAscii
    )

    @Test
    fun verse() = doTest(
        """
[verse]
____
one
  two
____
""", """
▎ one
▎   two
""", theme = Theme.Plain
    )

    @[Test JsName("example_block")]
    fun `example block`() = doTest(
        """
.Ex
====
content
====
""", """
╭─ Ex ──╮
│content│
╰───────╯
""", theme = Theme.Plain
    )

    @[Test JsName("sidebar_block")]
    fun `sidebar block`() = doTest(
        """
****
side
****
""", """
╭────╮
│side│
╰────╯
""", theme = Theme.Plain
    )

    @[Test JsName("open_block")]
    fun `open block`() = doTest(
        """
--
open
--
""", """
open
""", theme = Theme.Plain
    )

    @[Test JsName("block_title")]
    fun `block title`() = doTest(
        """
.The *title*
text
""", """
${blockTitle("The ${strong("title")}")}
text
"""
    )

    @[Test JsName("table_with_header")]
    fun `table with header`() = doTest(
        """
|===
|a |b

|c |d
|===
""", """
┌───┬───┐
│ a │ b │
╞═══╪═══╡
│ c │ d │
└───┴───┘
""", theme = Theme.Plain
    )

    @[Test JsName("table_ascii")]
    fun `table ascii`() = doTest(
        """
[%header]
|===
|a |b
|c |d
|===
""", """
+---+---+
| a | b |
+===+===+
| c | d |
+---+---+
""", theme = Theme.PlainAscii
    )

    @[Test JsName("table_alignment")]
    fun `table alignment`() = doTest(
        """
[cols="<,^,>"]
|===
|a |b |c
|ddd |eee |fff
|===
""", """
┌─────┬─────┬─────┐
│ a   │  b  │   c │
├─────┼─────┼─────┤
│ ddd │ eee │ fff │
└─────┴─────┴─────┘
""", theme = Theme.Plain
    )

    @[Test JsName("table_column_span")]
    fun `table column span`() = doTest(
        """
|===
|a |b
2+|c
|===
""", """
┌───┬───┐
│ a │ b │
├───┴───┤
│ c     │
└───────┘
""", theme = Theme.Plain
    )

    @[Test JsName("table_title_and_inline_styles")]
    fun `table title and inline styles`() = doTest(
        """
.Cap
|===
|*a*
|===
""", """
${blockTitle("Cap")}
┌───┐
│ ${strong("a")} │
└───┘
"""
    )

    @[Test JsName("thematic_break")]
    fun `thematic break`() = doTest(
        """
a

'''

b
""", """
a

──────────

b
""", width = 10, theme = Theme.Plain
    )

    @[Test JsName("page_break")]
    fun `page break`() = doTest(
        """
a

<<<

b
""", """
a

b
""", theme = Theme.Plain
    )

    @[Test JsName("block_image")]
    fun `block image`() = doTest(
        """
image::x.png[Alt text]

image::y.png[]
""", """
🖼️ ${imgAlt("Alt text")}

🖼️ ${imgAlt("y.png")}
"""
    )

    @[Test JsName("unresolved_directives")]
    fun `unresolved directives`() = doTest(
        """
include::other.adoc[]

video::v.mp4[]

foo::bar[]
""", """
${muted("include::other.adoc[]")}

${muted("video: v.mp4")}

${muted("foo::bar[]")}
"""
    )

    @[Test JsName("conditional_content_is_shown")]
    fun `conditional content is shown`() = doTest(
        """
ifdef::x[]
shown
endif::[]
""", """
shown
""", theme = Theme.Plain
    )

    @[Test JsName("toc_is_skipped")]
    fun `toc is skipped`() = doTest(
        """
toc::[]

text
""", """
text
""", theme = Theme.Plain
    )

    private fun doTest(
        asciidoc: String,
        expected: String,
        width: Int = 79,
        theme: Theme = Theme.Default,
        hyperlinks: Boolean = false,
    ) {
        val terminal = Terminal(
            ansiLevel = AnsiLevel.TRUECOLOR,
            width = width,
            theme = theme,
            hyperlinks = hyperlinks
        )
        val actual = terminal.render(AsciiDoc(asciidoc.trim('\n'))).normalizeHyperlinks()
        try {
            actual shouldBe expected.trim('\n').replace("░", "").normalizeHyperlinks()
        } catch (e: Throwable) {
            println("░".repeat(80))
            println(actual)
            println("░".repeat(80))
            throw e
        }
    }
}

private fun String.normalizeHyperlinks(): String {
    var i = 1
    val regex = Regex(";id=([^;]+);")
    val map = mutableMapOf<String, Int>()
    regex.findAll(this).forEach { map.getOrPut(it.value) { i++ } }
    return regex.replace(this) { ";id=${map[it.value]};" }
}
