package org.markup.poet.asciidoc.asg

/**
 * ASG extension nodes for the post-parse processing phase.
 *
 * None of these are part of the official AsciiDoc ASG schema (`asg/schema.json`).
 * The parser core ([org.markup.poet.asciidoc.parser.asg.BlockTreeParser]) emits
 * [IncludeBlock], [ConditionalBlock], [CustomBlockMacro], and the table nodes for
 * the corresponding source constructs; the rest are injected and consumed by the
 * document-processing layer (callouts, bibliography, footnotes) and by extension
 * plugins that splice pre-rendered output into the tree. The TCK serialization
 * path (`AsgDocumentJsonSerializer`) never encounters any of them (no TCK
 * fixture contains these constructs; it fails loudly if one ever does).
 */

// ---------------------------------------------------------------------------
// Blocks
// ---------------------------------------------------------------------------

/** A comment block (`////` delimited or `//` line run), preserved for round-tripping. */
data class CommentBlock(
    val text: String,
    override val location: Location? = null,
) : Block

/** An unresolved `include::path[]` directive, replaced by [IncludeBlock] resolution. */
data class IncludeBlock(
    val path: String,
    val lineRange: IntRange? = null,
    val attributes: Map<String, String> = emptyMap(),
    override val location: Location? = null,
) : Block

enum class ConditionalVariant { IFDEF, IFNDEF, IFEVAL }

/** An unresolved `ifdef::`/`ifndef::`/`ifeval::` region. */
data class ConditionalBlock(
    val variant: ConditionalVariant,
    val condition: String,
    val blocks: List<Block>,
    val elseBlocks: List<Block> = emptyList(),
    override val location: Location? = null,
) : Block

/**
 * A block macro `name::target[attrs]` whose name is not one of the built-in
 * [BlockMacroName]s (and not a processing directive). Unlike the other nodes
 * in this file it IS emitted by the parser core — the official schema has no
 * generic block-macro node, so it exists as an extension seam: WASM plugins
 * claim it by name (`blockMacro` capability); unclaimed macros render as
 * nothing plus a warning.
 */
data class CustomBlockMacro(
    val name: String,
    val target: String?,
    val metadata: BlockMetadata? = null,
    override val location: Location? = null,
) : Block

// ---------------------------------------------------------------------------
// Tables (extension)
// ---------------------------------------------------------------------------

/** Horizontal cell alignment from a `cols` spec (`<` / `^` / `>`). */
enum class TableColumnAlignment(val asgName: String) {
    LEFT("left"),
    CENTER("center"),
    RIGHT("right"),
}

/** Content style of a cell, from the style letter of a cell spec (`a|`) or a `cols` item (`1a`). */
enum class TableCellStyle(val asgName: String, val letter: Char) {
    DEFAULT("default", 'd'),
    ASCIIDOC("asciidoc", 'a'),
    EMPHASIS("emphasis", 'e'),
    HEADER("header", 'h'),
    LITERAL("literal", 'l'),
    MONOSPACE("monospace", 'm'),
    STRONG("strong", 's'),
}

/** One column definition from the `cols` attribute (alignment, relative width, cell style). */
data class TableColumn(
    val alignment: TableColumnAlignment = TableColumnAlignment.LEFT,
    val width: Int = 1,
    val style: TableCellStyle = TableCellStyle.DEFAULT,
)

/**
 * One table cell. [colSpan] and [rowSpan] come from a `N+|` / `.N+|` /
 * `N.M+|` cell spec. [alignment] and [style] are set only when the cell spec
 * names them; null means the cell takes them from its column.
 */
data class TableCell(
    val inlines: List<Inline>,
    val colSpan: Int = 1,
    val rowSpan: Int = 1,
    override val location: Location? = null,
    val alignment: TableColumnAlignment? = null,
    val style: TableCellStyle? = null,
) : AsgNode

/** One table row (a full set of cells covering the table's columns). */
data class TableRow(
    val cells: List<TableCell>,
    override val location: Location? = null,
) : AsgNode

/**
 * A `|===` delimited table. Like [CustomBlockMacro] this IS emitted by the
 * parser core, but the official ASG schema (`asg/schema.json` draft-01) defines
 * no table node — its block union stops at list/dlist/discreteHeading/break/
 * blockMacro/leafBlock/parentBlock — so it lives here as an extension node and
 * the TCK serializer refuses it until the spec pins a shape down.
 *
 * [columns] comes from the `cols` attribute when present, otherwise it is
 * derived from the first row (all LEFT, width 1). [header] is set for an
 * explicit `%header`/`options="header"` table or the implicit form (first row
 * on the delimiter-adjacent line followed by a blank line). [footer] is the
 * last row of a `%footer`/`options="footer"` table; it is not part of [rows].
 * A row holds only the cells that start in it: columns covered by a cell
 * spanning down from a row above have no cell in the rows below.
 */
data class TableBlock(
    val columns: List<TableColumn>,
    val header: TableRow? = null,
    val rows: List<TableRow>,
    val metadata: BlockMetadata? = null,
    override val location: Location? = null,
    val footer: TableRow? = null,
) : Block

/** A `[[[id]]]` bibliography entry collected by the bibliography manager. */
data class BibliographyEntryBlock(
    val id: String,
    val citation: String,
    val entryMetadata: Map<String, String> = emptyMap(),
    override val location: Location? = null,
) : Block

/**
 * Raw pre-rendered output spliced into the document by an extension processor.
 * Renderers emit [content] verbatim (no escaping) when the output [format]
 * matches; other formats skip it.
 */
data class RawBlock(
    val format: String = "html",
    val content: String,
    override val location: Location? = null,
) : Block

// ---------------------------------------------------------------------------
// Inlines
// ---------------------------------------------------------------------------

/** An unresolved `{name}` attribute reference awaiting substitution. */
data class InlineAttributeRef(
    val name: String,
    override val location: Location? = null,
) : Inline

/**
 * A typographic replacement the author wrote in ASCII: `'` between letters, `--`, `...`,
 * `(C)`, `(R)`, `(TM)` and the arrows `->`, `=>`, `<-`, `<=`.
 *
 * The parser only recognises the pattern. [source] is what the author typed, [value] is the
 * text it stands for, and whoever reads the tree chooses: a renderer writes [value], a tool
 * that needs the author's characters reads [source]. For ` -- ` both include the spaces
 * around the dash, because the thin spaces of [value] replace them. A typographic character
 * typed directly (`’`, `—`) is plain [InlineText], never this node.
 *
 * The official ASG schema has no node for replacements yet. The AsciiDoc Language
 * specification leaves open whether they are nodes (working names `replacement` or
 * `typographic`) or left to the converter (`spec/outline.adoc`, typographic replacements).
 * The JSON serializer therefore writes this node as text with [value].
 */
data class InlineReplacement(
    val source: String,
    val value: String,
    override val location: Location? = null,
) : Inline

/** A callout marker `<1>` inside verbatim content, paired with a callout list item. */
data class InlineCallout(
    val number: Int,
    override val location: Location? = null,
) : Inline

/** A footnote reference; the footnote text is carried inline until rendering. */
data class InlineFootnote(
    val id: String,
    val inlines: List<Inline>,
    override val location: Location? = null,
) : Inline

/** A `<<citation-id>>` bibliography citation resolved against [BibliographyEntryBlock]s. */
data class InlineCitation(
    val citationId: String,
    override val location: Location? = null,
) : Inline

/**
 * Inline content that reaches the output as it is. Either pre-rendered output for one
 * [format] spliced in by an extension processor, or a passthrough from the source
 * (`pass:[...]`, `+++...+++`) with the format [PASSTHROUGH], which every renderer writes.
 */
data class InlineRaw(
    val format: String = "html",
    val content: String,
    override val location: Location? = null,
) : Inline {
    companion object {
        /** Format of a passthrough written in the source; not tied to one output format. */
        const val PASSTHROUGH: String = "pass"
    }
}
