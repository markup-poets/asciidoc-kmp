package org.markup.poet.asciidoc.parser.asg

import org.markup.poet.asciidoc.asg.AsgDocument
import org.markup.poet.asciidoc.asg.Author
import org.markup.poet.asciidoc.asg.Block
import org.markup.poet.asciidoc.asg.BlockMacro
import org.markup.poet.asciidoc.asg.BlockMacroName
import org.markup.poet.asciidoc.asg.BlockMetadata
import org.markup.poet.asciidoc.asg.BreakBlock
import org.markup.poet.asciidoc.asg.BreakVariant
import org.markup.poet.asciidoc.asg.CommentBlock
import org.markup.poet.asciidoc.asg.ConditionalBlock
import org.markup.poet.asciidoc.asg.ConditionalVariant
import org.markup.poet.asciidoc.asg.CustomBlockMacro
import org.markup.poet.asciidoc.asg.DListBlock
import org.markup.poet.asciidoc.asg.DListItem
import org.markup.poet.asciidoc.asg.DiscreteHeading
import org.markup.poet.asciidoc.asg.Header
import org.markup.poet.asciidoc.asg.IncludeBlock
import org.markup.poet.asciidoc.asg.Inline
import org.markup.poet.asciidoc.asg.InlineText
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.LeafBlockForm
import org.markup.poet.asciidoc.asg.LeafBlockName
import org.markup.poet.asciidoc.asg.ListBlock
import org.markup.poet.asciidoc.asg.ListItem
import org.markup.poet.asciidoc.asg.ListVariant
import org.markup.poet.asciidoc.asg.Location
import org.markup.poet.asciidoc.asg.ParentBlock
import org.markup.poet.asciidoc.asg.ParentBlockName
import org.markup.poet.asciidoc.asg.Position
import org.markup.poet.asciidoc.asg.SectionBlock
import org.markup.poet.asciidoc.preprocessor.PreprocessedLine
import org.markup.poet.asciidoc.asg.TableBlock
import org.markup.poet.asciidoc.asg.TableCell
import org.markup.poet.asciidoc.asg.TableCellStyle
import org.markup.poet.asciidoc.asg.TableColumn
import org.markup.poet.asciidoc.asg.TableColumnAlignment
import org.markup.poet.asciidoc.asg.TableRow

/**
 * Line-based recursive-descent parser producing the ASG block tree.
 *
 * A document is a header phase followed by a body of blocks. Parent (delimited)
 * blocks recurse with their closing delimiter; sections nest by heading level;
 * lists nest by marker depth. All locations are 1-based with end-inclusive
 * columns (column 0 = empty line). Attribute references (`{name}`) to header
 * attributes are substituted during inline parsing.
 */
class BlockTreeParser {

    fun parseDocument(source: String): AsgDocument = parseDocument(source, emptyList())

    /**
     * Parses preprocessed [source]. [lineLevelOffsets] has, for each line, the level offset its
     * include directives asked for (`leveloffset=+1`); it is added to the level of a section
     * title on that line. Lines beyond the list have no offset.
     */
    fun parseDocument(source: String, lineLevelOffsets: List<Int>): AsgDocument =
        parseDocument(Reader(source, lineLevelOffsets))

    /**
     * Parses the output of the preprocessor. Its directives are already handled, so a line that
     * still looks like one is text: it was escaped with a backslash in the source. Only an
     * include with a URL target, which the preprocessor leaves alone, still makes a node.
     */
    fun parseDocument(lines: List<PreprocessedLine>): AsgDocument = parseDocument(lines, emptyMap())

    /**
     * As [parseDocument], with [attributes] set from outside the document, by the rules of the
     * preprocessor: they win over the header, `null` keeps a name unset, and a value that ends
     * with `@` is a default the header may change.
     */
    fun parseDocument(lines: List<PreprocessedLine>, attributes: Map<String, String?>): AsgDocument =
        parseDocument(
            attributes = attributes,
            reader = Reader(
                source = lines.joinToString("\n") { it.text },
                lineLevelOffsets = lines.map { it.leveloffset },
                preprocessed = true,
                escapedDirectiveLines = lines.indices.filterTo(mutableSetOf()) { lines[it].escapedDirective },
            ),
        )

    private fun parseDocument(reader: Reader, attributes: Map<String, String?> = emptyMap()): AsgDocument {
        val headerRun = ParseRun(reader, AsgInlineParser())
        val parsedHeader = headerRun.parseHeader(attributes)
        val header = parsedHeader.header
        val attributes = parsedHeader.attributes
        val run = ParseRun(reader, AsgInlineParser(attributes))
        val blocks = run.parseBlocks(stopHeadingLevel = null, closingDelimiter = null)
        // The document runs from its first to its last line with text, whatever those lines are:
        // a comment or an attribute line without a block counts too.
        val hasContent = blocks.isNotEmpty() || header != null
        val first = reader.lines.indexOfFirst { it.isNotBlank() }.coerceAtLeast(0)
        val last = reader.lastContentLineIndex
        return AsgDocument(
            attributes = attributes,
            header = header,
            blocks = blocks,
            location = if (hasContent) Location(Position(first + 1, 1), Position(last + 1, reader.endCol(last))) else null,
            unsetAttributes = parsedHeader.unsetAttributes,
        )
    }

    /** What the header phase found: the header, if there is a title, and the attributes. */
    private class ParsedHeader(
        val header: Header?,
        val attributes: Map<String, String>,
        val unsetAttributes: Set<String>,
    )

    /** Parses a bare inline snippet (the TCK's inline test mode). */
    fun parseInline(source: String): List<Inline> {
        val lines = source.replace("\r\n", "\n").split("\n").dropLastWhile { it.isEmpty() }
        val logical = lines.joinToString("\n")
        return AsgInlineParser().parse(logical, SegmentMap.ofLines(lines, firstSourceLine = 1))
    }

    // -----------------------------------------------------------------------
    // Infrastructure
    // -----------------------------------------------------------------------

    private class Reader(
        source: String,
        private val lineLevelOffsets: List<Int> = emptyList(),
        /** True when the lines come from the preprocessor, which has handled the directives. */
        val preprocessed: Boolean = false,
        private val escapedDirectiveLines: Set<Int> = emptySet(),
    ) {
        /** True when the line at [index] may be read as a directive. */
        val directiveHere: Boolean get() = index !in escapedDirectiveLines

        /** The section level of a heading with [markers] `=` on the line at [lineIndex]. */
        fun headingLevel(markers: Int, lineIndex: Int): Int =
            (markers - 1 + (lineLevelOffsets.getOrNull(lineIndex) ?: 0)).coerceAtLeast(0)

        val lines: List<String> = source.replace("\r\n", "\n").split("\n")

        /** The index of the last line that is not blank; 0 when there is none. */
        val lastContentLineIndex: Int = lines.indexOfLast { it.isNotBlank() }.coerceAtLeast(0)
        var index = 0

        val eof: Boolean get() = index >= lines.size
        fun peek(): String = lines[index]
        fun peekAt(offset: Int): String? = lines.getOrNull(index + offset)
        fun next(): String = lines[index++]

        /** Inclusive end column of a line: its length (0 for an empty line). */
        fun endCol(lineIndex: Int): Int = lines[lineIndex].length
    }

    private companion object {
        val headingRegex = Regex("""^(=+|#+) (.+)$""")
        const val FENCE = "```"
        val fencedCodeRegex = Regex("""^```([A-Za-z0-9_+#.-]*)$""")
        val verbatimParagraphStyles = mapOf(
            "source" to LeafBlockName.LISTING,
            "listing" to LeafBlockName.LISTING,
            "literal" to LeafBlockName.LITERAL,
        )

        /**
         * The deepest heading marker that still opens a section: `======`
         * (document title `=` + section levels 1-5, matching asciidoctor's cap).
         * Lines with 7+ markers are not headings and fall through to paragraphs.
         */
        const val MAX_HEADING_MARKERS = 6
        // `:name: value`; `:name!:` and `:!name:` unset the attribute.
        val attributeEntryRegex = Regex("""^:(!?[A-Za-z0-9_][A-Za-z0-9_-]*!?):(?:[ \t]+(.*))?$""")
        val manpageTitleRegex = Regex("""^(.+?) *\( *(.+?) *\)$""")
        val manpageNameRegex = Regex("""^(.+?) +- +(.+)$""")
        const val MANPAGE_FALLBACK_NAME = "command"
        val escapableAttributeReferenceRegex = Regex("""\\?\{([A-Za-z0-9_][A-Za-z0-9_-]*)\}""")
        val attributeReferenceRegex = Regex("""\{([A-Za-z0-9_][A-Za-z0-9_-]*)\}""")

        /** `Name <address>`: the address at the end of an author. */
        val authorAddressRegex = Regex("""^(.*?)\s*<([^<>]+)>$""")
        val authorNameSeparatorRegex = Regex(""" +""")
        // Groups: 1 indentation, 2 marker, 3 text. Indentation is allowed and has no meaning.
        val listItemRegex = Regex("""^(\s*)(\*+|\.+|-|\d+\.) (.+)$""")
        val dlistItemRegex = Regex("""^[ \t]*([^\s:].*?)(:{2,4}|;;)(?:[ \t]+(.+))?$""")
        // `[attributes]`, or a block anchor `[[id]]` / `[[id,reference text]]`.
        /** A block id as `[[id]]` accepts it: a letter, `_` or `:` first, then word characters, `:`, `.` or `-`. */
        val blockIdRegex = Regex("""^[\p{L}_:][\p{L}\p{N}_:.\-]*$""")
        /** `float` is the older name of the `discrete` heading style. */
        val discreteStyles = setOf("discrete", "float")
        val blockAttributeRegex = Regex("""^\[(\[[^\[\],]+(?:,[^\[\]]*)?\]|[^\[\]]*)\]$""")
        val blockTitleRegex = Regex("""^\.([^\s.].*)$""")
        // `'''` (three or more), or the Markdown forms `---`, `- - -`, `***`, `* * *`, `___`, `_ _ _`.
        val thematicBreakRegex = Regex("""^(?:'{3,}| {0,3}([-*_])( *)\1\2\1)$""")
        val pageBreakRegex = Regex("""^<{3,}$""")

        // A comment block is delimited by lines of four or more slashes.
        val commentDelimiterRegex = Regex("""^/{4,}$""")
        val blockMacroRegex = Regex("""^([a-z][a-z0-9_-]*)::([^\[\s]*)\[([^\]]*)\]$""")

        // Processing directives (block level). These share the block-macro shape
        // (`name::target[attrs]`) and must be recognized before the generic
        // blockMacro/dlist checks so they are not eaten by them.
        val includeRegex = Regex("""^include::([^\[\s]+)\[(.*)\]$""")
        val conditionalRegex = Regex("""^(ifdef|ifndef)::([^\[\s]+)\[(.*)\]$""")
        val ifevalRegex = Regex("""^ifeval::\[(.*)\]$""")
        val endifRegex = Regex("""^endif::([^\[\s]*)\[\]$""")
        val uriRegex = Regex("""^[A-Za-z][A-Za-z0-9+.-]*://""")
        val includeLineRangeRegex = Regex("""^(\d+)\.\.(\d+)$""")

        /** A callout-list line: `<1> text` or `<.> text`. */
        val calloutItemRegex = Regex("""^(<(?:\d+|\.)>) (.+)$""")

        /** `|===` (3+ `=`) opens and closes a table. */
        val tableDelimiterRegex = Regex("""^\|={3,}$""")

        /**
         * A cell spec, the text directly before a cell's `|`:
         * `[colspan][.rowspan]+` or `[factor]*`, then `[halign][.valign]`, then a
         * style letter. Groups: 1 colspan/factor, 2 rowspan, 3 operator,
         * 4 horizontal alignment, 5 vertical alignment, 6 style.
         */
        const val CELL_SPEC = """(?:(\d+)?(?:\.(\d+))?([+*]))?([<^>])?(?:\.([<^>]))?([adehlms])?"""

        /** A table line that starts cells: optional cell spec, then `|`. */
        val tableRowStartRegex = Regex("""^$CELL_SPEC\|""")

        /** A whole string that is a cell spec (the text before the first `|` of a line). */
        val tableCellSpecRegex = Regex("""^$CELL_SPEC$""")

        /** A cell spec trailing a cell's content, separated from it by whitespace. */
        val tableTrailingCellSpecRegex = Regex("""\s$CELL_SPEC$""")

        /** One item of a `cols` attribute: `[repeat*][halign][.valign][width][%][style]`. */
        val tableColsItemRegex = Regex("""^(?:(\d+)\*)?([<^>])?(?:\.[<^>])?(\d+)?%?([a-z])?$""")

        val tableCellStyles = TableCellStyle.entries.associateBy { it.letter }

        /**
         * The author line directly below the document title: 2+ capitalized
         * words, or 1+ words plus an `<email>`. The shape gate (capitalization,
         * email) keeps ordinary body text from being mistaken for an author.
         */
        val authorLineRegex = Regex("""^([A-Z][A-Za-z0-9.'-]*(?: [A-Z][A-Za-z0-9.'-]*)*)(?: <([^<>@\s]+@[^<>\s]+)>)?$""")

        /**
         * Shape gate for the revision line below the author line: it starts
         * with a digit or with `v` and a digit (`v1.0, 2026-01-05: Remark`,
         * `2026-01-05`), which keeps ordinary text from being taken for one.
         */
        val revisionLineGateRegex = Regex("""^v?\d.*$""")

        /** The remark of a revision line: everything after the first `: `. */
        val revisionRemarkRegex = Regex("""^(.*?)\s*:\s+(\S.*)$""")

        /** A list-continuation line: `+` alone attaches the next block to the item. */
        const val LIST_CONTINUATION = "+"

        val admonitionParagraphRegex = Regex("""^(NOTE|TIP|IMPORTANT|WARNING|CAUTION): (.+)$""")
        val admonitionNames = setOf("NOTE", "TIP", "IMPORTANT", "WARNING", "CAUTION")
        val blockMacroNames = mapOf(
            "audio" to BlockMacroName.AUDIO,
            "video" to BlockMacroName.VIDEO,
            "image" to BlockMacroName.IMAGE,
            "toc" to BlockMacroName.TOC,
        )

        /**
         * Names that share the block-macro shape but are processing directives,
         * never (custom) block macros. Their well-formed occurrences are matched
         * by the directive regexes before the block-macro check; malformed ones
         * (e.g. `include::[]` with an empty target) keep falling through to
         * paragraph parsing.
         */
        val processingDirectiveNames = setOf("include", "ifdef", "ifndef", "ifeval", "endif")

        val verbatimDelimiters = mapOf(
            '-' to LeafBlockName.LISTING,
            '.' to LeafBlockName.LITERAL,
            '+' to LeafBlockName.PASS,
        )
        val parentDelimiters = mapOf(
            '*' to ParentBlockName.SIDEBAR,
            '=' to ParentBlockName.EXAMPLE,
            '_' to ParentBlockName.QUOTE,
        )
    }

    // -----------------------------------------------------------------------
    // One parse pass (holds the attribute-aware inline parser)
    // -----------------------------------------------------------------------

    private inner class ParseRun(
        private val reader: Reader,
        private val inlineParser: AsgInlineParser,
    ) {

        // -------------------------------------------------------------------
        // Header
        // -------------------------------------------------------------------

        /**
         * The header is the first run of lines without a blank line in it:
         * attribute entries and comments, optionally the document title
         * (`= Title`), and below a title the author line, the revision line
         * and more attribute entries. Blank lines and comments above it are
         * skipped. Without a title there is no [Header], but the attribute
         * entries still set document attributes.
         */
        fun parseHeader(external: Map<String, String?> = emptyMap()): ParsedHeader {
            val startIndex = reader.index
            val attributes = LinkedHashMap<String, String>()
            val unset = LinkedHashSet<String>()
            // Names the header may not change: set from outside, or kept unset from outside.
            val locked = HashSet<String>()
            for ((givenName, value) in external) {
                val name = givenName.lowercase()
                when {
                    value == null -> locked += name
                    value.endsWith("@") -> attributes[name] = value.dropLast(1)
                    else -> {
                        attributes[name] = value
                        locked += name
                    }
                }
            }
            var firstHeaderLineIndex = -1
            var lastHeaderLineIndex = -1

            // A backslash in front keeps the reference as written, without the backslash.
            fun resolve(text: String): String = escapableAttributeReferenceRegex.replace(text) { reference ->
                if (reference.value.startsWith("\\")) {
                    reference.value.drop(1)
                } else {
                    attributes[reference.groupValues[1]] ?: reference.value
                }
            }

            fun tryAttributeEntry(): Boolean {
                if (reader.eof) return false
                val entry = attributeEntryRegex.matchEntire(reader.peek()) ?: return false
                if (firstHeaderLineIndex < 0) firstHeaderLineIndex = reader.index
                var value = entry.groupValues[2].trimEnd()
                lastHeaderLineIndex = reader.index
                reader.next()
                // ` \` at the end continues the value on the next line; ` + \` keeps the line break.
                while (value.endsWith(" \\") && !reader.eof) {
                    val continuation = reader.peek().trim()
                    value = if (value.endsWith(" + \\")) {
                        value + "\n" + continuation
                    } else {
                        value.dropLast(2).trimEnd() + " " + continuation
                    }
                    lastHeaderLineIndex = reader.index
                    reader.next()
                }
                val name = entry.groupValues[1]
                if (name.trim('!').lowercase() in locked) return true
                if (name.startsWith("!") || name.endsWith("!")) {
                    val unsetName = name.trim('!')
                    attributes.remove(unsetName)
                    unset += unsetName
                } else {
                    unset -= name
                    attributes[name] = resolve(value)
                }
                return true
            }

            while (!reader.eof) {
                if (reader.peek().isBlank()) reader.next() else if (!skipComment()) break
            }
            while (skipComment() || tryAttributeEntry()) {
                // consumed
            }

            val titleMatch = if (reader.eof) null else headingRegex.matchEntire(reader.peek())
                ?.takeIf { it.groupValues[1].length == 1 } // only `=` opens a header
            if (titleMatch == null) {
                if (attributes.isEmpty() && unset.isEmpty()) {
                    // No header at all: comments above the body stay body content.
                    reader.index = startIndex
                }
                addTocAttributes(attributes)
                addManpageAttributes(attributes, title = null)
                return ParsedHeader(null, attributes, unset)
            }

            val titleLineIndex = reader.index
            if (firstHeaderLineIndex < 0) firstHeaderLineIndex = titleLineIndex
            lastHeaderLineIndex = titleLineIndex
            reader.next()
            val titleText = titleMatch.groupValues[2]
            val title = AsgInlineParser(attributes.toMap()).parse(
                titleText,
                SegmentMap.ofLines(listOf(titleText), firstSourceLine = titleLineIndex + 1, startCol = 3),
            )

            // Below the title: the first line that is not an attribute entry or a
            // comment is the author line, the next such line the revision line.
            var authorCount = 0
            var authorLineSeen = false
            var revisionLineSeen = false
            while (!reader.eof) {
                if (skipComment() || tryAttributeEntry()) continue
                val line = reader.peek()
                if (line.isBlank() || isStructuralLine(line) || blockAttributeRegex.matches(line)) break
                if (!authorLineSeen) {
                    authorLineSeen = true
                    val authors = resolve(line).split(';').map { it.trim() }.filter { it.isNotEmpty() }.map(::parseAuthor)
                    authors.forEachIndexed { index, author ->
                        val suffix = if (index == 0) "" else "_${index + 1}"
                        attributes["author$suffix"] = author.fullname
                        attributes["firstname$suffix"] = author.firstname
                        author.middlename?.let { attributes["middlename$suffix"] = it }
                        author.lastname?.let { attributes["lastname$suffix"] = it }
                        attributes["authorinitials$suffix"] = author.initials
                        author.address?.let { attributes["email$suffix"] = it }
                    }
                    authorCount = authors.size
                } else if (!revisionLineSeen && revisionLineGateRegex.matches(resolve(line))) {
                    revisionLineSeen = true
                    attributes += revisionAttributes(resolve(line))
                } else {
                    break
                }
                lastHeaderLineIndex = reader.index
                reader.next()
            }

            // An author given only as the `author` attribute counts as one author.
            if (authorCount == 0) {
                attributes["author"]?.takeIf { it.isNotBlank() }?.let { name ->
                    val author = parseAuthor(name)
                    if ("firstname" !in attributes) attributes["firstname"] = author.firstname
                    if ("middlename" !in attributes) author.middlename?.let { attributes["middlename"] = it }
                    if ("lastname" !in attributes) author.lastname?.let { attributes["lastname"] = it }
                    if ("authorinitials" !in attributes) attributes["authorinitials"] = author.initials
                    authorCount = 1
                }
            }
            val authors = (1..authorCount).map { number ->
                val suffix = if (number == 1) "" else "_$number"
                Author(
                    firstname = attributes["firstname$suffix"].orEmpty(),
                    middlename = attributes["middlename$suffix"],
                    lastname = attributes["lastname$suffix"],
                    initials = attributes["authorinitials$suffix"].orEmpty(),
                    address = attributes["email$suffix"],
                )
            }
            if (authorCount > 0) {
                attributes["authorcount"] = authorCount.toString()
                if ("authors" !in attributes) {
                    attributes["authors"] = (1..authorCount).joinToString(", ") { number ->
                        attributes[if (number == 1) "author" else "author_$number"].orEmpty()
                    }
                }
            }

            val header = Header(
                title = title,
                location = Location(
                    Position(firstHeaderLineIndex + 1, 1),
                    Position(lastHeaderLineIndex + 1, reader.endCol(lastHeaderLineIndex)),
                ),
                authors = authors,
            )
            addTocAttributes(attributes)
            addManpageAttributes(attributes, titleText)
            return ParsedHeader(header, attributes, unset)
        }

        /**
         * Splits a `toc` value that names a position, as Asciidoctor does: `toc` itself becomes
         * empty, `toc-placement` says whether the table of contents is placed automatically or at
         * the preamble or the `toc::[]` macro, and `toc-position` says where. `:toc:` without a
         * value and no `toc-position` is left alone.
         */
        private fun addTocAttributes(attributes: MutableMap<String, String>) {
            val toc = attributes["toc"] ?: return
            val placement = attributes["toc-placement"]?.takeIf { it.isNotEmpty() && it != "auto" }
            val position = (placement ?: attributes["toc-position"]?.takeIf { it.isNotEmpty() } ?: toc).ifEmpty { return }
            attributes["toc"] = ""
            attributes["toc-placement"] = "auto"
            when (position) {
                "left", "<", "&lt;" -> attributes["toc-position"] = "left"
                "right", ">", "&gt;" -> attributes["toc-position"] = "right"
                "top", "^" -> attributes["toc-position"] = "top"
                "bottom", "v" -> attributes["toc-position"] = "bottom"
                "preamble", "macro" -> {
                    attributes["toc-position"] = "content"
                    attributes["toc-placement"] = position
                }
                else -> attributes.remove("toc-position")
            }
            if (attributes["toc-position"] == "left" || attributes["toc-position"] == "right") {
                if ("toc-class" !in attributes) attributes["toc-class"] = "toc2"
            }
        }

        /**
         * With `:doctype: manpage`, derives the attributes Asciidoctor derives: `mantitle` and
         * `manvolnum` from a title `name(volume)`, and `manname`, `manpurpose` and `manname-title`
         * from the first section when it directly follows the header and its first paragraph reads
         * `name - purpose`. `manname` and `manpurpose` set in the header win. Without a usable name
         * the fallback is `command`. With `:backend: manpage`, `docname` and `outfilesuffix` follow.
         * The reader is at the first line after the header and is not moved.
         */
        private fun addManpageAttributes(attributes: MutableMap<String, String>, title: String?) {
            if (attributes["doctype"] != "manpage") return
            val manpageBackend = attributes["backend"] == "manpage"
            if (title != null) {
                val titleMatch = manpageTitleRegex.matchEntire(title)
                attributes["mantitle"] = (titleMatch?.groupValues?.get(1) ?: attributes["docname"] ?: MANPAGE_FALLBACK_NAME).lowercase()
                attributes["manvolnum"] = titleMatch?.groupValues?.get(2) ?: "1"
            }
            var nameFound = "manname" in attributes && "manpurpose" in attributes
            if (nameFound) {
                if ("manname-title" !in attributes) attributes["manname-title"] = "Name"
            } else if (title != null) {
                var ahead = 0
                while (reader.peekAt(ahead)?.isBlank() == true) ahead++
                val heading = reader.peekAt(ahead)?.let { sectionHeadingMatch(it) }?.takeIf { it.groupValues[1].length == 2 }
                if (heading != null) {
                    ahead++
                    while (reader.peekAt(ahead)?.isBlank() == true) ahead++
                    val paragraph = mutableListOf<String>()
                    while (reader.peekAt(ahead)?.isNotBlank() == true) paragraph += reader.peekAt(ahead++)!!.trim()
                    val name = manpageNameRegex.matchEntire(paragraph.joinToString(" "))
                    if (name != null) {
                        nameFound = true
                        attributes["manname"] = name.groupValues[1].substringBefore(',').trim()
                        attributes["manpurpose"] = name.groupValues[2]
                        if ("manname-title" !in attributes) attributes["manname-title"] = heading.groupValues[2]
                    }
                }
            }
            if (!nameFound) attributes["manname"] = attributes["docname"] ?: MANPAGE_FALLBACK_NAME
            if (manpageBackend) {
                attributes["docname"] = attributes.getValue("manname")
                attributes["manvolnum"]?.let { attributes["outfilesuffix"] = ".$it" }
            }
        }

        /**
         * One author: `First [Middle] Last [<address>]`. An underscore in a name
         * part stands for a space. A name of more than three parts is not split.
         */
        private fun parseAuthor(text: String): Author {
            val withAddress = authorAddressRegex.matchEntire(text)
            val name = (withAddress?.groupValues?.get(1) ?: text).trim()
            val address = withAddress?.groupValues?.get(2)
            val parts = name.split(authorNameSeparatorRegex).map { it.replace('_', ' ') }
            return when (parts.size) {
                1 -> Author(firstname = parts[0], initials = parts[0].take(1), address = address)
                2 -> Author(
                    firstname = parts[0],
                    lastname = parts[1],
                    initials = parts[0].take(1) + parts[1].take(1),
                    address = address,
                )
                3 -> Author(
                    firstname = parts[0],
                    middlename = parts[1],
                    lastname = parts[2],
                    initials = parts.joinToString("") { it.take(1) },
                    address = address,
                )
                else -> Author(firstname = name, lastname = "", initials = name.take(1), address = address)
            }
        }

        /** Consumes a `//` comment line or a `////` comment block, if one is next. */
        private fun skipComment(): Boolean {
            if (reader.eof) return false
            val line = reader.peek()
            if (isLineComment(line)) {
                reader.next()
                return true
            }
            val delimiter = line.trimEnd()
            if (!commentDelimiterRegex.matches(delimiter)) return false
            reader.next()
            while (!reader.eof) {
                if (reader.next().trimEnd() == delimiter) break
            }
            return true
        }

        /**
         * Splits a revision line, `[v]number[, date][: remark]`, into the
         * implicit `revnumber`, `revdate` and `revremark` attributes. Without
         * a comma the value is the number when it starts with `v` and the
         * date otherwise.
         */
        private fun revisionAttributes(line: String): Map<String, String> {
            val attributes = LinkedHashMap<String, String>()
            val remark = revisionRemarkRegex.matchEntire(line)
            val version = (remark?.groupValues?.get(1) ?: line).trim()
            val comma = version.indexOf(',')
            val number: String
            val date: String
            when {
                comma >= 0 -> {
                    number = version.substring(0, comma).trim().removePrefix("v")
                    date = version.substring(comma + 1).trim()
                }
                version.startsWith("v") -> {
                    number = version.removePrefix("v")
                    date = ""
                }
                else -> {
                    number = ""
                    date = version
                }
            }
            if (number.isNotEmpty()) attributes["revnumber"] = number
            if (date.isNotEmpty()) attributes["revdate"] = date
            remark?.groupValues?.get(2)?.let { attributes["revremark"] = it }
            return attributes
        }

        // -------------------------------------------------------------------
        // Blocks
        // -------------------------------------------------------------------

        /**
         * Parses blocks until EOF, [closingDelimiter], or — when
         * [stopHeadingLevel] is non-null — a heading of level <= that
         * (left unconsumed for the caller). With [stopAtEndif] an `endif::[]`
         * line also ends the run (left for the enclosing conditional).
         */
        /** Metadata lines read by a section's run that belong to the heading which ended that run. */
        private var carriedMetadata: BlockMetadata? = null

        fun parseBlocks(stopHeadingLevel: Int?, closingDelimiter: String?, stopAtEndif: Boolean = false): List<Block> {
            val blocks = mutableListOf<Block>()
            var pending: BlockMetadata? = null
            while (!reader.eof) {
                val line = reader.peek()
                if (line.isBlank()) {
                    // Blank lines do not detach pending metadata: it attaches to the next block.
                    reader.next()
                    continue
                }
                if (closingDelimiter != null && line == closingDelimiter) {
                    return blocks // caller consumes the delimiter
                }
                if (!reader.preprocessed && endifRegex.matchEntire(line) != null) {
                    if (stopAtEndif) return blocks // enclosing conditional consumes it
                    reader.next() // stray endif: drop it (lenient, parser never errors)
                    pending = null
                    continue
                }

                // Comments do not detach pending metadata from the block below them.
                if (commentDelimiterRegex.matches(line)) {
                    blocks += parseCommentBlock()
                    continue
                }
                if (isLineComment(line)) {
                    blocks += parseLineComments()
                    continue
                }

                val blockAttribute = blockAttributeRegex.matchEntire(line)
                if (blockAttribute != null) {
                    pending = mergeMetadata(
                        pending,
                        withNamedTitle(parseBlockAttributes(blockAttribute.groupValues[1]), line, reader.index)
                            .copy(location = lineLocation(reader.index)),
                    )
                    reader.next()
                    continue
                }
                val blockTitle = blockTitleRegex.matchEntire(line)
                if (blockTitle != null && !isStructuralLine(line)) {
                    val titleText = blockTitle.groupValues[1]
                    val title = inlineParser.parse(
                        titleText,
                        SegmentMap.ofLines(listOf(titleText), firstSourceLine = reader.index + 1, startCol = 2),
                    )
                    pending = mergeMetadata(pending, BlockMetadata(location = lineLocation(reader.index))).copy(title = title)
                    reader.next()
                    continue
                }

                if (thematicBreakRegex.matches(line) || pageBreakRegex.matches(line)) {
                    val lineIndex = reader.index
                    reader.next()
                    blocks += BreakBlock(
                        variant = if (line.startsWith("<")) BreakVariant.PAGE else BreakVariant.THEMATIC,
                        location = lineLocation(lineIndex),
                        metadata = pending,
                    )
                    pending = null
                    continue
                }

                val include = if (reader.directiveHere) includeRegex.matchEntire(line) else null
                if (include != null) {
                    blocks += parseInclude(include)
                    pending = null
                    continue
                }
                val conditional = if (reader.preprocessed) null else conditionalRegex.matchEntire(line)
                if (conditional != null) {
                    blocks += parseConditional(
                        variant = if (conditional.groupValues[1] == "ifdef") {
                            ConditionalVariant.IFDEF
                        } else {
                            ConditionalVariant.IFNDEF
                        },
                        condition = conditional.groupValues[2],
                        inlineContent = conditional.groupValues[3],
                        closingDelimiter = closingDelimiter,
                    )
                    pending = null
                    continue
                }
                val ifeval = if (reader.preprocessed) null else ifevalRegex.matchEntire(line)
                if (ifeval != null) {
                    blocks += parseConditional(
                        variant = ConditionalVariant.IFEVAL,
                        condition = ifeval.groupValues[1],
                        inlineContent = "", // ifeval brackets hold the expression, never content
                        closingDelimiter = closingDelimiter,
                    )
                    pending = null
                    continue
                }

                // Block macros: built-in names become BlockMacro; any other
                // non-directive name becomes the CustomBlockMacro extension
                // seam claimable by blockMacro plugins. Recognized before the
                // dlist check, but the shapes cannot collide: a block macro
                // has no space before `::` and requires the trailing `[...]`,
                // while a dlist description is separated by a space (and the
                // dlist branches below explicitly skip block-macro lines).
                val blockMacro = blockMacroRegex.matchEntire(line)
                if (blockMacro != null && blockMacro.groupValues[1] !in processingDirectiveNames) {
                    val macroName = blockMacro.groupValues[1]
                    val lineIndex = reader.index
                    reader.next()
                    val target = blockMacro.groupValues[2].ifEmpty { null }
                    // Empty brackets and nothing above the macro: no metadata at all.
                    val macroMetadata = if (pending == null && blockMacro.groupValues[3].isBlank()) {
                        null
                    } else {
                        mergeMetadata(pending, parseBlockAttributes(blockMacro.groupValues[3]))
                    }
                    val builtIn = blockMacroNames[macroName]
                    blocks += if (builtIn != null) {
                        BlockMacro(
                            name = builtIn,
                            target = target,
                            metadata = macroMetadata,
                            location = lineLocation(lineIndex),
                        )
                    } else {
                        CustomBlockMacro(
                            name = macroName,
                            target = target,
                            metadata = macroMetadata,
                            location = lineLocation(lineIndex),
                        )
                    }
                    pending = null
                    continue
                }

                val heading = sectionHeadingMatch(line)
                if (heading != null) {
                    val level = reader.headingLevel(heading.groupValues[1].length, reader.index)
                    if (pending?.positional?.firstOrNull() in discreteStyles) {
                        blocks += parseDiscreteHeading(heading, pending!!)
                        pending = null
                        continue
                    }
                    if (stopHeadingLevel != null && level <= stopHeadingLevel) {
                        // The heading belongs to an enclosing run; so does the metadata above it.
                        carriedMetadata = pending
                        return blocks
                    }
                    blocks += parseSection(heading, pending, stopAtEndif)
                    pending = carriedMetadata
                    carriedMetadata = null
                    continue
                }

                if (tableDelimiterRegex.matches(line)) {
                    blocks += parseTable(pending)
                    pending = null
                    continue
                }

                val fenced = tryParseFencedCode(pending)
                if (fenced != null) {
                    pending = null
                    blocks += fenced
                    continue
                }

                // `[comment]` on an open block or a paragraph: the content is a comment.
                if (pending?.positional?.firstOrNull() == "comment" && (line == "--" || !isDelimiterLine(line))) {
                    blocks += parseStyledComment(pending.location?.start?.line ?: (reader.index + 1))
                    pending = null
                    continue
                }

                val delimited = tryParseDelimitedBlock(pending, stopAtEndif)
                if (delimited != null) {
                    pending = null
                    blocks += delimited
                    continue
                }

                val admonition = admonitionParagraphRegex.matchEntire(line)
                if (admonition != null) {
                    blocks += parseAdmonitionParagraph(admonition, pending)
                    pending = null
                    continue
                }

                if (calloutItemRegex.matchEntire(line) != null) {
                    blocks += parseCalloutList(pending)
                    pending = null
                    continue
                }
                if (listItemRegex.matchEntire(line) != null) {
                    blocks += parseList(pending)
                    pending = null
                    continue
                }
                if (isDListItemLine(line)) {
                    blocks += parseDList(pending)
                    pending = null
                    continue
                }

                blocks += parseParagraph(closingDelimiter, pending)
                pending = null
            }
            return blocks
        }

        /** The heading match for [line], or null when it is no heading (7+ markers included). */
        private fun sectionHeadingMatch(line: String): MatchResult? {
            val match = headingRegex.matchEntire(line) ?: return null
            return match.takeIf { it.groupValues[1].length <= MAX_HEADING_MARKERS }
        }

        private fun isStructuralLine(line: String): Boolean =
            isDelimiterLine(line) || sectionHeadingMatch(line) != null || listItemRegex.matches(line) ||
                thematicBreakRegex.matches(line) || pageBreakRegex.matches(line) ||
                isDirectiveLine(line) || calloutItemRegex.matches(line) ||
                tableDelimiterRegex.matches(line) || commentDelimiterRegex.matches(line)

        /** True for `include::`/`ifdef::`/`ifndef::`/`ifeval::`/`endif::` lines. */
        private fun isDirectiveLine(line: String): Boolean =
            if (reader.preprocessed) {
                // Only an include with a URL target is still a directive after the preprocessor.
                includeRegex.matchEntire(line)?.let { uriRegex.containsMatchIn(it.groupValues[1]) } == true
            } else {
                includeRegex.matches(line) || conditionalRegex.matches(line) ||
                    ifevalRegex.matches(line) || endifRegex.matches(line)
            }

        // -------------------------------------------------------------------
        // Comments
        // -------------------------------------------------------------------

        /** True for a `//` line comment. Three or more slashes are not a line comment. */
        private fun isLineComment(line: String): Boolean = line.startsWith("//") && !line.startsWith("///")

        private fun skipLineComments() {
            while (!reader.eof && isLineComment(reader.peek())) reader.next()
        }

        /** A run of adjacent `//` lines becomes one [CommentBlock], one text line per source line. */
        private fun parseLineComments(): CommentBlock {
            val startLineIndex = reader.index
            val lines = mutableListOf<String>()
            while (!reader.eof && isLineComment(reader.peek())) {
                lines += reader.next().removePrefix("//").removePrefix(" ")
            }
            val lastLineIndex = reader.index - 1
            return CommentBlock(
                text = lines.joinToString("\n"),
                location = Location(
                    Position(startLineIndex + 1, 1),
                    Position(lastLineIndex + 1, reader.endCol(lastLineIndex)),
                ),
            )
        }

        /**
         * A `////` delimited comment. The content is kept verbatim. An
         * unterminated block runs to the end of the input.
         */
        private fun parseCommentBlock(): CommentBlock {
            val startLineIndex = reader.index
            val delimiter = reader.next()
            val lines = mutableListOf<String>()
            while (!reader.eof && reader.peek() != delimiter) lines += reader.next()
            if (!reader.eof) reader.next() // closing delimiter
            val lastLineIndex = reader.index - 1
            return CommentBlock(
                text = lines.joinToString("\n"),
                location = Location(
                    Position(startLineIndex + 1, 1),
                    Position(lastLineIndex + 1, reader.endCol(lastLineIndex)),
                ),
            )
        }

        /**
         * The block under a `[comment]` line: an open block up to its closing `--`, or
         * the lines of a paragraph. The content is kept verbatim and never parsed.
         */
        private fun parseStyledComment(firstLine: Int): CommentBlock {
            val lines = mutableListOf<String>()
            if (reader.peek() == "--") {
                reader.next()
                while (!reader.eof && reader.peek() != "--") lines += reader.next()
                if (!reader.eof) reader.next() // closing delimiter
            } else {
                while (!reader.eof && reader.peek().isNotBlank()) lines += reader.next()
            }
            val lastLineIndex = reader.index - 1
            return CommentBlock(
                text = lines.joinToString("\n"),
                location = Location(Position(firstLine, 1), Position(lastLineIndex + 1, reader.endCol(lastLineIndex))),
            )
        }

        // -------------------------------------------------------------------
        // Headings and sections
        // -------------------------------------------------------------------

        private fun parseDiscreteHeading(heading: MatchResult, metadata: BlockMetadata): DiscreteHeading {
            val lineIndex = reader.index
            reader.next()
            val markerLength = heading.groupValues[1].length
            return DiscreteHeading(
                title = headingTitle(heading, lineIndex),
                level = reader.headingLevel(markerLength, lineIndex),
                metadata = metadata,
                location = lineLocation(lineIndex),
            )
        }

        private fun parseSection(
            heading: MatchResult,
            metadata: BlockMetadata?,
            stopAtEndif: Boolean = false,
        ): SectionBlock {
            val headingLineIndex = reader.index
            reader.next()
            val level = reader.headingLevel(heading.groupValues[1].length, headingLineIndex)
            val children = parseBlocks(stopHeadingLevel = level, closingDelimiter = null, stopAtEndif = stopAtEndif)
            val end = children.lastOrNull()?.location?.end
                ?: Position(headingLineIndex + 1, reader.endCol(headingLineIndex))
            return SectionBlock(
                title = headingTitle(heading, headingLineIndex),
                level = level,
                blocks = children,
                metadata = metadata,
                location = Location(Position(headingLineIndex + 1, 1), end),
            )
        }

        private fun headingTitle(heading: MatchResult, lineIndex: Int): List<Inline> {
            val markerLength = heading.groupValues[1].length
            val titleText = heading.groupValues[2]
            return inlineParser.parse(
                titleText,
                SegmentMap.ofLines(
                    listOf(titleText),
                    firstSourceLine = lineIndex + 1,
                    startCol = markerLength + 2, // after "== "
                ),
            )
        }

        // -------------------------------------------------------------------
        // Delimited blocks
        // -------------------------------------------------------------------

        private fun isDelimiterLine(line: String): Boolean {
            if (line == "--") return true
            if (line.length < 4) return false
            val c = line[0]
            if (c !in verbatimDelimiters && c !in parentDelimiters) return false
            return line.all { it == c }
        }

        /**
         * A Markdown-style fenced code block: three backticks, optionally followed by the
         * language, up to a line of three backticks. It is a source listing.
         */
        /**
         * The substitutions the `subs` attribute of a block asks for, or null when it has none or
         * asks for what the block does anyway ([default]).
         */
        private fun blockSubs(metadata: BlockMetadata?, default: InlineSubstitutions): InlineSubstitutions? =
            metadata?.named?.get("subs")?.let { InlineSubstitutions.of(it, default) }?.takeIf { it != default }

        /**
         * The content of a listing or literal block whose first line is at [firstLineIndex]: one
         * text node as written, or what the `subs` attribute makes of it.
         */
        private fun verbatimInlines(contentLines: List<String>, firstLineIndex: Int, metadata: BlockMetadata?): List<Inline> {
            // No text at all (no lines, or one empty line): no text node.
            if (contentLines.all { it.isEmpty() } && contentLines.size <= 1) return emptyList()
            val subs = blockSubs(metadata, InlineSubstitutions.VERBATIM)
            if (subs != null) {
                return inlineParser.parse(
                    contentLines.joinToString("\n"),
                    SegmentMap.ofLines(contentLines, firstSourceLine = firstLineIndex + 1),
                    subs,
                )
            }
            return listOf(
                InlineText(
                    value = contentLines.joinToString("\n"),
                    location = Location(
                        Position(firstLineIndex + 1, 1),
                        Position(firstLineIndex + contentLines.size, contentLines.last().length),
                    ),
                ),
            )
        }

        private fun tryParseFencedCode(metadata: BlockMetadata?): LeafBlock? {
            val fence = fencedCodeRegex.matchEntire(reader.peek()) ?: return null
            val openLineIndex = reader.index
            reader.next()
            val contentLines = mutableListOf<String>()
            var closeLineIndex = -1
            while (!reader.eof) {
                if (reader.peek() == FENCE) {
                    closeLineIndex = reader.index
                    reader.next()
                    break
                }
                contentLines.add(reader.next())
            }
            val endLineIndex = if (closeLineIndex >= 0) closeLineIndex else reader.lastContentLineIndex
            val language = fence.groupValues[1]
            val fenceMetadata = if (language.isEmpty()) {
                metadata
            } else {
                mergeMetadata(metadata, BlockMetadata(positional = listOf("source"), named = mapOf("language" to language)))
            }
            return LeafBlock(
                name = LeafBlockName.LISTING,
                form = LeafBlockForm.DELIMITED,
                delimiter = FENCE,
                inlines = verbatimInlines(contentLines, openLineIndex + 1, fenceMetadata),
                metadata = fenceMetadata,
                location = Location(
                    Position(openLineIndex + 1, 1),
                    Position(endLineIndex + 1, reader.endCol(endLineIndex)),
                ),
            )
        }

        private fun tryParseDelimitedBlock(metadata: BlockMetadata?, stopAtEndif: Boolean = false): Block? {
            val line = reader.peek()
            if (!isDelimiterLine(line)) return null
            val openLineIndex = reader.index
            reader.next()

            val verbatim = if (line == "--") null else verbatimDelimiters[line[0]]
            if (verbatim != null) {
                val contentLines = mutableListOf<String>()
                var closeLineIndex = -1
                while (!reader.eof) {
                    if (reader.peek() == line) {
                        closeLineIndex = reader.index
                        reader.next()
                        break
                    }
                    contentLines.add(reader.next())
                }
                if (closeLineIndex < 0) {
                    // Unterminated: the block runs to the end of the input, less the blank lines there.
                    while (contentLines.isNotEmpty() && contentLines.last().isBlank()) contentLines.removeAt(contentLines.size - 1)
                }
                val endLineIndex = if (closeLineIndex >= 0) closeLineIndex else openLineIndex + contentLines.size
                // `[,ruby]` on a listing block: a language without a style makes it a source block.
                val impliesSource = verbatim == LeafBlockName.LISTING && metadata != null &&
                    metadata.positional.firstOrNull() == "" && !metadata.positional.getOrNull(1).isNullOrEmpty()
                val blockMetadata = if (impliesSource) {
                    metadata!!.copy(positional = listOf("source") + metadata.positional.drop(1))
                } else {
                    metadata
                }
                val inlines = verbatimInlines(contentLines, openLineIndex + 1, blockMetadata)
                return LeafBlock(
                    name = verbatim,
                    form = LeafBlockForm.DELIMITED,
                    delimiter = line,
                    inlines = inlines,
                    metadata = blockMetadata,
                    location = Location(
                        Position(openLineIndex + 1, 1),
                        Position(endLineIndex + 1, reader.endCol(endLineIndex)),
                    ),
                )
            }

            val style = metadata?.positional?.firstOrNull()
            if (style == "verse" && line[0] == '_') {
                // `[verse]` on a quote block: the lines are kept as they are, inline markup applies.
                val segments = mutableListOf<SourceSegment>()
                var closeLineIndex = reader.lastContentLineIndex
                while (!reader.eof) {
                    if (reader.peek() == line) {
                        closeLineIndex = reader.index
                        reader.next()
                        break
                    }
                    segments += SourceSegment(reader.index, 1, reader.next())
                }
                return LeafBlock(
                    name = LeafBlockName.VERSE,
                    form = LeafBlockForm.DELIMITED,
                    delimiter = line,
                    inlines = inlineParser.parse(segments.joinToString("\n") { it.text }, segmentMapOf(segments)),
                    metadata = metadata,
                    location = Location(
                        Position(openLineIndex + 1, 1),
                        Position(closeLineIndex + 1, reader.endCol(closeLineIndex)),
                    ),
                )
            }
            val children = parseBlocks(stopHeadingLevel = null, closingDelimiter = line, stopAtEndif = stopAtEndif)
            var closeLineIndex = reader.lastContentLineIndex
            if (!reader.eof && reader.peek() == line) {
                closeLineIndex = reader.index
                reader.next()
            }
            val location = Location(
                Position(openLineIndex + 1, 1),
                Position(closeLineIndex + 1, reader.endCol(closeLineIndex)),
            )
            // An admonition style on any parent block turns it into an admonition.
            if (style != null && style.uppercase() in admonitionNames) {
                return ParentBlock(
                    name = ParentBlockName.ADMONITION,
                    variant = style.lowercase(),
                    delimiter = line,
                    blocks = children,
                    metadata = metadata.copy(positional = metadata.positional.drop(1)),
                    location = location,
                )
            }
            val parentName = if (line == "--") ParentBlockName.OPEN else parentDelimiters.getValue(line[0])
            return ParentBlock(
                name = parentName,
                delimiter = line,
                blocks = children,
                metadata = metadata,
                location = location,
            )
        }

        // -------------------------------------------------------------------
        // Tables
        // -------------------------------------------------------------------

        /**
         * A `|===` delimited table. Cells are split on unescaped `|`; a cell
         * spec before the `|` sets spans, repetition, alignment and style. A
         * line that does not start a cell continues the previous cell. The
         * column count comes from the `cols` attribute when present, otherwise
         * from the first row. The first row becomes the header for
         * `%header`/`options="header"` tables, or implicitly when the
         * delimiter-adjacent first line is followed by a blank line. The last
         * row becomes the footer for `%footer`/`options="footer"` tables.
         */
        private fun parseTable(metadata: BlockMetadata?): TableBlock {
            val openLineIndex = reader.index
            val delimiter = reader.next()
            val contentLines = mutableListOf<Pair<Int, String>>() // 0-based line index to text
            var closeLineIndex = reader.lastContentLineIndex
            while (!reader.eof) {
                if (reader.peek() == delimiter) {
                    closeLineIndex = reader.index
                    reader.next()
                    break
                }
                contentLines += reader.index to reader.next()
            }

            // Tokenize into cells; remember which content-line ordinal each cell run starts on.
            val pendingCells = mutableListOf<PendingTableCell>()
            var nonBlankOrdinal = -1 // ordinal of non-blank content lines, 0 = first
            var firstLineIsAdjacent = false
            var blankAfterFirstLine = false
            var firstLineCellCount = 0
            contentLines.forEachIndexed { ordinal, (lineIndex, text) ->
                if (text.isBlank()) return@forEachIndexed
                nonBlankOrdinal++
                if (nonBlankOrdinal == 0) {
                    firstLineIsAdjacent = ordinal == 0
                    blankAfterFirstLine = contentLines.getOrNull(ordinal + 1)?.second?.isBlank() == true
                }
                if (tableRowStartRegex.containsMatchIn(text)) {
                    val lineCells = tableLineCells(text)
                    lineCells.forEach { cell ->
                        // `3*|x` stands for three identical cells.
                        repeat(cell.repeat) {
                            pendingCells += PendingTableCell(cell, nonBlankOrdinal).apply {
                                addSegment(lineIndex, cell.startCol, cell.text)
                            }
                        }
                    }
                    if (nonBlankOrdinal == 0) firstLineCellCount = lineCells.sumOf { it.repeat * it.colSpan }
                } else {
                    // Continuation of the previous cell's content.
                    pendingCells.lastOrNull()?.addSegment(lineIndex, 1, text)
                }
            }

            val columns = parseColumns(metadata)
                ?: List(maxOf(firstLineCellCount, 1)) { TableColumn() }
            val colCount = columns.size
            val cells = pendingCells.map { it.toCell(inlineParser) to it.startLineOrdinal }

            // Group the flat cell sequence into rows of colCount columns. A
            // cell spanning rows covers its columns in the rows below, so
            // those rows need fewer cells.
            val rows = mutableListOf<TableRow>()
            var current = mutableListOf<TableCell>()
            val rowsStillCovered = IntArray(colCount) // per column: rows below the current one a span reaches
            val covered = BooleanArray(colCount) // per column: covered in the current row by a span from above
            var column = 0
            fun skipCovered() {
                while (column < colCount && covered[column]) column++
            }
            fun endRow() {
                rows += tableRow(current)
                current = mutableListOf()
                for (c in 0 until colCount) {
                    covered[c] = rowsStillCovered[c] > 0
                    if (covered[c]) rowsStillCovered[c]--
                }
                column = 0
                skipCovered()
            }
            for ((cell, _) in cells) {
                // A row fully covered by spans from above holds no cells.
                while (column >= colCount && covered.any { it }) endRow()
                current += cell
                for (c in column until minOf(column + cell.colSpan, colCount)) {
                    rowsStillCovered[c] = cell.rowSpan - 1
                }
                column += cell.colSpan
                skipCovered()
                if (column >= colCount) endRow()
            }
            if (current.isNotEmpty()) rows += tableRow(current)

            val explicitHeader = hasTableOption(metadata, "header")
            val implicitHeader = firstLineIsAdjacent && blankAfterFirstLine &&
                cells.any { it.second > 0 } // header only makes sense with body rows
            val hasHeader = rows.size > 1 && (explicitHeader || implicitHeader)
            val body = if (hasHeader) rows.drop(1) else rows
            val hasFooter = body.isNotEmpty() && hasTableOption(metadata, "footer")

            return TableBlock(
                columns = columns,
                header = if (hasHeader) rows.first() else null,
                rows = if (hasFooter) body.dropLast(1) else body,
                footer = if (hasFooter) body.last() else null,
                metadata = metadata,
                location = Location(
                    Position(openLineIndex + 1, 1),
                    Position(closeLineIndex + 1, reader.endCol(closeLineIndex)),
                ),
            )
        }

        /** True for `[%name]` and for `[options="...,name,..."]`. */
        private fun hasTableOption(metadata: BlockMetadata?, name: String): Boolean =
            metadata?.options?.contains(name) == true ||
                metadata?.named?.get("options")?.split(',')?.any { it.trim() == name } == true

        private fun tableRow(cells: List<TableCell>): TableRow = TableRow(
            cells = cells,
            location = cells.firstOrNull()?.location?.let { first ->
                Location(first.start, cells.last().location?.end ?: first.end)
            },
        )

        /** The [TableColumn]s described by a `cols` attribute, or null when absent. */
        private fun parseColumns(metadata: BlockMetadata?): List<TableColumn>? {
            val spec = metadata?.named?.get("cols")?.takeIf { it.isNotBlank() } ?: return null
            val columns = mutableListOf<TableColumn>()
            for (item in spec.split(',')) {
                val match = tableColsItemRegex.matchEntire(item.trim()) ?: continue
                val repetitions = match.groupValues[1].toIntOrNull() ?: 1
                val alignment = when (match.groupValues[2]) {
                    "^" -> TableColumnAlignment.CENTER
                    ">" -> TableColumnAlignment.RIGHT
                    else -> TableColumnAlignment.LEFT
                }
                val width = match.groupValues[3].toIntOrNull() ?: 1
                val style = tableCellStyles[match.groupValues[4].firstOrNull()] ?: TableCellStyle.DEFAULT
                repeat(repetitions) { columns += TableColumn(alignment, width, style) }
            }
            return columns.ifEmpty { null }
        }

        /** Splits one cell-bearing table line into its cells. */
        private fun tableLineCells(line: String): List<TableLineCell> {
            val boundaries = mutableListOf<Int>()
            for (k in line.indices) {
                if (line[k] == '|' && (k == 0 || line[k - 1] != '\\')) boundaries += k
            }
            val cells = mutableListOf<TableLineCell>()
            boundaries.forEachIndexed { index, boundary ->
                val prefixStart = if (index == 0) 0 else boundaries[index - 1] + 1
                val spec = cellSpecBefore(line.substring(prefixStart, boundary), atLineStart = index == 0)
                val contentEnd = if (index + 1 < boundaries.size) boundaries[index + 1] else line.length
                var content = line.substring(boundary + 1, contentEnd)
                // The next cell's spec trails this cell's content; peel it off.
                if (index + 1 < boundaries.size) {
                    cellSpecBefore(content, atLineStart = false)?.let { content = content.substring(0, it.range.first) }
                }
                val operator = spec?.groupValues?.get(3).orEmpty()
                val count = spec?.groupValues?.get(1)?.toIntOrNull() ?: 1
                cells += TableLineCell(
                    colSpan = if (operator == "+") count else 1,
                    rowSpan = if (operator == "+") spec?.groupValues?.get(2)?.toIntOrNull() ?: 1 else 1,
                    repeat = if (operator == "*") count else 1,
                    alignment = when (spec?.groupValues?.get(4)) {
                        "<" -> TableColumnAlignment.LEFT
                        "^" -> TableColumnAlignment.CENTER
                        ">" -> TableColumnAlignment.RIGHT
                        else -> null
                    },
                    style = tableCellStyles[spec?.groupValues?.get(6)?.firstOrNull()],
                    startCol = boundary + 2, // 1-based col of the first content char
                    text = content.replace("\\|", "|"),
                )
            }
            return cells
        }

        /**
         * The cell spec at the end of [text], the text between two `|`
         * boundaries (or before the first one). A spec is separated from
         * preceding content by whitespace. Text that is nothing but a spec
         * counts too. Between two cells a lone style letter is content, not a
         * spec: `|a|b` is two cells with the content `a` and `b`.
         */
        private fun cellSpecBefore(text: String, atLineStart: Boolean): MatchResult? {
            tableTrailingCellSpecRegex.find(text)?.takeIf { it.value.length > 1 }?.let { return it }
            val whole = tableCellSpecRegex.matchEntire(text)?.takeIf { it.value.isNotEmpty() } ?: return null
            val loneStyleLetter = whole.groupValues[3].isEmpty() && whole.groupValues[4].isEmpty() &&
                whole.groupValues[5].isEmpty()
            return whole.takeUnless { loneStyleLetter && !atLineStart }
        }

        // -------------------------------------------------------------------
        // Processing directives (include, ifdef/ifndef/ifeval)
        // -------------------------------------------------------------------

        /**
         * `include::path[attrlist]` — the attrlist's named attributes are kept
         * as-is; a `lines=N..M` (or `lines=N`) attribute additionally becomes
         * the structured [IncludeBlock.lineRange].
         */
        private fun parseInclude(match: MatchResult): IncludeBlock {
            val lineIndex = reader.index
            reader.next()
            val attributes = parseBlockAttributes(match.groupValues[2]).named
            val lineRange = attributes["lines"]?.trim()?.let { spec ->
                includeLineRangeRegex.matchEntire(spec)
                    ?.let { it.groupValues[1].toInt()..it.groupValues[2].toInt() }
                    ?: spec.toIntOrNull()?.let { it..it }
            }
            return IncludeBlock(
                path = match.groupValues[1],
                lineRange = lineRange,
                attributes = attributes,
                location = lineLocation(lineIndex),
            )
        }

        /**
         * A conditional directive. `ifdef::attrs[content]` is the single-line
         * form: the bracketed content becomes one paragraph. `ifdef::attrs[]`
         * opens a region closed by `endif::[]`; regions nest (each inner
         * conditional consumes its own endif), and an unclosed region extends
         * to the end of the enclosing scope (lenient, the parser never errors).
         * The [condition] stays raw (`attr1,attr2` / `attr1+attr2` / an ifeval
         * expression) — evaluation is the document-processing phase's job.
         */
        private fun parseConditional(
            variant: ConditionalVariant,
            condition: String,
            inlineContent: String,
            closingDelimiter: String?,
        ): ConditionalBlock {
            val openLineIndex = reader.index
            val openLine = reader.next()

            if (inlineContent.isNotEmpty()) {
                val startCol = openLine.indexOf('[') + 2 // 1-based col of the first content char
                val inlines = inlineParser.parse(
                    inlineContent,
                    SegmentMap.ofLines(listOf(inlineContent), firstSourceLine = openLineIndex + 1, startCol = startCol),
                )
                val paragraph = LeafBlock(
                    name = LeafBlockName.PARAGRAPH,
                    form = LeafBlockForm.PARAGRAPH,
                    inlines = inlines,
                    location = Location(
                        Position(openLineIndex + 1, startCol),
                        Position(openLineIndex + 1, startCol + inlineContent.length - 1),
                    ),
                )
                return ConditionalBlock(
                    variant = variant,
                    condition = condition,
                    blocks = listOf(paragraph),
                    location = lineLocation(openLineIndex),
                )
            }

            val children = parseBlocks(
                stopHeadingLevel = null,
                closingDelimiter = closingDelimiter,
                stopAtEndif = true,
            )
            var endLineIndex = reader.lastContentLineIndex // unclosed region: rest of input is the body
            if (!reader.eof) {
                if (endifRegex.matchEntire(reader.peek()) != null) {
                    endLineIndex = reader.index
                    reader.next()
                } else {
                    // Stopped at the enclosing delimiter: the region ends before it.
                    endLineIndex = (reader.index - 1).coerceAtLeast(openLineIndex)
                }
            }
            return ConditionalBlock(
                variant = variant,
                condition = condition,
                blocks = children,
                location = Location(
                    Position(openLineIndex + 1, 1),
                    Position(endLineIndex + 1, reader.endCol(endLineIndex)),
                ),
            )
        }

        // -------------------------------------------------------------------
        // Callout lists
        // -------------------------------------------------------------------

        /** A run of `<n> text` lines below a verbatim block forms a callout list. */
        private fun parseCalloutList(metadata: BlockMetadata?): ListBlock {
            val items = mutableListOf<ListItem>()
            while (!reader.eof) {
                val match = calloutItemRegex.matchEntire(reader.peek()) ?: break
                val lineIndex = reader.index
                reader.next()
                val marker = match.groupValues[1]
                val text = match.groupValues[2]
                val principal = inlineParser.parse(
                    text,
                    SegmentMap.ofLines(listOf(text), firstSourceLine = lineIndex + 1, startCol = marker.length + 2),
                )
                items += ListItem(
                    marker = marker,
                    principal = principal,
                    location = Location(
                        Position(lineIndex + 1, 1),
                        Position(lineIndex + 1, reader.endCol(lineIndex)),
                    ),
                )
            }
            return ListBlock(
                variant = ListVariant.CALLOUT,
                marker = items.first().marker,
                items = items,
                metadata = metadata,
                location = Location(items.first().location!!.start, items.last().location!!.end),
            )
        }

        // -------------------------------------------------------------------
        // Admonition paragraphs
        // -------------------------------------------------------------------

        private fun parseAdmonitionParagraph(match: MatchResult, metadata: BlockMetadata?): ParentBlock {
            val startLineIndex = reader.index
            reader.next()
            val label = match.groupValues[1]
            val firstLineText = match.groupValues[2]
            val continuation = mutableListOf<String>()
            while (!reader.eof && !reader.peek().isBlank() && !isStructuralLine(reader.peek())) {
                continuation.add(reader.next())
            }
            val lines = listOf(firstLineText) + continuation
            // The first logical line starts after "NOTE: "; continuations at col 1.
            val lineStarts = ArrayList<Int>(lines.size)
            val sourceLines = ArrayList<Int>(lines.size)
            val startCols = ArrayList<Int>(lines.size)
            var offset = 0
            lines.forEachIndexed { i, l ->
                lineStarts.add(offset)
                sourceLines.add(startLineIndex + 1 + i)
                startCols.add(if (i == 0) label.length + 3 else 1)
                offset += l.length + 1
            }
            val map = SegmentMap(lineStarts, sourceLines, startCols)
            val inlines = inlineParser.parse(lines.joinToString("\n"), map)
            val lastLineIndex = startLineIndex + lines.size - 1
            val location = Location(
                Position(startLineIndex + 1, 1),
                Position(lastLineIndex + 1, reader.endCol(lastLineIndex)),
            )
            val paragraph = LeafBlock(
                name = LeafBlockName.PARAGRAPH,
                form = LeafBlockForm.PARAGRAPH,
                inlines = inlines,
                location = location,
            )
            return ParentBlock(
                name = ParentBlockName.ADMONITION,
                variant = label.lowercase(),
                delimiter = null, // paragraph form: no delimiter (see ParentBlock KDoc)
                blocks = listOf(paragraph),
                metadata = metadata,
                location = location,
            )
        }

        // -------------------------------------------------------------------
        // Lists
        // -------------------------------------------------------------------

        /**
         * Parses a list and the lists nested in it. Nesting follows the
         * markers, not the indentation: an item whose marker differs from
         * this list's and from every enclosing list's ([ancestorMarkers])
         * starts a list nested in the current item, and an item with an
         * enclosing list's marker ends this list and continues that one.
         */
        fun parseList(metadata: BlockMetadata? = null, ancestorMarkers: List<String> = emptyList()): ListBlock {
            val items = mutableListOf<ListItem>()
            var marker: String? = null
            while (!reader.eof) {
                val line = reader.peek()
                if (line.isBlank()) {
                    // Blank lines between items continue the list.
                    var ahead = 1
                    while (reader.peekAt(ahead)?.isBlank() == true) ahead++
                    val nextLine = reader.peekAt(ahead) ?: break
                    if (nextLine == LIST_CONTINUATION && ancestorMarkers.isNotEmpty()) {
                        // A blank line before `+` attaches the block to the enclosing item.
                        reader.next()
                        break
                    }
                    if (listItemRegex.matchEntire(nextLine) == null && !isDListItemLine(nextLine)) break
                    repeat(ahead) { reader.next() }
                    continue
                }
                if (line == LIST_CONTINUATION && items.isNotEmpty()) {
                    // `+` alone attaches the following block to the current item.
                    reader.next()
                    val attached = parseAttachedBlocks()
                    if (attached.isEmpty()) continue // vacuous continuation
                    val last = items.removeAt(items.size - 1)
                    items += last.copy(
                        blocks = last.blocks + attached,
                        location = last.location?.let { Location(it.start, attached.last().location?.end ?: it.end) },
                    )
                    continue
                }
                if (isLineComment(line) && items.isNotEmpty()) {
                    reader.next() // a comment between items does not end the list
                    continue
                }
                val match = listItemRegex.matchEntire(line)
                if (match == null) {
                    // A description list item nests in the current item, unless it continues an enclosing list.
                    val term = dlistItemMatch(line)
                    if (term == null || items.isEmpty() || ancestorMarkers.any { it == term.groupValues[2] }) break
                    val nested = parseDList(null, ancestorMarkers + marker!!)
                    val last = items.removeAt(items.size - 1)
                    items += last.copy(
                        blocks = last.blocks + nested,
                        location = last.location?.let { Location(it.start, nested.location?.end ?: it.end) },
                    )
                    continue
                }
                val indent = match.groupValues[1].length
                val itemMarker = match.groupValues[2]
                if (marker == null) marker = itemMarker
                if (!isSameListMarker(itemMarker, marker)) {
                    if (ancestorMarkers.any { isSameListMarker(itemMarker, it) }) break // back to an enclosing list
                    val nested = parseList(ancestorMarkers = ancestorMarkers + marker)
                    val last = items.removeAt(items.size - 1)
                    items += last.copy(
                        blocks = last.blocks + nested,
                        location = last.location?.let { Location(it.start, nested.location?.end ?: it.end) },
                    )
                    continue
                }
                val lineIndex = reader.index
                reader.next()
                val principalLines = mutableListOf(
                    SourceSegment(lineIndex, indent + itemMarker.length + 2, match.groupValues[3]),
                )
                // The item text wraps onto the following lines until a blank
                // line, a continuation, another item or a new block. Leading
                // indentation of a wrapped line is not part of the text.
                while (!reader.eof) {
                    val wrapped = reader.peek()
                    if (wrapped.isBlank() || wrapped == LIST_CONTINUATION) break
                    if (isLineComment(wrapped)) {
                        reader.next()
                        continue
                    }
                    if (isStructuralLine(wrapped) || blockAttributeRegex.matches(wrapped) || isDListItemLine(wrapped)) break
                    val text = wrapped.trimStart()
                    principalLines += SourceSegment(reader.index, wrapped.length - text.length + 1, text)
                    reader.next()
                }
                val principal = inlineParser.parse(
                    principalLines.joinToString("\n") { it.text },
                    segmentMapOf(principalLines),
                )
                val lastLineIndex = principalLines.last().lineIndex
                items += ListItem(
                    marker = itemMarker,
                    principal = principal,
                    location = Location(
                        Position(lineIndex + 1, indent + 1),
                        Position(lastLineIndex + 1, reader.endCol(lastLineIndex)),
                    ),
                )
            }
            val resolvedMarker = marker ?: "*"
            return ListBlock(
                variant = if (resolvedMarker.startsWith(".") || resolvedMarker.first().isDigit()) {
                    ListVariant.ORDERED
                } else {
                    ListVariant.UNORDERED
                },
                marker = resolvedMarker,
                items = items,
                metadata = metadata,
                location = Location(
                    items.first().location!!.start,
                    items.last().location!!.end,
                ),
            )
        }

        /** Markers of one list are identical, except that explicit numbers (`1.`, `2.`) all match. */
        private fun isSameListMarker(a: String, b: String): Boolean =
            a == b || (a.first().isDigit() && b.first().isDigit())

        // -------------------------------------------------------------------
        // Description lists
        // -------------------------------------------------------------------

        /** The description list item match for [line], or null (a block macro such as `image::x[]` is none). */
        private fun dlistItemMatch(line: String): MatchResult? =
            dlistItemRegex.matchEntire(line)?.takeIf { !isLineComment(line) && blockMacroRegex.matchEntire(line) == null }

        private fun isDListItemLine(line: String): Boolean = dlistItemMatch(line) != null

        /**
         * The blocks after a `+` line (already read) that attach to the current list item. Comments
         * between the `+` and the block do not break the attachment; a comment block is kept in the
         * tree. Empty when nothing attaches (a blank line or a new item follows).
         */
        private fun parseAttachedBlocks(): List<Block> {
            val attached = mutableListOf<Block>()
            var attachedMetadata: BlockMetadata? = null
            while (!reader.eof) {
                val line = reader.peek()
                if (isLineComment(line)) {
                    reader.next()
                    continue
                }
                if (commentDelimiterRegex.matches(line)) {
                    attached += parseCommentBlock()
                    continue
                }
                // Block attribute lines (`[source]`, `[.role]`) belong to the attached block.
                val attribute = blockAttributeRegex.matchEntire(line) ?: break
                attachedMetadata = mergeMetadata(
                    attachedMetadata,
                    parseBlockAttributes(attribute.groupValues[1]).copy(location = lineLocation(reader.index)),
                )
                reader.next()
            }
            if (reader.eof || reader.peek().isBlank()) return attached
            val block: Block? = tryParseFencedCode(attachedMetadata)
                ?: tryParseDelimitedBlock(attachedMetadata)
                ?: reader.peek().takeUnless { it == LIST_CONTINUATION || isStructuralLine(it) || isDListItemLine(it) }
                    ?.let { parseParagraph(closingDelimiter = null, metadata = attachedMetadata, inList = true) }
            if (block != null) attached += block
            return attached
        }

        /**
         * Parses a description list and the lists nested in it. As in [parseList], an item with
         * another marker (`:::`, `;;`, or a bullet or number) starts a list nested in the current
         * item, unless the marker belongs to an enclosing list ([ancestorMarkers]).
         */
        private fun parseDList(metadata: BlockMetadata?, ancestorMarkers: List<String> = emptyList()): DListBlock {
            val items = mutableListOf<DListItem>()
            var marker: String? = null

            fun attach(blocks: List<Block>) {
                val last = items.removeAt(items.size - 1)
                items += last.copy(
                    blocks = last.blocks + blocks,
                    location = last.location?.let { Location(it.start, blocks.last().location?.end ?: it.end) },
                )
            }

            while (!reader.eof) {
                val line = reader.peek()
                if (line.isBlank()) {
                    // Blank lines between items, and before a nested list, continue the list.
                    var ahead = 1
                    while (reader.peekAt(ahead)?.isBlank() == true) ahead++
                    val nextLine = reader.peekAt(ahead) ?: break
                    if (nextLine == LIST_CONTINUATION && ancestorMarkers.isNotEmpty()) {
                        reader.next()
                        break
                    }
                    if (listItemRegex.matchEntire(nextLine) == null && !isDListItemLine(nextLine)) break
                    repeat(ahead) { reader.next() }
                    continue
                }
                if (line == LIST_CONTINUATION && items.isNotEmpty()) {
                    reader.next()
                    val attached = parseAttachedBlocks()
                    if (attached.isNotEmpty()) attach(attached)
                    continue
                }
                if (isLineComment(line) && items.isNotEmpty()) {
                    reader.next()
                    continue
                }
                val listItem = listItemRegex.matchEntire(line)
                if (listItem != null) {
                    if (items.isEmpty() || ancestorMarkers.any { isSameListMarker(listItem.groupValues[2], it) }) break
                    attach(listOf(parseList(ancestorMarkers = ancestorMarkers + marker!!)))
                    continue
                }
                val match = dlistItemMatch(line) ?: break
                val itemMarker = match.groupValues[2]
                if (marker == null) marker = itemMarker
                if (itemMarker != marker) {
                    if (itemMarker in ancestorMarkers) break // back to an enclosing list
                    attach(listOf(parseDList(null, ancestorMarkers + marker)))
                    continue
                }
                val termLineIndex = reader.index
                reader.next()
                // MatchGroup.range is not available on every target: the columns follow from the line.
                val termStart = line.length - line.trimStart().length
                val termText = match.groupValues[1]
                val term = inlineParser.parse(
                    termText,
                    SegmentMap.ofLines(listOf(termText), firstSourceLine = termLineIndex + 1, startCol = termStart + 1),
                )
                val principalLines = mutableListOf<SourceSegment>()
                match.groupValues[3].takeIf { it.isNotEmpty() }
                    ?.let { principalLines += SourceSegment(termLineIndex, line.length - it.length + 1, it) }
                if (principalLines.isEmpty()) {
                    // The description may start on a later line; a list or a term there is not text.
                    var ahead = 0
                    while (reader.peekAt(ahead)?.isBlank() == true) ahead++
                    val first = reader.peekAt(ahead)
                    if (first != null && !endsDListText(first)) repeat(ahead) { reader.next() }
                }
                // The text wraps onto the following lines, as in a list item.
                while (!reader.eof) {
                    val wrapped = reader.peek()
                    if (wrapped.isBlank()) break
                    if (isLineComment(wrapped)) {
                        reader.next()
                        continue
                    }
                    if (endsDListText(wrapped)) break
                    val text = wrapped.trimStart()
                    principalLines += SourceSegment(reader.index, wrapped.length - text.length + 1, text)
                    reader.next()
                }
                val principal = if (principalLines.isEmpty()) {
                    emptyList()
                } else {
                    inlineParser.parse(principalLines.joinToString("\n") { it.text }, segmentMapOf(principalLines))
                }
                val lastLineIndex = principalLines.lastOrNull()?.lineIndex ?: termLineIndex
                // A term without a description shares the description of the term after it.
                val shared = items.lastOrNull()?.takeIf { it.principal.isEmpty() && it.blocks.isEmpty() }
                if (shared != null) items.removeAt(items.size - 1)
                items += DListItem(
                    marker = itemMarker,
                    terms = (shared?.terms ?: emptyList()) + listOf(term),
                    principal = principal,
                    location = Location(
                        shared?.location?.start ?: Position(termLineIndex + 1, termStart + 1),
                        Position(lastLineIndex + 1, reader.endCol(lastLineIndex)),
                    ),
                )
            }
            return DListBlock(
                marker = marker ?: "::",
                items = items,
                metadata = metadata,
                location = Location(items.first().location!!.start, items.last().location!!.end),
            )
        }

        /** True when [line] cannot be text of a description: a continuation, a new item or a new block. */
        private fun endsDListText(line: String): Boolean =
            line == LIST_CONTINUATION || isStructuralLine(line) || blockAttributeRegex.matches(line) || isDListItemLine(line)

        // -------------------------------------------------------------------
        // Paragraphs
        // -------------------------------------------------------------------

        /**
         * What ends a paragraph without a blank line. Outside a list only a block delimiter or a
         * preprocessor directive does: a line that looks like a list item, a heading or a break
         * is text of the paragraph (as in Asciidoctor). In a list, the next item also ends it.
         */
        private fun interruptsParagraph(line: String, inList: Boolean): Boolean =
            if (inList) {
                line == LIST_CONTINUATION || isStructuralLine(line) || isDListItemLine(line)
            } else {
                isDelimiterLine(line) || tableDelimiterRegex.matches(line) || fencedCodeRegex.matches(line) ||
                    commentDelimiterRegex.matches(line) || isDirectiveLine(line)
            }

        private fun parseParagraph(closingDelimiter: String?, metadata: BlockMetadata? = null, inList: Boolean = false): LeafBlock {
            val startLineIndex = reader.index
            val lines = mutableListOf<SourceSegment>()
            while (!reader.eof) {
                val line = reader.peek()
                if (line.isBlank()) break
                if (closingDelimiter != null && line == closingDelimiter) break
                if (lines.isNotEmpty() && interruptsParagraph(line, inList)) break
                // The first line always belongs to the paragraph: the caller chose to parse one here.
                if (lines.isNotEmpty() && blockAttributeRegex.matchEntire(line) != null) break
                // A line comment inside a paragraph is dropped; the paragraph continues.
                if (!isLineComment(line)) lines += SourceSegment(reader.index, 1, line)
                reader.next()
            }
            val logical = lines.joinToString("\n") { it.text }
            val lastLineIndex = lines.lastOrNull()?.lineIndex ?: startLineIndex
            val style = metadata?.positional?.firstOrNull()
            // `[source]`, `[listing]` or `[literal]` on a paragraph, or a paragraph whose first line
            // is indented: the text is kept as it is, no inline markup.
            val indented = style.isNullOrEmpty() && lines.isNotEmpty() && (lines[0].text[0] == ' ' || lines[0].text[0] == '\t')
            val verbatimName = if (indented) LeafBlockName.LITERAL else verbatimParagraphStyles[style]
            if (verbatimName != null && lines.isNotEmpty()) {
                // The indentation all lines of a literal paragraph share is not part of its text.
                val indent = if (indented) lines.minOf { it.text.length - it.text.trimStart(' ', '\t').length } else 0
                val text = lines.joinToString("\n") { it.text.substring(indent) }
                return LeafBlock(
                    name = verbatimName,
                    form = if (indented) LeafBlockForm.INDENTED else LeafBlockForm.PARAGRAPH,
                    inlines = listOf(
                        InlineText(
                            value = text,
                            location = Location(
                                Position(lines.first().lineIndex + 1, 1 + indent),
                                Position(lastLineIndex + 1, reader.endCol(lastLineIndex)),
                            ),
                        ),
                    ),
                    metadata = metadata,
                    location = Location(
                        Position(startLineIndex + 1, 1),
                        Position(lastLineIndex + 1, reader.endCol(lastLineIndex)),
                    ),
                )
            }
            val subs = blockSubs(metadata, InlineSubstitutions.NORMAL)
            val inlines = if (subs == null) {
                inlineParser.parse(logical, segmentMapOf(lines))
            } else {
                inlineParser.parse(logical, segmentMapOf(lines), subs)
            }
            return LeafBlock(
                name = if (style == "verse") LeafBlockName.VERSE else LeafBlockName.PARAGRAPH,
                form = LeafBlockForm.PARAGRAPH,
                inlines = inlines,
                metadata = metadata,
                location = Location(
                    Position(startLineIndex + 1, 1),
                    Position(lastLineIndex + 1, reader.endCol(lastLineIndex)),
                ),
            )
        }

        /** Maps the `\n`-joined [segments] back to their source lines and columns. */
        private fun segmentMapOf(segments: List<SourceSegment>): SegmentMap {
            val lineStarts = ArrayList<Int>(segments.size)
            var offset = 0
            segments.forEach { segment ->
                lineStarts.add(offset)
                offset += segment.text.length + 1 // the joining '\n'
            }
            return SegmentMap(lineStarts, segments.map { it.lineIndex + 1 }, segments.map { it.startCol })
        }

        // -------------------------------------------------------------------
        // Metadata helpers
        // -------------------------------------------------------------------

        private fun lineLocation(lineIndex: Int): Location =
            Location(Position(lineIndex + 1, 1), Position(lineIndex + 1, reader.endCol(lineIndex)))

        private fun mergeMetadata(base: BlockMetadata?, addition: BlockMetadata): BlockMetadata {
            if (base == null) return addition
            return BlockMetadata(
                // A later attribute line sets the slots it fills; the others keep their value.
                positional = List(maxOf(base.positional.size, addition.positional.size)) { slot ->
                    addition.positional.getOrNull(slot)?.takeIf { it.isNotEmpty() } ?: base.positional.getOrElse(slot) { "" }
                },
                named = base.named + addition.named,
                id = addition.id ?: base.id,
                roles = base.roles + addition.roles,
                options = base.options + addition.options,
                title = addition.title ?: base.title,
                location = when {
                    base.location == null -> addition.location
                    addition.location == null -> base.location
                    else -> Location(base.location.start, addition.location.end)
                },
            )
        }

        /** Splits an attrlist on commas, keeping commas inside `"..."` values intact. */
        private fun splitAttributeList(raw: String): List<String> {
            val parts = mutableListOf<String>()
            val current = StringBuilder()
            var inQuotes = false
            for (ch in raw) {
                when {
                    ch == '"' -> {
                        inQuotes = !inQuotes
                        current.append(ch)
                    }
                    ch == ',' && !inQuotes -> {
                        parts += current.toString()
                        current.clear()
                    }
                    else -> current.append(ch)
                }
            }
            parts += current.toString()
            return parts
        }

        /**
         * Parses the inside of a `[...]` attribute line: positional and named
         * attributes, plus the `style#id.role%option` shorthand in the first
         * positional slot.
         */
        /** `[title="Text"]` is the long form of a `.Text` line: the value becomes the block title. */
        private fun withNamedTitle(metadata: BlockMetadata, line: String, lineIndex: Int): BlockMetadata {
            val text = metadata.named["title"]?.takeIf { it.isNotEmpty() } ?: return metadata
            val column = line.indexOf(text).takeIf { it >= 0 } ?: 0
            val title = inlineParser.parse(text, SegmentMap.ofLines(listOf(text), firstSourceLine = lineIndex + 1, startCol = column + 1))
            return metadata.copy(named = metadata.named - "title", title = title)
        }

        /** [value] with every `{name}` of a defined document attribute replaced by its value. */
        private fun withAttributeValues(value: String): String {
            if ('{' !in value) return value
            return escapableAttributeReferenceRegex.replace(value) { reference ->
                if (reference.value.startsWith("\\")) reference.value else inlineParser.attributes[reference.groupValues[1]] ?: reference.value
            }
        }

        /** An attribute value without the `"` or `'` pair around it. */
        private fun unquoted(value: String): String =
            if (value.length >= 2 && value.first() == '\'' && value.last() == '\'') value.substring(1, value.length - 1) else value.removeSurrounding("\"")

        private fun parseBlockAttributes(raw: String): BlockMetadata {
            if (raw.isBlank()) return BlockMetadata()
            if (raw.startsWith("[")) {
                // Block anchor: the inside of `[[id]]` or `[[id,reference text]]`.
                val inner = raw.substring(1, raw.length - 1)
                val id = inner.substringBefore(',').trim()
                // Not a valid id (it has a space, say): the line is an attribute list with this text as its style.
                if (!blockIdRegex.matches(id)) return BlockMetadata(positional = listOf(raw))
                val reftext = inner.substringAfter(',', "").trim()
                return BlockMetadata(
                    id = id,
                    named = if (reftext.isEmpty()) emptyMap() else mapOf("reftext" to reftext),
                )
            }
            val positional = mutableListOf<String>()
            val named = LinkedHashMap<String, String>()
            splitAttributeList(raw).forEach { part ->
                val trimmed = part.trim()
                if (trimmed.isEmpty()) {
                    // An empty slot keeps its place, so that `[source,rust,,x]` has `x` in the fourth.
                    positional += ""
                    return@forEach
                }
                val eq = trimmed.indexOf('=')
                if (eq > 0) {
                    named[trimmed.substring(0, eq).trim()] = withAttributeValues(unquoted(trimmed.substring(eq + 1).trim()))
                } else {
                    positional += withAttributeValues(unquoted(trimmed))
                }
            }

            while (positional.isNotEmpty() && positional.last().isEmpty()) positional.removeAt(positional.size - 1)

            var id: String? = null
            val roles = mutableListOf<String>()
            val options = mutableListOf<String>()
            // The shorthand is not read from a first slot with a space in it: that text is the style.
            if (positional.isNotEmpty() && ' ' !in positional[0] && positional[0].any { it == '#' || it == '.' || it == '%' }) {
                val shorthand = positional.removeAt(0)
                val style = StringBuilder()
                val current = StringBuilder()
                var mode = 's'
                fun flush() {
                    val value = current.toString()
                    current.clear()
                    if (value.isEmpty()) return
                    when (mode) {
                        's' -> style.append(value)
                        '#' -> id = value
                        '.' -> roles += value
                        '%' -> options += value
                    }
                }
                for (ch in shorthand) {
                    if (ch == '#' || ch == '.' || ch == '%') {
                        flush()
                        mode = ch
                    } else {
                        current.append(ch)
                    }
                }
                flush()
                if (style.isNotEmpty() || positional.isNotEmpty()) positional.add(0, style.toString())
            }
            // `role` and `options` (or `opts`) are the long forms of `.role` and `%option`.
            named.remove("role")?.split(' ', '\t')?.filter { it.isNotEmpty() }?.forEach { if (it !in roles) roles += it }
            (listOfNotNull(named.remove("options"), named.remove("opts"))).forEach { list ->
                list.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { if (it !in options) options += it }
            }
            // `style=name` names the first slot; it wins over a style in the same list.
            named.remove("style")?.takeIf { it.isNotEmpty() }?.let { if (positional.isEmpty()) positional += it else positional[0] = it }
            // `[id=name]` is the long form of `[#name]`.
            named.remove("id")?.takeIf { it.isNotEmpty() }?.let { if (id == null) id = it }
            return BlockMetadata(
                positional = positional,
                named = named,
                id = id,
                roles = roles,
                options = options,
            )
        }
    }
}

/** One cell as it appears on a single table line: span spec, text start col, raw text. */
private data class TableLineCell(
    val colSpan: Int,
    val rowSpan: Int,
    val repeat: Int,
    val alignment: TableColumnAlignment?,
    val style: TableCellStyle?,
    val startCol: Int,
    val text: String,
)

/**
 * A table cell being accumulated across source lines (a cell's content
 * continues on following lines that do not start with `|`).
 */
/** One line of inline content: its 0-based source line, 1-based start column and text. */
private class SourceSegment(val lineIndex: Int, val startCol: Int, val text: String)

private class PendingTableCell(
    private val spec: TableLineCell,
    val startLineOrdinal: Int,
) {
    private val sourceLines = mutableListOf<Int>() // 0-based
    private val startCols = mutableListOf<Int>() // 1-based
    private val texts = mutableListOf<String>()

    fun addSegment(lineIndex: Int, startCol: Int, text: String) {
        sourceLines += lineIndex
        startCols += startCol
        texts += text
    }

    /** Trims the segments and inline-parses the joined content. */
    fun toCell(inlineParser: AsgInlineParser): TableCell {
        data class Segment(val sourceLine: Int, val startCol: Int, val text: String)

        val segments = texts.mapIndexedNotNull { index, raw ->
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                null
            } else {
                val leading = raw.indexOf(trimmed.first())
                Segment(sourceLines[index] + 1, startCols[index] + leading, trimmed)
            }
        }
        if (segments.isEmpty()) {
            return TableCell(
                inlines = emptyList(),
                colSpan = spec.colSpan,
                rowSpan = spec.rowSpan,
                alignment = spec.alignment,
                style = spec.style,
            )
        }
        val lineStarts = ArrayList<Int>(segments.size)
        var offset = 0
        segments.forEach { segment ->
            lineStarts.add(offset)
            offset += segment.text.length + 1 // the joining '\n'
        }
        val map = SegmentMap(lineStarts, segments.map { it.sourceLine }, segments.map { it.startCol })
        val inlines = inlineParser.parse(segments.joinToString("\n") { it.text }, map)
        val last = segments.last()
        return TableCell(
            inlines = inlines,
            colSpan = spec.colSpan,
            rowSpan = spec.rowSpan,
            alignment = spec.alignment,
            style = spec.style,
            location = Location(
                Position(segments.first().sourceLine, segments.first().startCol),
                Position(last.sourceLine, last.startCol + last.text.length - 1),
            ),
        )
    }
}
