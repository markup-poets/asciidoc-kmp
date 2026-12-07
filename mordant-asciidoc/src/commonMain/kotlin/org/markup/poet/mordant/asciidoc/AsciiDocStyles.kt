package org.markup.poet.mordant.asciidoc

import com.github.ajalt.colormath.model.RGB
import com.github.ajalt.mordant.rendering.TextStyle
import com.github.ajalt.mordant.rendering.Theme

/**
 * Theme keys for the parts of AsciiDoc that have no Markdown counterpart.
 *
 * Mordant's themes do not define these keys, so each has a default here. Plain themes such as
 * `Theme.Plain` get no styles. To change a style, set the key in the terminal's theme:
 *
 * ```
 * val theme = Theme(Theme.Default) { styles["asciidoc.mark"] = TextColors.black on TextColors.yellow }
 * ```
 *
 * Everything else (headings, emphasis, code, links, tables, block quotes) is styled with Mordant's
 * `markdown.*` keys.
 */
object AsciiDocStyles {
    const val ADMONITION_NOTE: String = "asciidoc.admonition.note"
    const val ADMONITION_TIP: String = "asciidoc.admonition.tip"
    const val ADMONITION_IMPORTANT: String = "asciidoc.admonition.important"
    const val ADMONITION_WARNING: String = "asciidoc.admonition.warning"
    const val ADMONITION_CAUTION: String = "asciidoc.admonition.caution"
    const val MARK: String = "asciidoc.mark"
    const val BLOCK_TITLE: String = "asciidoc.block.title"

    // The colors of Mordant's default theme
    private val highlight = RGB("#61afef")
    private val red = RGB("#e06c75")
    private val yellow = RGB("#e5c07b")
    private val green = RGB("#98c379")

    /** The styles used for keys that the terminal's theme does not define. */
    val defaults: Map<String, TextStyle> = mapOf(
        ADMONITION_NOTE to TextStyle(highlight, bold = true),
        ADMONITION_TIP to TextStyle(green, bold = true),
        ADMONITION_IMPORTANT to TextStyle(red, bold = true),
        ADMONITION_WARNING to TextStyle(yellow, bold = true),
        ADMONITION_CAUTION to TextStyle(yellow, bold = true),
        MARK to TextStyle(inverse = true),
        BLOCK_TITLE to TextStyle(italic = true),
    )

    /**
     * The style for [key]: the theme's if it defines one, otherwise the default. A theme that
     * defines no Markdown styles at all, like [Theme.Plain], is a plain theme, so it gets no
     * default styles either.
     */
    internal fun style(theme: Theme, key: String): TextStyle {
        theme.styleOrNull(key)?.let { return it }
        if (theme.styleOrNull("markdown.strong") == null) return TextStyle()
        return defaults[key] ?: TextStyle()
    }
}
