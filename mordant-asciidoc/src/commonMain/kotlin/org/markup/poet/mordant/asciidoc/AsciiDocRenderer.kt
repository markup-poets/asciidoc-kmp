package org.markup.poet.mordant.asciidoc

import com.github.ajalt.mordant.rendering.BorderType.Companion.ASCII_DOUBLE_SECTION_SEPARATOR
import com.github.ajalt.mordant.rendering.BorderType.Companion.SQUARE_DOUBLE_SECTION_SEPARATOR
import com.github.ajalt.mordant.rendering.TextAlign
import com.github.ajalt.mordant.rendering.TextStyle
import com.github.ajalt.mordant.rendering.TextStyles
import com.github.ajalt.mordant.rendering.Theme
import com.github.ajalt.mordant.rendering.Whitespace
import com.github.ajalt.mordant.rendering.Widget
import com.github.ajalt.mordant.table.SectionBuilder
import com.github.ajalt.mordant.table.grid
import com.github.ajalt.mordant.table.horizontalLayout
import com.github.ajalt.mordant.table.table
import com.github.ajalt.mordant.table.verticalLayout
import com.github.ajalt.mordant.widgets.HorizontalRule
import com.github.ajalt.mordant.widgets.OrderedList
import com.github.ajalt.mordant.widgets.Panel
import com.github.ajalt.mordant.widgets.Text
import com.github.ajalt.mordant.widgets.UnorderedList
import com.github.ajalt.mordant.widgets.withPadding
import org.markup.poet.asciidoc.asg.*
import org.markup.poet.asciidoc.parser.DefaultAsciidocParser

private const val NEL = "\u0085"
private val ADMONITIONS = setOf("NOTE", "TIP", "IMPORTANT", "WARNING", "CAUTION")
private val VERBATIM_STYLES = setOf("source", "listing", "literal")

internal class AsciiDocRenderer(
    input: String,
    private val theme: Theme,
    private val hyperlinks: Boolean,
) {
    // The parser treats `\r` as part of the line content
    private val input = input.replace("\r", "")

    // A trailing ` +` is a hard line break. The parser leaves it in the text.
    private val hardBreakRegex = Regex(""" \+\n""")
    private val checkboxRegex = Regex("""^\[([ xX*])\] """)

    /** Title of each section and discrete heading by its id, for cross references without text. */
    private var sectionTitles: Map<String, String> = emptyMap()

    private fun sectionTitles(document: AsgDocument): Map<String, String> {
        val ids = SectionIdGenerator.forDocument(document.attributes, document.unsetAttributes)
        val titles = mutableMapOf<String, String>()
        fun add(declared: String?, title: List<Inline>) {
            val text = plainText(title)
            val id = declared?.also { ids?.reserve(it) } ?: ids?.next(text) ?: return
            if (id !in titles) titles[id] = text
        }

        fun visit(blocks: List<Block>) {
            for (block in blocks) when (block) {
                is SectionBlock -> {
                    add(block.metadata?.id, block.title)
                    visit(block.blocks)
                }

                is DiscreteHeading -> add(block.metadata?.id, block.title)
                is ParentBlock -> visit(block.blocks)
                else -> Unit
            }
        }
        visit(document.blocks)
        return titles
    }

    fun render(): Widget {
        val document = DefaultAsciidocParser().parse(input).document
        sectionTitles = sectionTitles(document)
        val title = document.header?.title?.takeIf { it.isNotEmpty() }?.let { heading(0, it) }
        return blocks(document.blocks, first = title)
    }

    // Blocks

    private fun blocks(blocks: List<Block>, first: Widget? = null, spacing: Int = 1): Widget {
        val widgets = listOfNotNull(first) + blocks.mapNotNull { block(it) }
        return verticalLayout {
            this.spacing = spacing
            widgets.forEach { cell(it) }
        }
    }

    /** Render a block, or return `null` if the block doesn't produce any output */
    private fun block(block: Block): Widget? {
        val metadata = metadataOf(block)
        val widget = when (block) {
            is SectionBlock -> blocks(block.blocks, first = heading(block.level, block.title))
            is DiscreteHeading -> heading(block.level, block.title)
            is LeafBlock -> leaf(block)
            is ParentBlock -> parent(block)
            is ListBlock -> list(block)
            is DListBlock -> descriptionList(block)
            is TableBlock -> table(block)
            is BreakBlock -> when (block.variant) {
                BreakVariant.THEMATIC -> HorizontalRule()
                BreakVariant.PAGE -> null
            }

            is BlockMacro -> blockMacro(block)
            is CustomBlockMacro -> muted("${block.name}::${block.target.orEmpty()}[]")
            is IncludeBlock -> muted("include::${block.path}[]")
            is ConditionalBlock -> blocks(block.blocks)
            is BibliographyEntryBlock -> Text("[${block.id}] ${block.citation}")
            is CommentBlock -> null
            // Raw blocks contain pre-rendered output for another format, like html
            is RawBlock -> null
        } ?: return null

        val title = metadata?.title?.takeIf { it.isNotEmpty() }
        // Panels show the title in their border
        if (title == null || widget is Panel) return widget
        return verticalLayout {
            cell(blockTitle(title))
            cell(widget)
        }
    }

    private fun blockTitle(title: List<Inline>): Widget {
        return Text(AsciiDocStyles.style(theme, AsciiDocStyles.BLOCK_TITLE)(inlines(title)))
    }

    private fun heading(level: Int, title: List<Inline>): Widget {
        // The document title and level 0 sections are h1, `==` is h2, and so on
        val n = (level + 1).coerceIn(1, 6)
        val style = theme.style("markdown.h$n")
        return HorizontalRule(
            Text(style(inlines(title)), whitespace = Whitespace.NORMAL),
            ruleCharacter = theme.string("markdown.h$n.rule"),
            ruleStyle = TextStyle(style.color, style.bgColor)
        )
    }

    private fun leaf(block: LeafBlock): Widget {
        val style = block.metadata?.positional?.firstOrNull()
        return when (block.name) {
            LeafBlockName.PARAGRAPH -> when {
                // `[NOTE]` on a paragraph is the same as `NOTE: ` at the start of the paragraph
                style in ADMONITIONS -> admonition(style!!, paragraph(block.inlines))
                style in VERBATIM_STYLES -> verbatim(block)
                style == "verse" -> BlockQuote(preformatted(block.inlines))
                style == "quote" -> quote(paragraph(block.inlines), block.metadata)
                else -> paragraph(block.inlines)
            }

            LeafBlockName.VERSE -> BlockQuote(preformatted(block.inlines))
            LeafBlockName.LISTING,
            LeafBlockName.LITERAL,
            LeafBlockName.PASS,
            LeafBlockName.STEM,
                -> verbatim(block)
        }
    }

    private fun paragraph(inlines: List<Inline>): Widget {
        return Text(inlines(inlines), whitespace = Whitespace.NORMAL)
    }

    private fun preformatted(inlines: List<Inline>): Widget {
        return Text(inlines(inlines, hardBreaks = false), whitespace = Whitespace.PRE_WRAP)
    }

    private fun verbatim(block: LeafBlock): Widget {
        val content = Text(
            theme.style("markdown.code.block")(plainText(block.inlines)),
            whitespace = Whitespace.PRE_WRAP
        )
        if (!theme.flag("markdown.code.block.border")) return content

        val positional = block.metadata?.positional.orEmpty()
        val language = positional.getOrNull(1)?.takeIf { positional[0] == "source" && it.isNotEmpty() }
            ?: block.metadata?.named?.get("language")
        val title = block.metadata?.title?.takeIf { it.isNotEmpty() }?.let { blockTitle(it) }
        return Panel(
            content,
            title = title ?: language?.takeIf { it.isNotBlank() }?.let { muted(it) },
            titleAlign = TextAlign.LEFT,
        )
    }

    private fun parent(block: ParentBlock): Widget {
        val style = block.metadata?.positional?.firstOrNull()
        val content = when {
            // The parser doesn't create verse leaf blocks; verses are quotes with a style
            block.name == ParentBlockName.QUOTE && style == "verse" -> verse(block.blocks)
            else -> blocks(block.blocks)
        }
        return when (block.name) {
            ParentBlockName.ADMONITION -> admonition(block.variant.orEmpty(), content)
            ParentBlockName.QUOTE -> quote(content, block.metadata)
            ParentBlockName.OPEN -> content
            ParentBlockName.EXAMPLE,
            ParentBlockName.SIDEBAR,
                -> Panel(
                content,
                title = block.metadata?.title?.takeIf { it.isNotEmpty() }?.let { blockTitle(it) },
                titleAlign = TextAlign.LEFT,
            )
        }
    }

    private fun verse(blocks: List<Block>): Widget {
        val widgets = blocks.mapNotNull {
            if (it is LeafBlock && it.name == LeafBlockName.PARAGRAPH) preformatted(it.inlines)
            else block(it)
        }
        return verticalLayout {
            spacing = 1
            widgets.forEach { cell(it) }
        }
    }

    private fun admonition(variant: String, content: Widget): Widget {
        val name = variant.uppercase().ifEmpty { "NOTE" }
        val style = AsciiDocStyles.style(theme, "asciidoc.admonition.${name.lowercase()}")
        return horizontalLayout {
            cell(Text(style(name)))
            cell(content)
        }
    }

    private fun quote(content: Widget, metadata: BlockMetadata?): Widget {
        // [quote, attribution, citation title]
        val attribution = metadata?.positional.orEmpty().drop(1)
            .filter { it.isNotBlank() }
            .joinToString(", ")
        if (attribution.isEmpty()) return BlockQuote(content)
        return BlockQuote(verticalLayout {
            cell(content)
            cell(Text("— $attribution"))
        })
    }

    private fun list(block: ListBlock): Widget {
        return when (block.variant) {
            ListVariant.UNORDERED -> UnorderedList(block.items.map { checklistItem(it) })
            ListVariant.ORDERED -> OrderedList(block.items.map { listItem(it.principal, it.blocks) })
            ListVariant.CALLOUT -> grid {
                block.items.forEachIndexed { i, item ->
                    row {
                        cell(Text("<${i + 1}>"))
                        cell(listItem(item.principal, item.blocks))
                    }
                }
            }
        }
    }

    private fun listItem(principal: List<Inline>, children: List<Block>): Widget {
        val text = paragraph(principal)
        if (children.isEmpty()) return text
        return blocks(children, first = text, spacing = 0)
    }

    private fun checklistItem(item: ListItem): Widget {
        // The parser doesn't recognize checklists, so the box is still part of the item text
        val first = item.principal.firstOrNull() as? InlineText
        val match = first?.let { checkboxRegex.find(it.value) }
            ?: return listItem(item.principal, item.blocks)
        val rest = listOf(first.copy(value = first.value.substring(match.value.length))) +
                item.principal.drop(1)
        val box = when {
            match.groupValues[1].isBlank() -> theme.string("markdown.task.unchecked")
            else -> theme.string("markdown.task.checked")
        }
        return horizontalLayout {
            cell(box)
            cell(listItem(rest, item.blocks))
        }
    }

    private fun descriptionList(block: DListBlock): Widget {
        return verticalLayout {
            for (item in block.items) {
                for (term in item.terms) {
                    cell(Text(theme.style("markdown.strong")(inlines(term))))
                }
                if (item.principal.isNotEmpty() || item.blocks.isNotEmpty()) {
                    cell(listItem(item.principal, item.blocks).withPadding { left = 4 })
                }
            }
        }
    }

    private fun table(block: TableBlock): Widget = table {
        borderType = when {
            theme.flag("markdown.table.ascii") -> ASCII_DOUBLE_SECTION_SEPARATOR
            else -> SQUARE_DOUBLE_SECTION_SEPARATOR
        }
        block.columns.forEachIndexed { i, column ->
            column(i) {
                align = textAlign(column.alignment)
            }
        }
        block.header?.let {
            header {
                style = theme.style("markdown.table.header")
                tableRow(it)
            }
        }
        body {
            style = theme.style("markdown.table.body")
            block.rows.forEach { tableRow(it) }
        }
        block.footer?.let {
            footer {
                style = theme.style("markdown.table.header")
                tableRow(it)
            }
        }
    }

    private fun SectionBuilder.tableRow(row: TableRow) = row {
        for (cell in row.cells) {
            cell(tableCell(cell)) {
                columnSpan = cell.colSpan
                rowSpan = cell.rowSpan
                // A cell without its own alignment uses the alignment of its column
                cell.alignment?.let { align = textAlign(it) }
                if (cell.style == TableCellStyle.HEADER) {
                    style = theme.style("markdown.table.header")
                }
            }
        }
    }

    private fun tableCell(cell: TableCell): Widget {
        val text = when (cell.style) {
            TableCellStyle.STRONG -> theme.style("markdown.strong")(inlines(cell.inlines))
            TableCellStyle.EMPHASIS -> theme.style("markdown.emph")(inlines(cell.inlines))
            TableCellStyle.MONOSPACE -> theme.style("markdown.code.span")(inlines(cell.inlines))
            TableCellStyle.LITERAL -> return Text(
                theme.style("markdown.code.span")(plainText(cell.inlines)),
                whitespace = Whitespace.PRE_WRAP
            )
            // The parser doesn't parse blocks in AsciiDoc cells yet
            TableCellStyle.ASCIIDOC, TableCellStyle.HEADER, TableCellStyle.DEFAULT, null,
                -> inlines(cell.inlines)
        }
        return Text(text, whitespace = Whitespace.NORMAL)
    }

    private fun textAlign(alignment: TableColumnAlignment): TextAlign = when (alignment) {
        TableColumnAlignment.LEFT -> TextAlign.LEFT
        TableColumnAlignment.CENTER -> TextAlign.CENTER
        TableColumnAlignment.RIGHT -> TextAlign.RIGHT
    }

    private fun blockMacro(block: BlockMacro): Widget? {
        val target = block.target.orEmpty()
        return when (block.name) {
            BlockMacroName.IMAGE -> {
                val alt = block.metadata?.positional?.firstOrNull()?.takeIf { it.isNotBlank() }
                Text(image(alt ?: target))
            }

            BlockMacroName.AUDIO, BlockMacroName.VIDEO -> muted("${block.name.asgName}: $target")
            // The parser doesn't generate ids for sections, so there's nothing to link to
            BlockMacroName.TOC -> null
        }
    }

    private fun muted(text: String): Widget = Text(theme.muted(text))

    // Inlines

    private fun inlines(inlines: List<Inline>, hardBreaks: Boolean = true): String {
        return inlines.joinToString("") { inline(it, hardBreaks) }
    }

    private fun inline(inline: Inline, hardBreaks: Boolean): String {
        return when (inline) {
            is InlineText -> when {
                hardBreaks -> inline.value.replace(hardBreakRegex, NEL)
                else -> inline.value
            }

            is InlineSpan -> {
                val content = inlines(inline.inlines, hardBreaks)
                when (inline.variant) {
                    SpanVariant.STRONG -> theme.style("markdown.strong")(content)
                    SpanVariant.EMPHASIS -> theme.style("markdown.emph")(content)
                    SpanVariant.CODE -> theme.style("markdown.code.span")(content)
                    SpanVariant.MARK -> AsciiDocStyles.style(theme, AsciiDocStyles.MARK)(content)
                    // There's no portable way to render these in a terminal
                    SpanVariant.SUBSCRIPT, SpanVariant.SUPERSCRIPT -> content
                }
            }

            is InlineRef -> when (inline.variant) {
                RefVariant.LINK -> link(
                    inlines(inline.inlines, hardBreaks),
                    inline.target,
                    // Bare URLs have the URL as their text
                    showTarget = plainText(inline.inlines).let { it.isNotBlank() && it != inline.target }
                )
                RefVariant.XREF -> xref(inlines(inline.inlines, hardBreaks), inline.target)
            }

            is InlineMacro -> macro(inline)
            is InlineFootnote -> theme.muted("[${inlines(inline.inlines, hardBreaks)}]")
            is InlineAttributeRef -> "{${inline.name}}"
            is InlineCallout -> "<${inline.number}>"
            is InlineCitation -> "[${inline.citationId}]"
            // A passthrough from the source is shown as written; other raw inlines
            // contain pre-rendered output for another format, like html
            is InlineRaw -> if (inline.format == InlineRaw.PASSTHROUGH) inline.content else ""
        }
    }

    private fun link(text: String, target: String, showTarget: Boolean): String {
        val linkText = theme.style("markdown.link.text")
        val content = if (showTarget) TextStyles.reset(text) else target
        return when {
            hyperlinks && target.isNotBlank() -> (linkText + TextStyle(hyperlink = target))(content)
            showTarget -> linkText(content) + theme.style("markdown.link.destination")("($target)")
            else -> linkText(content)
        }
    }

    private fun xref(text: String, target: String): String {
        val id = target.removePrefix("#")
        return theme.style("markdown.link.text")(text.ifBlank { sectionTitles[id] ?: id })
    }

    /** The parser doesn't have nodes for the built-in macros, so they're matched by name. */
    private fun macro(macro: InlineMacro): String {
        // The parser splits the attribute list on commas
        val text = macro.positional.joinToString(",")
        return when (macro.name) {
            "footnote" -> theme.muted("[${macro.positional.joinToString(", ")}]")
            "kbd", "btn" -> theme.style("markdown.code.span")(text)
            "menu" -> theme.style("markdown.code.span")(
                (listOf(macro.target) + macro.positional.flatMap { it.split(">") })
                    .map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" › ")
            )

            "image" -> image(macro.positional.firstOrNull()?.takeIf { it.isNotBlank() }
                ?: macro.target)

            "xref" -> xref(text, macro.target)
            "anchor" -> ""
            "pass", "stem", "latexmath", "asciimath" -> text
            else -> "${macro.name}:${macro.target}[$text]"
        }
    }

    private fun image(alt: String): String {
        return "🖼️ ${theme.style("markdown.img.alt-text")(alt)}"
    }
}
