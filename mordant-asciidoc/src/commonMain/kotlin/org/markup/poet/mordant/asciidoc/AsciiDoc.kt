package org.markup.poet.mordant.asciidoc

import com.github.ajalt.mordant.rendering.Lines
import com.github.ajalt.mordant.rendering.Widget
import com.github.ajalt.mordant.rendering.WidthRange
import com.github.ajalt.mordant.terminal.Terminal

/**
 * A [Widget] that renders an [AsciiDoc](https://asciidoc.org/) string.
 *
 * The document is rendered as written: `include::` directives are not resolved, and the content of
 * `ifdef::` style conditionals is always shown.
 *
 * @property hyperlinks If `true`, links will always be rendered with ANSI hyperlinks. If `false`,
 *   links will always print their targets instead. By default, hyperlinks are used if the current
 *   terminal supports them.
 */
class AsciiDoc(
    private val asciidoc: String,
    private val hyperlinks: Boolean? = null,
) : Widget {
    private var document: Widget? = null
    private fun document(t: Terminal): Widget {
        if (document == null) {
            document = AsciiDocRenderer(
                asciidoc, t.theme, hyperlinks ?: t.terminalInfo.ansiHyperLinks
            ).render()
        }
        return document!!
    }

    override fun measure(t: Terminal, width: Int): WidthRange = document(t).measure(t, width)
    override fun render(t: Terminal, width: Int): Lines = document(t).render(t, width)
}
