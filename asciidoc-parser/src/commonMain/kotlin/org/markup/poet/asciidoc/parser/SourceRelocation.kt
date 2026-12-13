package org.markup.poet.asciidoc.parser

import org.markup.poet.asciidoc.asg.AsgDocument
import org.markup.poet.asciidoc.asg.BibliographyEntryBlock
import org.markup.poet.asciidoc.asg.Block
import org.markup.poet.asciidoc.asg.BlockMacro
import org.markup.poet.asciidoc.asg.BlockMetadata
import org.markup.poet.asciidoc.asg.BreakBlock
import org.markup.poet.asciidoc.asg.CommentBlock
import org.markup.poet.asciidoc.asg.ConditionalBlock
import org.markup.poet.asciidoc.asg.CustomBlockMacro
import org.markup.poet.asciidoc.asg.DListBlock
import org.markup.poet.asciidoc.asg.DListItem
import org.markup.poet.asciidoc.asg.DiscreteHeading
import org.markup.poet.asciidoc.asg.Header
import org.markup.poet.asciidoc.asg.IncludeBlock
import org.markup.poet.asciidoc.asg.Inline
import org.markup.poet.asciidoc.asg.InlineAttributeRef
import org.markup.poet.asciidoc.asg.InlineCallout
import org.markup.poet.asciidoc.asg.InlineCitation
import org.markup.poet.asciidoc.asg.InlineFootnote
import org.markup.poet.asciidoc.asg.InlineMacro
import org.markup.poet.asciidoc.asg.InlineRaw
import org.markup.poet.asciidoc.asg.InlineRef
import org.markup.poet.asciidoc.asg.InlineReplacement
import org.markup.poet.asciidoc.asg.InlineSpan
import org.markup.poet.asciidoc.asg.InlineText
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.ListBlock
import org.markup.poet.asciidoc.asg.ListItem
import org.markup.poet.asciidoc.asg.Location
import org.markup.poet.asciidoc.asg.ParentBlock
import org.markup.poet.asciidoc.asg.Position
import org.markup.poet.asciidoc.asg.RawBlock
import org.markup.poet.asciidoc.asg.SectionBlock
import org.markup.poet.asciidoc.asg.TableBlock
import org.markup.poet.asciidoc.asg.TableCell
import org.markup.poet.asciidoc.asg.TableRow
import org.markup.poet.asciidoc.preprocessor.PreprocessedLine

/**
 * Moves every location in a document from a line of the preprocessed text to the place the
 * line comes from: its line number in its own file, and the file if it is an included one.
 *
 * The parser reads the preprocessor's output as one text, so it counts lines of that text.
 * [lines] says where each of them comes from; [rootPath] is the path of the document itself.
 */
internal class SourceRelocation(private val lines: List<PreprocessedLine>, private val rootPath: String) {
    /** True when every line is where the parser counted it, so there is nothing to move. */
    private val identity: Boolean = lines.withIndex().all { (index, line) ->
        line.path == rootPath && line.line == index + 1 && line.columnOffset == 0
    }

    private val files = HashMap<String, List<String>>()

    fun relocate(document: AsgDocument): AsgDocument =
        if (identity) {
            document
        } else {
            document.copy(
                header = document.header?.let(::header),
                blocks = blocks(document.blocks),
                location = location(document.location),
            )
        }

    private fun position(position: Position): Position {
        val source = lines.getOrNull(position.line - 1) ?: return position
        return Position(
            line = source.line,
            // Column 0 marks an empty line; it has no column to move.
            col = if (position.col > 0) position.col + source.columnOffset else position.col,
            file = if (source.path == rootPath) null else files.getOrPut(source.path) { listOf(source.path) },
        )
    }

    private fun location(location: Location?): Location? =
        location?.let { Location(position(it.start), position(it.end)) }

    private fun header(header: Header): Header =
        header.copy(title = inlines(header.title), location = location(header.location))

    private fun metadata(metadata: BlockMetadata?): BlockMetadata? =
        metadata?.copy(title = metadata.title?.let(::inlines), location = location(metadata.location))

    private fun blocks(blocks: List<Block>): List<Block> = blocks.map(::block)

    private fun block(block: Block): Block = when (block) {
        is LeafBlock -> block.copy(inlines = inlines(block.inlines), metadata = metadata(block.metadata), location = location(block.location))
        is ParentBlock -> block.copy(blocks = blocks(block.blocks), metadata = metadata(block.metadata), location = location(block.location))
        is SectionBlock -> block.copy(
            title = inlines(block.title),
            blocks = blocks(block.blocks),
            metadata = metadata(block.metadata),
            location = location(block.location),
        )
        is ListBlock -> block.copy(items = block.items.map(::listItem), metadata = metadata(block.metadata), location = location(block.location))
        is DListBlock -> block.copy(items = block.items.map(::dlistItem), metadata = metadata(block.metadata), location = location(block.location))
        is BreakBlock -> block.copy(metadata = metadata(block.metadata), location = location(block.location))
        is BlockMacro -> block.copy(metadata = metadata(block.metadata), location = location(block.location))
        is CustomBlockMacro -> block.copy(metadata = metadata(block.metadata), location = location(block.location))
        is DiscreteHeading -> block.copy(title = inlines(block.title), metadata = metadata(block.metadata), location = location(block.location))
        is TableBlock -> block.copy(
            header = block.header?.let(::row),
            rows = block.rows.map(::row),
            footer = block.footer?.let(::row),
            metadata = metadata(block.metadata),
            location = location(block.location),
        )
        is ConditionalBlock -> block.copy(
            blocks = blocks(block.blocks),
            elseBlocks = blocks(block.elseBlocks),
            location = location(block.location),
        )
        is CommentBlock -> block.copy(location = location(block.location))
        is IncludeBlock -> block.copy(location = location(block.location))
        is BibliographyEntryBlock -> block.copy(location = location(block.location))
        is RawBlock -> block.copy(location = location(block.location))
    }

    private fun listItem(item: ListItem): ListItem =
        item.copy(principal = inlines(item.principal), blocks = blocks(item.blocks), location = location(item.location))

    private fun dlistItem(item: DListItem): DListItem = item.copy(
        terms = item.terms.map(::inlines),
        principal = inlines(item.principal),
        blocks = blocks(item.blocks),
        location = location(item.location),
    )

    private fun row(row: TableRow): TableRow = row.copy(cells = row.cells.map(::cell), location = location(row.location))

    private fun cell(cell: TableCell): TableCell = cell.copy(inlines = inlines(cell.inlines), location = location(cell.location))

    private fun inlines(inlines: List<Inline>): List<Inline> = inlines.map(::inline)

    private fun inline(inline: Inline): Inline = when (inline) {
        is InlineText -> inline.copy(location = location(inline.location))
        is InlineSpan -> inline.copy(inlines = inlines(inline.inlines), location = location(inline.location))
        is InlineRef -> inline.copy(inlines = inlines(inline.inlines), location = location(inline.location))
        is InlineMacro -> inline.copy(location = location(inline.location))
        is InlineAttributeRef -> inline.copy(location = location(inline.location))
        is InlineReplacement -> inline.copy(location = location(inline.location))
        is InlineCallout -> inline.copy(location = location(inline.location))
        is InlineFootnote -> inline.copy(inlines = inlines(inline.inlines), location = location(inline.location))
        is InlineCitation -> inline.copy(location = location(inline.location))
        is InlineRaw -> inline.copy(location = location(inline.location))
    }
}
