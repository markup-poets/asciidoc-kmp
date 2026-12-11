package org.markup.poet.asciidoc.render

import org.markup.poet.asciidoc.asg.BibliographyEntryBlock
import org.markup.poet.asciidoc.asg.Block
import org.markup.poet.asciidoc.asg.BlockMacro
import org.markup.poet.asciidoc.asg.BlockMacroName
import org.markup.poet.asciidoc.asg.BlockMetadata
import org.markup.poet.asciidoc.asg.BreakBlock
import org.markup.poet.asciidoc.asg.BreakVariant
import org.markup.poet.asciidoc.asg.CommentBlock
import org.markup.poet.asciidoc.asg.ConditionalBlock
import org.markup.poet.asciidoc.asg.CustomBlockMacro
import org.markup.poet.asciidoc.asg.DListBlock
import org.markup.poet.asciidoc.asg.DiscreteHeading
import org.markup.poet.asciidoc.asg.IncludeBlock
import org.markup.poet.asciidoc.asg.Inline
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.LeafBlockName
import org.markup.poet.asciidoc.asg.ListBlock
import org.markup.poet.asciidoc.asg.ListVariant
import org.markup.poet.asciidoc.asg.ParentBlock
import org.markup.poet.asciidoc.asg.ParentBlockName
import org.markup.poet.asciidoc.asg.RawBlock
import org.markup.poet.asciidoc.asg.SectionBlock
import org.markup.poet.asciidoc.asg.TableBlock
import org.markup.poet.asciidoc.asg.TableCell
import org.markup.poet.asciidoc.asg.TableCellStyle
import org.markup.poet.asciidoc.asg.TableColumn
import org.markup.poet.asciidoc.asg.TableColumnAlignment
import org.markup.poet.asciidoc.asg.TableRow
import org.markup.poet.asciidoc.asg.builtInBlockStyles
import org.markup.poet.asciidoc.asg.plainText

/**
 * Renders ASG block nodes to HTML.
 *
 * BlockRenderer handles structural components like sections, paragraphs, lists,
 * verbatim blocks, and block containers. It processes block nodes and their
 * nested content to produce semantic HTML5 output.
 *
 * Implementations must ensure:
 * - Block nodes are converted to appropriate semantic HTML5 elements
 * - Nested content (inlines, nested blocks) is rendered correctly
 * - CSS classes from the theme are applied consistently
 * - Block metadata (id, roles, title) is reflected in the output
 * - IDs are generated for elements that need them (e.g., headings)
 */
interface BlockRenderer {
    /**
     * Renders a block node to HTML.
     *
     * @param block The block node to render
     * @param context The rendering context containing configuration and state
     * @return The HTML string representation of the block node
     */
    fun render(block: Block, context: RenderContext): String
}

/**
 * Default implementation of BlockRenderer that produces semantic HTML5 output.
 *
 * This implementation:
 * - Converts SectionBlock nodes to `<section>` elements with `<h1>`-`<h6>` headings
 *   (ASG level 1 == `==` renders as `<h2>`)
 * - Converts LeafBlock paragraphs to `<p>`, listing/literal/stem to `<pre><code>`,
 *   pass to verbatim output, and verse to a `verseblock` `<pre>`
 * - Converts ParentBlock containers to their conventional structures
 *   (admonitionblock, exampleblock, sidebarblock, openblock, quoteblock)
 * - Converts ListBlock nodes to `<ul>`/`<ol>` (callout lists use `callout-list`
 *   styling) and DListBlock nodes to `<dl>`/`<dt>`/`<dd>`
 * - Applies metadata: `id` becomes the element id, roles become extra CSS
 *   classes, and `.Title` lines render as a block title `<div>`
 * - Renders processing-phase extension nodes (raw output, bibliography entries)
 *   and skips processing residue (comments, unresolved directives)
 *
 * @param builder The HtmlBuilder to use for constructing HTML
 * @param inlineRenderer The InlineRenderer to use for rendering inline content
 */
class DefaultBlockRenderer(
    private val builder: HtmlBuilder,
    private val inlineRenderer: InlineRenderer
) : BlockRenderer {

    override fun render(block: Block, context: RenderContext): String {
        return when (block) {
            is SectionBlock -> renderSection(block, context)
            is LeafBlock -> renderLeafBlock(block, context)
            is ParentBlock -> renderParentBlock(block, context)
            is ListBlock -> renderList(block, context)
            is DListBlock -> renderDList(block, context)
            is BreakBlock -> renderBreak(block)
            is BlockMacro -> renderBlockMacro(block, context)
            is DiscreteHeading -> renderDiscreteHeading(block, context)
            is TableBlock -> renderTable(block, context)
            is BibliographyEntryBlock -> renderBibliographyEntry(block)
            is RawBlock -> if (block.format == "html") block.content else ""
            // Comments never render; unresolved include/conditional directives
            // are processing residue and produce no output.
            is CommentBlock -> ""
            is IncludeBlock -> {
                context.logWarning("Unresolved include directive: ${block.path}")
                ""
            }
            is ConditionalBlock -> {
                context.logWarning("Unresolved conditional directive: ${block.condition}")
                ""
            }
            // A custom block macro no extension processor claimed: like the
            // unresolved directives above it produces no output, only a warning.
            is CustomBlockMacro -> {
                context.logWarning("Unclaimed block macro: ${block.name}")
                ""
            }
        }
    }

    // -----------------------------------------------------------------------
    // Sections and headings
    // -----------------------------------------------------------------------

    /**
     * Renders a section with heading and nested content.
     *
     * Sections are rendered as `<section>` elements containing a heading
     * (`<h1>` through `<h6>`) with a unique ID plus the nested blocks. The
     * explicit block id (`[#id]`) wins over the title-derived generated id.
     */
    private fun renderSection(section: SectionBlock, context: RenderContext): String {
        // ASG level 1 == `==`, which renders as <h2>.
        val level = (section.level + 1).coerceIn(1, 6)
        val titleText = headingText(section.title)
        val id = section.metadata?.id ?: context.generateId(titleText)
        val number = context.nextSectionNumber(section.level)

        // Register heading for TOC and hierarchy validation
        context.registerHeading(level, id, if (number != null) "$number $titleText" else titleText)

        val headingClasses = withRoles(context.theme.headingClasses(level), section.metadata)

        // Process attribute handlers
        val handlerAttrs = context.processAttributeHandlers(section)
        val headingAttrs = mutableMapOf("id" to id, "class" to headingClasses)
        headingAttrs.putAll(handlerAttrs)

        // Rendered before build {} — the shared builder is not re-entrant.
        val title = (number?.let { "$it " } ?: "") + renderInlineContent(section.title, context)
        val heading = builder.build {
            openTag("h$level", headingAttrs)
            text(title)
            closeTag("h$level")
        }

        val children = section.blocks.joinToString("\n") { render(it, context) }

        return builder.build {
            openTag("section", mapOf("id" to "$id-section"))
            text(heading)
            if (children.isNotEmpty()) {
                text("\n")
                text(children)
            }
            closeTag("section")
        }
    }

    /**
     * Renders a `[discrete]` heading: an `<h1>`-`<h6>` element styled like a
     * section title but without a `<section>` wrapper or TOC registration.
     */
    private fun renderDiscreteHeading(heading: DiscreteHeading, context: RenderContext): String {
        val level = (heading.level + 1).coerceIn(1, 6)
        val id = heading.metadata?.id ?: context.generateId(headingText(heading.title))
        val classes = withRoles("${context.theme.headingClasses(level)} discrete", heading.metadata)

        val title = renderInlineContent(heading.title, context)
        return builder.build {
            openTag("h$level", mapOf("id" to id, "class" to classes))
            text(title)
            closeTag("h$level")
        }
    }

    // -----------------------------------------------------------------------
    // Leaf blocks
    // -----------------------------------------------------------------------

    private fun renderLeafBlock(block: LeafBlock, context: RenderContext): String {
        val style = block.metadata?.positional?.firstOrNull()
        // A non-built-in style marks the block for extension processors; if no
        // processor claimed it, fall back to a visible listing-style rendering.
        if (style != null && style !in builtInBlockStyles) {
            return renderUnclaimedCustomBlock(block, style, context)
        }
        return when (block.name) {
            LeafBlockName.PARAGRAPH -> renderParagraph(block, context)
            LeafBlockName.LISTING,
            LeafBlockName.LITERAL,
            LeafBlockName.STEM -> renderVerbatim(block, style, context)
            LeafBlockName.PASS -> if (style in stemStyles) renderStemBlock(block, style, context) else plainText(block.inlines)
            LeafBlockName.VERSE -> renderVerse(block, context)
        }
    }

    /**
     * Renders a `[stem]` / `[asciimath]` / `[latexmath]` passthrough block as a
     * `stemblock` holding the formula source, tagged with the notation
     * (`[stem]` follows the document's `:stem:` attribute). Typesetting is left
     * to an extension plugin that claims the block.
     */
    private fun renderStemBlock(block: LeafBlock, style: String?, context: RenderContext): String {
        val latex = style == "latexmath" ||
            (style == "stem" && context.documentAttributes["stem"] in setOf("latexmath", "latex", "tex"))
        val notation = if (latex) "latexmath" else "asciimath"
        val formula = builder.escape(plainText(block.inlines))
        val title = renderBlockTitle(block.metadata, context)
        return "<div class=\"${withRoles("stemblock", block.metadata)}\">$title" +
            "<div class=\"content\"><pre data-notation=\"$notation\">$formula</pre></div></div>"
    }

    /**
     * Fallback rendering for a custom-style block no extension processor claimed:
     * a listing-style `<pre>` carrying the style name as a CSS class, so the
     * content stays visible instead of silently disappearing.
     */
    private fun renderUnclaimedCustomBlock(block: LeafBlock, style: String, context: RenderContext): String {
        val preClasses = "${context.theme.codeBlockClasses()} custom-block custom-block-$style"
        val escaped = builder.escape(plainText(block.inlines))
        return builder.build {
            openTag("pre", mapOf("class" to preClasses))
            openTag("code")
            text(escaped)
            closeTag("code")
            closeTag("pre")
        }
    }

    /**
     * Renders a paragraph as `<p>` element.
     *
     * Paragraphs contain inlines that are rendered recursively. Theme CSS
     * classes, roles, and the block id are applied for styling.
     */
    private fun renderParagraph(paragraph: LeafBlock, context: RenderContext): String {
        val classes = withRoles(context.theme.paragraphClasses(), paragraph.metadata)
        val content = renderInlineContent(paragraph.inlines, context)

        // Process attribute handlers
        val handlerAttrs = context.processAttributeHandlers(paragraph)
        val attrs = mutableMapOf("class" to classes)
        paragraph.metadata?.id?.let { attrs["id"] = it }
        attrs.putAll(handlerAttrs)

        return builder.build {
            openTag("p", attrs)
            text(content)
            closeTag("p")
        }
    }

    /**
     * Renders a verbatim block (listing/literal/stem) as a `<pre><code>` structure.
     *
     * The language for `[source,lang]` blocks becomes a `language-{lang}` class
     * for compatibility with syntax highlighting libraries. A source block with
     * `linenums` gets the class `linenums` on its `<pre>`, and `data-start` when
     * the `start` attribute is a number; numbering the lines is left to the
     * stylesheet or a highlighter. Content is rendered
     * through the inline renderer so text is escaped and callout markers keep
     * their styling.
     */
    private fun renderVerbatim(block: LeafBlock, style: String?, context: RenderContext): String {
        val language = if (style == "source") {
            block.metadata?.positional?.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: block.metadata?.named?.get("language")
        } else {
            null
        }
        val languageClass = language?.let { "language-$it" } ?: ""
        val preClasses = withRoles(context.theme.codeBlockClasses(), block.metadata)

        // `[source,lang,linenums]`, `[source%linenums,lang]` or `linenums` as a named attribute.
        val lineNumbers = style == "source" && block.metadata?.let {
            it.positional.getOrNull(2) == "linenums" || "linenums" in it.options || "linenums" in it.named
        } == true
        val preAttrs = mutableMapOf("class" to if (lineNumbers) "$preClasses linenums".trim() else preClasses)
        block.metadata?.id?.let { preAttrs["id"] = it }
        if (lineNumbers) {
            block.metadata?.named?.get("start")?.toIntOrNull()?.let { preAttrs["data-start"] = it.toString() }
        }

        val content = renderInlineContent(block.inlines, context)
        val title = renderBlockTitle(block.metadata, context)

        return builder.build {
            text(title)
            openTag("pre", preAttrs)
            openTag("code", mapOf("class" to languageClass))
            text(content)
            closeTag("code")
            closeTag("pre")
        }
    }

    /** Renders a verse block as a `verseblock` `<pre>` preserving line breaks. */
    private fun renderVerse(block: LeafBlock, context: RenderContext): String {
        val classes = withRoles("verseblock", block.metadata)
        val attrs = mutableMapOf("class" to classes)
        block.metadata?.id?.let { attrs["id"] = it }

        val content = renderInlineContent(block.inlines, context)
        val title = renderBlockTitle(block.metadata, context)

        return builder.build {
            text(title)
            openTag("pre", attrs)
            text(content)
            closeTag("pre")
        }
    }

    // -----------------------------------------------------------------------
    // Parent blocks
    // -----------------------------------------------------------------------

    private fun renderParentBlock(block: ParentBlock, context: RenderContext): String {
        return when (block.name) {
            ParentBlockName.ADMONITION -> renderAdmonition(block, context)
            ParentBlockName.QUOTE -> renderQuote(block, context)
            ParentBlockName.EXAMPLE -> renderContainer(block, "exampleblock", context)
            ParentBlockName.SIDEBAR -> renderContainer(block, "sidebarblock", context)
            ParentBlockName.OPEN -> renderContainer(block, "openblock", context)
        }
    }

    /**
     * Renders an admonition block (NOTE, TIP, WARNING, etc.) using the
     * conventional icon/content table structure.
     */
    private fun renderAdmonition(block: ParentBlock, context: RenderContext): String {
        val variant = (block.variant ?: "note").lowercase()
        val classes = withRoles("admonitionblock $variant", block.metadata)
        val idAttr = block.metadata?.id?.let { " id=\"${builder.escapeAttribute(it)}\"" } ?: ""
        val title = renderBlockTitle(block.metadata, context)
        val content = block.blocks.joinToString("\n") { render(it, context) }
        return """<div class="$classes"$idAttr>
<table>
<tr>
<td class="icon"><div class="title">${variant.uppercase()}</div></td>
<td class="content">${if (title.isEmpty()) "" else "$title\n"}$content</td>
</tr>
</table>
</div>"""
    }

    /** Renders a quote block as a `quoteblock` with attribution when present. */
    private fun renderQuote(block: ParentBlock, context: RenderContext): String {
        val classes = withRoles("quoteblock", block.metadata)
        val attrs = mutableMapOf("class" to classes)
        block.metadata?.id?.let { attrs["id"] = it }

        val title = renderBlockTitle(block.metadata, context)
        val children = block.blocks.joinToString("\n") { render(it, context) }
        // `[quote, author, source]` positional metadata supplies the attribution.
        val author = block.metadata?.positional?.getOrNull(1)
        val source = block.metadata?.positional?.getOrNull(2)
        val attribution = when {
            author != null && source != null ->
                "<div class=\"attribution\">&#8212; ${builder.escape(author)}, <cite>${builder.escape(source)}</cite></div>"
            author != null ->
                "<div class=\"attribution\">&#8212; ${builder.escape(author)}</div>"
            else -> null
        }
        val quoteClasses = context.theme.quoteClasses()

        return builder.build {
            openTag("div", attrs)
            text(title)
            openTag("blockquote", mapOf("class" to quoteClasses))
            text("\n")
            text(children)
            text("\n")
            closeTag("blockquote")
            attribution?.let {
                text("\n")
                text(it)
            }
            closeTag("div")
        }
    }

    /**
     * Renders a generic block container (example, sidebar, open) as a `<div>`
     * carrying the conventional block class, with an optional title and the
     * nested blocks wrapped in a content `<div>`.
     */
    private fun renderContainer(block: ParentBlock, blockClass: String, context: RenderContext): String {
        val classes = withRoles(blockClass, block.metadata)
        val attrs = mutableMapOf("class" to classes)
        block.metadata?.id?.let { attrs["id"] = it }

        val title = renderBlockTitle(block.metadata, context)
        val children = block.blocks.joinToString("\n") { render(it, context) }

        // [%collapsible] example blocks are disclosure widgets; %open starts expanded.
        val options = block.metadata?.options.orEmpty()
        if (block.name == ParentBlockName.EXAMPLE && "collapsible" in options) {
            val summary = block.metadata?.title?.let { renderInlineContent(it, context) } ?: "Details"
            val idAttr = block.metadata?.id?.let { " id=\"${builder.escapeAttribute(it)}\"" } ?: ""
            val roles = block.metadata?.roles.orEmpty()
            val classAttr = if (roles.isEmpty()) "" else " class=\"${builder.escapeAttribute(roles.joinToString(" "))}\""
            val open = if ("open" in options) " open" else ""
            return "<details$idAttr$classAttr$open>\n<summary class=\"title\">$summary</summary>\n" +
                "<div class=\"content\">\n$children\n</div>\n</details>"
        }

        return builder.build {
            openTag("div", attrs)
            text(title)
            openTag("div", mapOf("class" to "content"))
            text("\n")
            text(children)
            text("\n")
            closeTag("div")
            closeTag("div")
        }
    }

    // -----------------------------------------------------------------------
    // Lists
    // -----------------------------------------------------------------------

    /**
     * Renders a list as `<ul>` or `<ol>` element.
     *
     * Callout lists render as `<ol class="callout-list">` with the callout
     * number carried in a `data-callout` attribute (derived from the `<n>`
     * item marker).
     */
    private fun renderList(list: ListBlock, context: RenderContext): String {
        val tagName = when (list.variant) {
            ListVariant.UNORDERED -> "ul"
            ListVariant.ORDERED, ListVariant.CALLOUT -> "ol"
        }
        val classes = when (list.variant) {
            ListVariant.CALLOUT -> withRoles("callout-list", list.metadata)
            else -> withRoles(context.theme.listClasses(), list.metadata)
        }
        val attrs = mutableMapOf("class" to classes)
        list.metadata?.id?.let { attrs["id"] = it }

        // Items must be rendered BEFORE entering build {}: the shared builder
        // is not re-entrant, so nested build calls corrupt the outer buffer.
        val renderedItems = list.items.map { item ->
            val itemAttrs = if (list.variant == ListVariant.CALLOUT) {
                calloutNumber(item.marker)?.let { mapOf("data-callout" to it.toString()) } ?: emptyMap()
            } else {
                emptyMap()
            }
            val principal = renderInlineContent(item.principal, context)
            val nested = item.blocks.joinToString("\n") { render(it, context) }
            Triple(itemAttrs, principal, nested)
        }
        val title = renderBlockTitle(list.metadata, context)

        return builder.build {
            text(title)
            openTag(tagName, attrs)
            renderedItems.forEach { (itemAttrs, principal, nested) ->
                text("\n")
                openTag("li", itemAttrs)
                text(principal)
                if (nested.isNotEmpty()) {
                    text("\n")
                    text(nested)
                }
                closeTag("li")
            }
            text("\n")
            closeTag(tagName)
        }
    }

    /** Extracts the callout number from a `<n>` item marker. */
    private fun calloutNumber(marker: String): Int? =
        marker.filter { it.isDigit() }.toIntOrNull()

    /**
     * Renders a description list as `<dl>` with `<dt>` terms and `<dd>`
     * descriptions (principal text plus any nested blocks).
     */
    private fun renderDList(list: DListBlock, context: RenderContext): String {
        val classes = withRoles(context.theme.listClasses(), list.metadata)
        val attrs = mutableMapOf("class" to classes)
        list.metadata?.id?.let { attrs["id"] = it }

        // Rendered before build {} — the shared builder is not re-entrant.
        val renderedItems = list.items.map { item ->
            val terms = item.terms.map { renderInlineContent(it, context) }
            val principal = renderInlineContent(item.principal, context)
            val nested = item.blocks.joinToString("\n") { render(it, context) }
            Triple(terms, principal, nested)
        }
        val title = renderBlockTitle(list.metadata, context)

        return builder.build {
            text(title)
            openTag("dl", attrs)
            renderedItems.forEach { (terms, principal, nested) ->
                terms.forEach { term ->
                    text("\n")
                    openTag("dt")
                    text(term)
                    closeTag("dt")
                }
                text("\n")
                openTag("dd")
                text(principal)
                if (nested.isNotEmpty()) {
                    text("\n")
                    text(nested)
                }
                closeTag("dd")
            }
            text("\n")
            closeTag("dl")
        }
    }

    // -----------------------------------------------------------------------
    // Tables
    // -----------------------------------------------------------------------

    /**
     * Renders a table as `<table class="tableblock">` with a `<thead>` for the
     * header row (when present) and a `<tbody>` for the body rows. Non-default
     * column alignments become `halign-center`/`halign-right` cell classes;
     * column spans become `colspan` attributes.
     */
    private fun renderTable(table: TableBlock, context: RenderContext): String {
        val classes = withRoles("tableblock", table.metadata)
        val attrs = mutableMapOf("class" to classes)
        table.metadata?.id?.let { attrs["id"] = it }

        // Rendered before build {} — the shared builder is not re-entrant.
        val title = renderBlockTitle(table.metadata, context)
        val allRows = listOfNotNull(table.header) + table.rows + listOfNotNull(table.footer)
        val startColumns = cellStartColumns(allRows, table.columns.size)
        var rowIndex = 0
        fun renderRow(row: TableRow, section: String): List<RenderedCell> = row.cells.zip(startColumns[rowIndex++]) { cell, start ->
            val column = table.columns.getOrNull(start)
            val style = cell.style ?: column?.style ?: TableCellStyle.DEFAULT
            val content = renderInlineContent(cell.inlines, context)
            RenderedCell(
                tag = if (section == "thead" || style == TableCellStyle.HEADER) "th" else "td",
                attributes = cellAttributes(cell, column),
                content = when (style) {
                    TableCellStyle.STRONG -> "<strong>$content</strong>"
                    TableCellStyle.EMPHASIS -> "<em>$content</em>"
                    TableCellStyle.MONOSPACE -> "<code>$content</code>"
                    TableCellStyle.LITERAL -> "<pre>$content</pre>"
                    TableCellStyle.DEFAULT, TableCellStyle.HEADER, TableCellStyle.ASCIIDOC -> content
                },
            )
        }
        val header = table.header?.let { renderRow(it, "thead") }
        val body = table.rows.map { renderRow(it, "tbody") }
        val footer = table.footer?.let { renderRow(it, "tfoot") }

        // Column widths from `cols` only matter when they differ.
        val widths = table.columns.map { it.width }
        val colgroup = if (widths.size > 1 && widths.distinct().size > 1 && widths.all { it > 0 }) {
            val total = widths.sum().toDouble()
            widths.joinToString("", prefix = "\n<colgroup>", postfix = "</colgroup>") { width ->
                val percent = kotlin.math.round(width * 10000 / total) / 100
                val text = if (percent == percent.toLong().toDouble()) percent.toLong().toString() else percent.toString()
                "<col style=\"width: $text%\">"
            }
        } else {
            ""
        }

        return builder.build {
            text(title)
            openTag("table", attrs)
            text(colgroup)
            if (header != null) {
                text("\n")
                openTag("thead")
                text("\n")
                openTag("tr")
                header.forEach { cell ->
                    openTag(cell.tag, cell.attributes)
                    text(cell.content)
                    closeTag(cell.tag)
                }
                closeTag("tr")
                text("\n")
                closeTag("thead")
            }
            text("\n")
            openTag("tbody")
            body.forEach { cells ->
                text("\n")
                openTag("tr")
                cells.forEach { cell ->
                    openTag(cell.tag, cell.attributes)
                    text(cell.content)
                    closeTag(cell.tag)
                }
                closeTag("tr")
            }
            text("\n")
            closeTag("tbody")
            if (footer != null) {
                text("\n")
                openTag("tfoot")
                text("\n")
                openTag("tr")
                footer.forEach { cell ->
                    openTag(cell.tag, cell.attributes)
                    text(cell.content)
                    closeTag(cell.tag)
                }
                closeTag("tr")
                text("\n")
                closeTag("tfoot")
            }
            text("\n")
            closeTag("table")
        }
    }

    private class RenderedCell(val tag: String, val attributes: Map<String, String>, val content: String)

    /** The class/colspan/rowspan attributes of [cell]; its own alignment wins over the [column]'s. */
    private fun cellAttributes(cell: TableCell, column: TableColumn?): Map<String, String> {
        val attrs = mutableMapOf<String, String>()
        when (cell.alignment ?: column?.alignment ?: TableColumnAlignment.LEFT) {
            TableColumnAlignment.LEFT -> Unit
            TableColumnAlignment.CENTER -> attrs["class"] = "halign-center"
            TableColumnAlignment.RIGHT -> attrs["class"] = "halign-right"
        }
        if (cell.colSpan > 1) attrs["colspan"] = cell.colSpan.toString()
        if (cell.rowSpan > 1) attrs["rowspan"] = cell.rowSpan.toString()
        return attrs
    }

    /**
     * For each row, the column each of its cells starts in. That depends on
     * the column spans of the cells before it in the row and on cells
     * spanning down from the rows above, which cover columns without having
     * a cell there.
     */
    private fun cellStartColumns(rows: List<TableRow>, columnCount: Int): List<List<Int>> {
        val rowsStillCovered = IntArray(columnCount)
        return rows.map { row ->
            val covered = BooleanArray(columnCount) { rowsStillCovered[it] > 0 }
            for (c in 0 until columnCount) if (covered[c]) rowsStillCovered[c]--
            var column = 0
            row.cells.map { cell ->
                while (column < columnCount && covered[column]) column++
                val start = column
                for (c in start until minOf(start + cell.colSpan, columnCount)) rowsStillCovered[c] = cell.rowSpan - 1
                column += cell.colSpan
                start
            }
        }
    }

    // -----------------------------------------------------------------------
    // Breaks, block macros, bibliography
    // -----------------------------------------------------------------------

    /** A break with the id and the roles of its attribute lines, when it has any. */
    private fun renderBreak(block: BreakBlock): String {
        val id = block.metadata?.id?.let { " id=\"${builder.escapeAttribute(it)}\"" }.orEmpty()
        val roles = block.metadata?.roles.orEmpty()
        val classes = if (roles.isEmpty()) "" else " class=\"${builder.escapeAttribute(roles.joinToString(" "))}\""
        return when (block.variant) {
            BreakVariant.THEMATIC -> "<hr$id$classes/>"
            BreakVariant.PAGE -> "<div$id$classes style=\"page-break-after: always;\"></div>"
        }
    }

    private fun renderBlockMacro(block: BlockMacro, context: RenderContext): String {
        val target = block.target ?: ""
        return when (block.name) {
            BlockMacroName.IMAGE -> renderImageBlock(block, target, context)
            BlockMacroName.TOC -> TOC_PLACEHOLDER
            BlockMacroName.AUDIO -> {
                val src = builder.escapeAttribute(target)
                "<div class=\"audioblock\"><audio controls src=\"$src\"></audio></div>"
            }
            BlockMacroName.VIDEO -> renderVideoBlock(block, target, context)
        }
    }

    /**
     * Renders `video::target[...]`. A media file is played by a `<video>`
     * element. With a first positional attribute of `youtube` or `vimeo` the
     * target is a video id on that service; the core renders a plain link to
     * the video page (`list=` selects a YouTube playlist) and leaves embedding
     * a player to an extension plugin that claims the `video` macro.
     */
    private fun renderVideoBlock(block: BlockMacro, target: String, context: RenderContext): String {
        val metadata = block.metadata
        val title = renderBlockTitle(metadata, context)
        val classes = builder.escapeAttribute(withRoles("videoblock", metadata))
        val idAttr = metadata?.id?.let { " id=\"${builder.escapeAttribute(it)}\"" } ?: ""
        val videoId = target.takeIf { videoIdRegex.matches(it) }.orEmpty()
        val pageUrl = when (metadata?.positional?.firstOrNull()) {
            "youtube" -> {
                val list = metadata.named["list"]?.takeIf { videoIdRegex.matches(it) }?.let { "&amp;list=$it" } ?: ""
                "https://www.youtube.com/watch?v=$videoId$list"
            }
            "vimeo" -> "https://vimeo.com/$videoId"
            else -> null
        }
        val content = if (pageUrl != null) {
            "<a href=\"$pageUrl\">$pageUrl</a>"
        } else {
            val size = listOfNotNull(
                metadata?.named?.get("width")?.toIntOrNull()?.let { " width=\"$it\"" },
                metadata?.named?.get("height")?.toIntOrNull()?.let { " height=\"$it\"" },
            ).joinToString("")
            "<video$size controls src=\"${builder.escapeAttribute(target)}\"></video>"
        }
        return "<div class=\"$classes\"$idAttr>$title<div class=\"content\">$content</div></div>"
    }

    private val videoIdRegex = Regex("[A-Za-z0-9_-]+")
    private val stemStyles = setOf("stem", "asciimath", "latexmath")

    /**
     * Renders an `image::target[alt]` block macro as an `imageblock` `<div>`
     * holding the `<img>`; the alt text comes from the first positional
     * attribute.
     */
    private fun renderImageBlock(block: BlockMacro, target: String, context: RenderContext): String {
        val classes = withRoles("imageblock", block.metadata)
        val attrs = mutableMapOf("class" to classes)
        block.metadata?.id?.let { attrs["id"] = it }

        val escapedSrc = builder.escapeAttribute(target)
        val escapedAlt = builder.escapeAttribute(block.metadata?.positional?.firstOrNull() ?: "")
        val title = renderBlockTitle(block.metadata, context)

        return builder.build {
            openTag("div", attrs)
            text("<img src=\"$escapedSrc\" alt=\"$escapedAlt\">")
            text(title)
            closeTag("div")
        }
    }

    /** Renders a bibliography entry as a labeled `<div>` matching its citations. */
    private fun renderBibliographyEntry(block: BibliographyEntryBlock): String {
        return """<div class="bibliography-entry" id="${block.id}">
<span class="bibliography-label">[${block.id}]</span>
<span class="bibliography-text">${builder.escape(block.citation)}</span>
</div>"""
    }

    // -----------------------------------------------------------------------
    // Shared helpers
    // -----------------------------------------------------------------------

    /** Base CSS classes plus the metadata roles as extra classes. */
    private fun withRoles(base: String, metadata: BlockMetadata?): String {
        val roles = metadata?.roles.orEmpty()
        return if (roles.isEmpty()) base else "$base ${roles.joinToString(" ")}"
    }

    /** The `.Title` line of a block as a title `<div>`, or an empty string. */
    private fun renderBlockTitle(metadata: BlockMetadata?, context: RenderContext): String {
        val title = metadata?.title ?: return ""
        return "<div class=\"title\">${renderInlineContent(title, context)}</div>"
    }

    /** Renders a list of inlines recursively. */
    private fun renderInlineContent(content: List<Inline>, context: RenderContext): String {
        return content.joinToString("") { inlineRenderer.render(it, context) }
    }
}
