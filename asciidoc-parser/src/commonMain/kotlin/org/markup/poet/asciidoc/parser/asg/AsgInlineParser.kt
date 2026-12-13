package org.markup.poet.asciidoc.parser.asg

import org.markup.poet.asciidoc.asg.Inline
import org.markup.poet.asciidoc.asg.InlineMacro
import org.markup.poet.asciidoc.asg.InlineRaw
import org.markup.poet.asciidoc.asg.InlineRef
import org.markup.poet.asciidoc.asg.InlineReplacement
import org.markup.poet.asciidoc.asg.InlineSpan
import org.markup.poet.asciidoc.asg.InlineText
import org.markup.poet.asciidoc.asg.Location
import org.markup.poet.asciidoc.asg.Position
import org.markup.poet.asciidoc.asg.RefVariant
import org.markup.poet.asciidoc.asg.SpanForm
import org.markup.poet.asciidoc.asg.SpanVariant

/**
 * Maps offsets in a logical inline string (block lines joined with `\n`) back
 * to 1-based, end-inclusive source positions.
 *
 * @param lineStarts logical offset at which each source line begins
 * @param sourceLines the source line numbers corresponding to [lineStarts]
 * @param startCols the 1-based source column of each line's first logical char
 */
class SegmentMap(
    private val lineStarts: List<Int>,
    private val sourceLines: List<Int>,
    private val startCols: List<Int>,
) {
    fun position(offset: Int): Position {
        var index = lineStarts.indexOfLast { it <= offset }
        if (index < 0) index = 0
        return Position(
            line = sourceLines[index],
            col = startCols[index] + (offset - lineStarts[index]),
        )
    }

    companion object {
        /** Map for a run of whole source lines starting at [firstSourceLine], each starting at column [startCol]. */
        fun ofLines(lines: List<String>, firstSourceLine: Int, startCol: Int = 1): SegmentMap {
            val lineStarts = ArrayList<Int>(lines.size)
            val sourceLines = ArrayList<Int>(lines.size)
            val startCols = ArrayList<Int>(lines.size)
            var offset = 0
            lines.forEachIndexed { i, line ->
                lineStarts.add(offset)
                sourceLines.add(firstSourceLine + i)
                startCols.add(startCol)
                offset += line.length + 1 // the joining '\n'
            }
            return SegmentMap(lineStarts, sourceLines, startCols)
        }
    }
}

/**
 * Parses inline markup within one logical string (a paragraph's lines joined
 * with `\n`), producing spans with locations that include their delimiters.
 * Plain runs coalesce into single [InlineText] nodes, `\n` included.
 *
 * With [attributes], `{name}` references to defined document attributes are
 * substituted (the resulting text node keeps the reference's source span);
 * undefined references stay literal text.
 */
class AsgInlineParser(
    internal val attributes: Map<String, String> = emptyMap(),
) {

    private val spanDelimiters = mapOf(
        '*' to SpanVariant.STRONG,
        '_' to SpanVariant.EMPHASIS,
        '`' to SpanVariant.CODE,
        '#' to SpanVariant.MARK,
    )

    /** Single-character sub/superscript delimiters (no-space content rule). */
    private val subSupDelimiters = mapOf(
        '~' to SpanVariant.SUBSCRIPT,
        '^' to SpanVariant.SUPERSCRIPT,
    )

    /** Bare URL schemes are autolink territory, not inline macros. */
    private val excludedMacroNames = setOf("http", "https", "ftp", "irc", "mailto")

    /** Macros whose bracketed part is raw content, never split on commas. */
    private val rawContentMacroNames = setOf("stem", "latexmath", "asciimath", "footnote")

    private val autolinkSchemes = listOf("https://", "http://", "ftp://", "irc://")

    private val attributeNameRegex = Regex("""^[A-Za-z0-9_][A-Za-z0-9_-]*$""")

    /** Above zero while the text of a link is parsed. */
    private var linkTextDepth = 0

    fun parse(text: String, map: SegmentMap): List<Inline> = parseRange(text, 0, text.length, map)

    /**
     * The substitutions a `pass:` macro asks for (`pass:q,a[...]`). Set while its content
     * is parsed; `null` in normal text, where every substitution applies.
     */
    private class PassSubs(
        val specialChars: Boolean,
        val quotes: Boolean,
        val attributes: Boolean,
        val replacements: Boolean,
        val macros: Boolean,
        /** Whether `+x+` and `pass:[]` are read. Never inside a `pass:` macro. */
        val passthroughs: Boolean = false,
    )

    /**
     * Parses the text of a block that has a `subs` attribute: only the substitutions in [subs]
     * apply. Without special character substitution the text becomes raw (passthrough) nodes.
     */
    fun parse(text: String, map: SegmentMap, subs: InlineSubstitutions): List<Inline> {
        val outer = passSubs
        passSubs = PassSubs(
            specialChars = subs.specialChars,
            quotes = subs.quotes,
            attributes = subs.attributes,
            replacements = subs.replacements,
            macros = subs.macros,
            passthroughs = subs.macros,
        )
        try {
            return parseRange(text, 0, text.length, map)
        } finally {
            passSubs = outer
        }
    }

    private var passSubs: PassSubs? = null

    /** A passthrough in the source: where it ends, where its content is, and what becomes of the content. */
    private class Passthrough(
        val end: Int,
        val contentStart: Int,
        val contentEnd: Int,
        /** `true`: the content reaches the output as it is (`+++`, `pass:[]`). `false`: literal text (`+`, `++`). */
        val raw: Boolean,
        /** Substitution names of a `pass:` macro, `null` for the plus forms. */
        val subs: String? = null,
    )

    /**
     * The passthrough that starts at [index], or null: `+++raw+++`, `++literal++`,
     * `+literal+` (constrained, at word boundaries) or `pass:subs[content]`.
     */
    private fun passthroughAt(text: String, index: Int, to: Int): Passthrough? {
        if (text[index] == '+') {
            if (text.startsWith("+++", index)) {
                val close = text.indexOf("+++", index + 3)
                if (close > index + 3 && close + 3 <= to) return Passthrough(close + 3, index + 3, close, raw = true)
                return null
            }
            if (text.startsWith("++", index)) {
                val close = text.indexOf("++", index + 2)
                if (close > index + 2 && close + 2 <= to) return Passthrough(close + 2, index + 2, close, raw = false)
                return null
            }
            // Constrained: not after a word character, content starts and ends without a space.
            if (index > 0 && (text[index - 1].isWordChar() || text[index - 1] == '+')) return null
            val contentStart = index + 1
            if (contentStart >= to || text[contentStart].isWhitespace() || text[contentStart] == '+') return null
            var j = contentStart + 1
            while (j < to) {
                if (text[j] == '+' && !text[j - 1].isWhitespace() && (j + 1 >= to || !text[j + 1].isWordChar())) {
                    return Passthrough(j + 1, contentStart, j, raw = false)
                }
                j++
            }
            return null
        }
        if (!text.startsWith("pass:", index)) return null
        if (index > 0 && text[index - 1].isWordChar()) return null
        var j = index + 5
        while (j < to && (text[j].isLetter() || text[j] == ',')) j++
        if (j >= to || text[j] != '[') return null
        val subs = text.substring(index + 5, j)
        var close = j + 1
        while (close < to && (text[close] != ']' || text[close - 1] == '\\')) close++
        if (close >= to) return null
        return Passthrough(close + 1, j + 1, close, raw = true, subs = subs)
    }

    /** The nodes for a `pass:` macro or `+++` passthrough found at [start]. */
    private fun passthroughInlines(text: String, start: Int, pass: Passthrough, map: SegmentMap): List<Inline> {
        val content = text.substring(pass.contentStart, pass.contentEnd).replace("\\]", "]")
        if (content.isEmpty()) return emptyList()
        val location = Location(map.position(start), map.position(pass.end - 1))
        val names = pass.subs.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (names.isEmpty()) return listOf(InlineRaw(InlineRaw.PASSTHROUGH, content, location))
        val normal = "n" in names || "normal" in names
        val subs = PassSubs(
            specialChars = normal || names.any { it == "c" || it == "specialchars" || it == "v" || it == "verbatim" },
            quotes = normal || names.any { it == "q" || it == "quotes" },
            attributes = normal || names.any { it == "a" || it == "attributes" },
            replacements = normal || names.any { it == "r" || it == "replacements" },
            macros = normal || names.any { it == "m" || it == "macros" },
        )
        // Parsed in place so that locations stay right; an escaped `]` shifts what follows it by one column.
        val source = text.substring(0, pass.contentStart) + content
        val outer = passSubs
        passSubs = subs
        try {
            return parseRange(source, pass.contentStart, source.length, map)
        } finally {
            passSubs = outer
        }
    }

    private fun parseRange(
        text: String,
        from: Int,
        to: Int,
        map: SegmentMap,
        inCode: Boolean = false,
    ): List<Inline> {
        val inlines = mutableListOf<Inline>()
        val plain = StringBuilder()
        var plainStart = -1
        var i = from

        val subs = passSubs
        val quotes = subs == null || subs.quotes
        val macros = subs == null || subs.macros
        val replacements = subs == null || subs.replacements

        fun flushPlain(end: Int = i) {
            if (plain.isNotEmpty()) {
                val location = Location(map.position(plainStart), map.position(end - 1))
                // Passthrough content is raw unless its special characters are to be escaped.
                inlines += if (subs != null && !subs.specialChars) {
                    InlineRaw(InlineRaw.PASSTHROUGH, plain.toString(), location)
                } else {
                    InlineText(value = plain.toString(), location = location)
                }
                plain.clear()
                plainStart = -1
            }
        }

        /**
         * A typographic replacement: the source characters [start] until [end] stand for [value].
         * The parser reports it as a node and leaves the choice of text to whoever reads the tree.
         */
        fun replace(start: Int, end: Int, value: String) {
            flushPlain(start)
            inlines += InlineReplacement(text.substring(start, end), value, Location(map.position(start), map.position(end - 1)))
            i = end
        }

        fun consume(parsed: Pair<Inline, Int>) {
            flushPlain()
            inlines += parsed.first
            i = parsed.second
        }

        while (i < to) {
            val c = text[i]
            val passthroughs = subs == null || subs.passthroughs
            if (passthroughs && (c == '+' || c == 'p')) {
                val pass = passthroughAt(text, i, to)
                if (pass != null) {
                    if (pass.raw) {
                        flushPlain()
                        inlines += passthroughInlines(text, i, pass, map)
                    } else {
                        // Literal text: no markup, no replacements.
                        if (plain.isEmpty()) plainStart = i
                        plain.append(text, pass.contentStart, pass.contentEnd)
                    }
                    i = pass.end
                    continue
                }
            }
            if (passthroughs && c == '\\' && i + 1 < to && (text[i + 1] == '+' || text[i + 1] == 'p') &&
                passthroughAt(text, i + 1, to) != null
            ) {
                // An escaped passthrough: the marks stay as text, what is between them is parsed as usual.
                if (plain.isEmpty()) plainStart = i
                var end = i + 1
                if (text[end] == '+') {
                    while (end < to && text[end] == '+') end++
                } else {
                    end += 5
                }
                plain.append(text, i + 1, end)
                i = end
                continue
            }
            if (!quotes) {
                // No span markup here; fall through to the other substitutions.
            } else if (c == '\\' && i + 1 < to &&
                (spanDelimiters.containsKey(text[i + 1]) || subSupDelimiters.containsKey(text[i + 1]) || text[i + 1] == '{')
            ) {
                if (plain.isEmpty()) plainStart = i
                plain.append(text[i + 1])
                i += 2
                continue
            }
            if (replacements && c == '\\' && i + 1 < to) {
                // A backslash keeps a typographic replacement from happening.
                val escaped = replacementAt(text, i + 1, to)
                if (escaped != null) {
                    if (plain.isEmpty()) plainStart = i
                    plain.append(text, i + 1, i + 1 + escaped.length)
                    i += 1 + escaped.length
                    continue
                }
                // `it\'s`: the apostrophe stays straight and the backslash goes.
                if (text[i + 1] == '\'' && i > from && i + 2 < to && text[i - 1].isLetterOrDigit() && text[i + 2].isLetter()) {
                    if (plain.isEmpty()) plainStart = i
                    plain.append('\'')
                    i += 2
                    continue
                }
            }
            val variant = spanDelimiters[c]
            if (quotes && variant != null) {
                val span = tryParseSpan(text, i, to, c, variant, map, inCode)
                if (span != null) {
                    consume(span)
                    continue
                }
            }
            val subSupVariant = subSupDelimiters[c]
            if (quotes && subSupVariant != null && !inCode) {
                val span = tryParseSubSup(text, i, to, c, subSupVariant, map)
                if (span != null) {
                    consume(span)
                    continue
                }
            }
            if (macros && c == '\\' && !inCode && i + 1 < to) {
                // An escaped cross-reference or macro stays as written, without the backslash.
                val escapedEnd = when {
                    text[i + 1] == '<' -> tryParseXref(text, i + 1, to, map)?.second
                    text[i + 1].isLetter() && (i == from || !text[i - 1].isLetterOrDigit()) &&
                        !text.startsWith("link:", i + 1) && tryParseAutolink(text, i + 1, to, map, inCode) == null ->
                        (tryParseXrefMacro(text, i + 1, to, map, inCode) ?: tryParseInlineMacro(text, i + 1, to, map))?.second
                    else -> null
                }
                if (escapedEnd != null) {
                    if (plain.isEmpty()) plainStart = i
                    plain.append(text, i + 1, escapedEnd)
                    i = escapedEnd
                    continue
                }
            }
            if (macros && c == '<' && !inCode) {
                val xref = tryParseXref(text, i, to, map)
                if (xref != null) {
                    consume(xref)
                    continue
                }
            }
            if (c == '{' && (subs == null || subs.attributes)) {
                val reference = tryParseAttributeReference(text, i, to, map)
                if (reference != null) {
                    flushPlain()
                    inlines += reference.first
                    i = reference.second
                    continue
                }
            }
            if (macros && c.isLetter() && (i == from || !text[i - 1].isLetterOrDigit())) {
                // The text of a link holds no link of its own.
                val autolink = if (linkTextDepth == 0) tryParseAutolink(text, i, to, map, inCode) else null
                if (autolink != null) {
                    consume(autolink)
                    continue
                }
                val link = if (linkTextDepth == 0) tryParseLinkMacro(text, i, to, map, inCode) ?: tryParseMailtoMacro(text, i, to, map, inCode) else null
                if (link != null) {
                    consume(link)
                    continue
                }
                val xrefMacro = if (!inCode) tryParseXrefMacro(text, i, to, map, inCode) else null
                if (xrefMacro != null) {
                    consume(xrefMacro)
                    continue
                }
                val macro = if (!inCode) tryParseInlineMacro(text, i, to, map) else null
                if (macro != null) {
                    consume(macro)
                    continue
                }
            }
            if (replacements && c == '-' && text.startsWith("--", i)) {
                val before = if (i > from) text[i - 1] else null
                val after = if (i + 2 < to) text[i + 2] else null
                if ((before == null || before == ' ' || before == '\n') && (after == null || after == ' ' || after == '\n')) {
                    // ` -- `: an em dash between thin spaces, which replace the spaces around it.
                    val spaceBefore = before != null && plain.isNotEmpty() && plain.last() == before
                    if (spaceBefore) plain.setLength(plain.length - 1)
                    replace(if (spaceBefore) i - 1 else i, if (after != null) i + 3 else i + 2, "\u2009\u2014\u2009")
                    continue
                }
                if (before != null && after != null && before.isWordChar() && after.isWordChar()) {
                    // `word--word`: an em dash the line may break after.
                    replace(i, i + 2, "\u2014\u200B")
                    continue
                }
            }
            if (replacements && c == '\'' && i > from && i + 1 < to && text[i - 1].isLetterOrDigit() && text[i + 1].isLetter()) {
                replace(i, i + 1, "\u2019")
                continue
            }
            val replacement = if (replacements) replacementAt(text, i, to) else null
            if (replacement != null && replacement.symbol != null) {
                replace(i, i + replacement.length, replacement.symbol)
                continue
            }
            if (plain.isEmpty()) plainStart = i
            plain.append(c)
            i++
        }
        flushPlain()
        return mergeAdjacentText(inlines)
    }

    /**
     * Substitutes `{name}` when the attribute is defined. Attribute
     * substitution precedes inline formatting, so markup in the value
     * (`:lp: *live preview*`, `:gh: icon:github[]`) is parsed like inline
     * source. A plain value yields one text node whose value is the attribute
     * value; every produced node's location spans the reference in the source.
     */
    /** A typographic replacement pattern in the source: its [length] and the [symbol] it becomes. */
    private class Replacement(val length: Int, val symbol: String?)

    /**
     * The typographic replacement whose pattern starts at [index]: `(C)`, `(R)`,
     * `(TM)`, `...` and the arrows `->`, `=>`, `<-`, `<=`. `--` is reported
     * without a symbol, because what it becomes depends on the characters
     * around it; it is listed here so that `\--` is recognised as escaped.
     */
    private fun replacementAt(text: String, index: Int, to: Int): Replacement? {
        fun at(pattern: String) = index + pattern.length <= to && text.startsWith(pattern, index)
        return when (text[index]) {
            '(' -> when {
                at("(C)") -> Replacement(3, "\u00A9")
                at("(R)") -> Replacement(3, "\u00AE")
                at("(TM)") -> Replacement(4, "\u2122")
                else -> null
            }
            '.' -> if (at("...")) Replacement(3, "\u2026") else null
            '-' -> when {
                at("->") -> Replacement(2, "\u2192")
                at("--") -> Replacement(2, null)
                else -> null
            }
            '=' -> if (at("=>")) Replacement(2, "\u21D2") else null
            '<' -> when {
                at("<-") -> Replacement(2, "\u2190")
                at("<=") -> Replacement(2, "\u21D0")
                else -> null
            }
            else -> null
        }
    }

    private fun Char.isWordChar(): Boolean = isLetterOrDigit() || this == '_'

    /**
     * Joins neighbouring text nodes into one. A resolved attribute reference in
     * running text yields text next to text; the ASG has one node for it.
     */
    private fun mergeAdjacentText(inlines: List<Inline>): List<Inline> {
        if (inlines.size < 2) return inlines
        val merged = ArrayList<Inline>(inlines.size)
        for (inline in inlines) {
            val previous = merged.lastOrNull()
            if (inline is InlineText && previous is InlineText) {
                val start = previous.location?.start
                val end = inline.location?.end
                merged[merged.size - 1] = InlineText(
                    value = previous.value + inline.value,
                    location = if (start != null && end != null) Location(start, end) else previous.location,
                )
            } else {
                merged += inline
            }
        }
        return merged
    }

    private fun tryParseAttributeReference(
        text: String,
        start: Int,
        to: Int,
        map: SegmentMap,
    ): Pair<List<Inline>, Int>? {
        val close = text.indexOf('}', start + 1)
        if (close < 0 || close >= to) return null
        val name = text.substring(start + 1, close)
        if (!attributeNameRegex.matches(name)) return null
        val location = Location(map.position(start), map.position(close))
        val value = attributes[name] ?: run {
            // Not set in the document: one of the attributes every document has.
            val builtIn = builtInAttributes[name] ?: return null
            val nodes = when {
                builtIn.isEmpty() -> emptyList()
                name in rawBuiltInAttributes -> listOf(InlineRaw(InlineRaw.PASSTHROUGH, builtIn, location))
                else -> listOf(InlineText(value = builtIn, location = location))
            }
            return nodes to (close + 1)
        }
        if (value.isEmpty()) return emptyList<Inline>() to (close + 1) // set, without a value
        val plain = listOf(InlineText(value = value, location = location))
        if (value.none { it in valueMarkupChars }) return plain to (close + 1)

        // The value is parsed without its own name defined, so a self-referencing
        // attribute cannot recurse.
        val valueParser = AsgInlineParser(attributes - name)
        valueParser.passSubs = passSubs // the value gets the substitutions of the text it is in
        val parsed = valueParser
            .parse(value, SegmentMap.ofLines(value.split('\n'), firstSourceLine = 1))
        val nodes = if (parsed.size == 1 && parsed[0] is InlineText) plain else parsed.map { relocate(it, location) }
        return nodes to (close + 1)
    }

    /**
     * The attributes Asciidoctor defines for every document: characters that are hard to
     * write because they are markup, and `authorcount`, which is 0 without an author line.
     * A document attribute of the same name wins.
     */
    private val builtInAttributes = mapOf(
        "empty" to "", "blank" to "", "sp" to " ", "nbsp" to "\u00A0", "zwsp" to "\u200B", "wj" to "\u2060",
        "apos" to "'", "quot" to "\"", "lsquo" to "\u2018", "rsquo" to "\u2019", "ldquo" to "\u201C", "rdquo" to "\u201D",
        "deg" to "\u00B0", "brvbar" to "\u00A6", "amp" to "&", "lt" to "<", "gt" to ">",
        "plus" to "+", "pp" to "++", "cpp" to "C++", "cxx" to "C++", "vbar" to "|", "startsb" to "[", "endsb" to "]",
        "caret" to "^", "asterisk" to "*", "tilde" to "~", "backslash" to "\\", "backtick" to "`",
        "two-colons" to "::", "two-semicolons" to ";;", "authorcount" to "0",
    )

    /** Built-in attributes whose value is markup characters: they reach the output as written. */
    private val rawBuiltInAttributes = setOf(
        "sp", "plus", "pp", "cpp", "cxx", "vbar", "startsb", "endsb", "caret", "asterisk", "tilde", "backslash", "backtick",
        "two-colons", "two-semicolons",
    )

    /** Characters that can start inline markup in an attribute value. */
    private val valueMarkupChars = setOf('*', '_', '`', '#', '~', '^', '<', ':', '{', '\\')

    /** Gives [inline] and everything nested in it the single source [location]. */
    private fun relocate(inline: Inline, location: Location): Inline = when (inline) {
        is InlineText -> inline.copy(location = location)
        is InlineSpan -> inline.copy(inlines = inline.inlines.map { relocate(it, location) }, location = location)
        is InlineRef -> inline.copy(inlines = inline.inlines.map { relocate(it, location) }, location = location)
        is InlineMacro -> inline.copy(location = location)
        is InlineReplacement -> inline.copy(location = location)
        else -> inline
    }

    /**
     * A bare URL (`https://...`) becomes a link ref. `url[text]` uses the
     * bracketed text as the link content; a bare URL links its own text.
     */
    private fun tryParseAutolink(
        text: String,
        start: Int,
        to: Int,
        map: SegmentMap,
        inCode: Boolean = false,
    ): Pair<Inline, Int>? {
        val scheme = autolinkSchemes.firstOrNull { text.startsWith(it, start) && start + it.length < to }
            ?: return null
        var j = start + scheme.length
        while (j < to && text[j] != ' ' && text[j] != '\n' && text[j] != '[' && text[j] != ']') j++
        if (j == start + scheme.length) return null
        // Trailing punctuation stays outside the link.
        var end = j
        while (end > start + scheme.length && text[end - 1] in ".,;:!?") end--
        val url = text.substring(start, end)

        if (end < to && text[end] == '[') {
            val close = text.indexOf(']', end + 1)
            if (close in (end + 1) until to) {
                val label = text.substring(end + 1, close)
                val labelInlines = if (label.isEmpty()) {
                    listOf(InlineText(url, Location(map.position(start), map.position(end - 1))))
                } else {
                    parseLinkText(text, end + 1, close, map, inCode)
                }
                val ref = InlineRef(
                    variant = RefVariant.LINK,
                    target = url,
                    inlines = labelInlines,
                    location = Location(map.position(start), map.position(close)),
                )
                return ref to (close + 1)
            }
        }

        val location = Location(map.position(start), map.position(end - 1))
        val ref = InlineRef(
            variant = RefVariant.LINK,
            target = url,
            inlines = listOf(InlineText(url, location)),
            location = location,
        )
        return ref to end
    }

    /**
     * The `link:` macro is a built-in: `link:target[text]` produces the same
     * [InlineRef] as an autolink (rather than the generic [InlineMacro]
     * extension seam). Unlike generic macro targets, a link target may contain
     * `:` (`link:https://...`); it ends at the required `[`. Empty brackets
     * make the target its own text, mirroring autolinks.
     */
    private fun tryParseLinkMacro(
        text: String,
        start: Int,
        to: Int,
        map: SegmentMap,
        inCode: Boolean,
    ): Pair<Inline, Int>? {
        if (!text.startsWith("link:", start)) return null
        val targetStart = start + "link:".length
        var j = targetStart
        while (j < to && text[j] != '[' && text[j] != ' ' && text[j] != '\n' && text[j] != ']') j++
        if (j >= to || text[j] != '[' || j == targetStart) return null
        val target = text.substring(targetStart, j)
        val close = text.indexOf(']', j + 1)
        if (close < 0 || close >= to) return null
        val inlines = if (close == j + 1) {
            listOf(InlineText(target, Location(map.position(targetStart), map.position(j - 1))))
        } else {
            parseLinkText(text, j + 1, close, map, inCode)
        }
        val ref = InlineRef(
            variant = RefVariant.LINK,
            target = target,
            inlines = inlines,
            location = Location(map.position(start), map.position(close)),
        )
        return ref to (close + 1)
    }

    /** Parses the text of a link; URLs and link macros in it stay text. */
    private fun parseLinkText(text: String, from: Int, to: Int, map: SegmentMap, inCode: Boolean): List<Inline> {
        linkTextDepth++
        try {
            return parseRange(text, from, to, map, inCode)
        } finally {
            linkTextDepth--
        }
    }

    /**
     * The `mailto:` macro: `mailto:address[text,subject,body]` is a link to
     * `mailto:address`, with subject and body as the query of the target.
     * Without text the address is the text.
     */
    private fun tryParseMailtoMacro(
        text: String,
        start: Int,
        to: Int,
        map: SegmentMap,
        inCode: Boolean,
    ): Pair<Inline, Int>? {
        if (!text.startsWith("mailto:", start)) return null
        val addressStart = start + "mailto:".length
        var j = addressStart
        while (j < to && text[j] != '[' && text[j] != ' ' && text[j] != '\n' && text[j] != ']') j++
        if (j >= to || text[j] != '[' || j == addressStart) return null
        val address = text.substring(addressStart, j)
        if ('@' !in address) return null
        var close = j + 1
        while (close < to && (text[close] != ']' || text[close - 1] == '\\')) close++
        if (close >= to) return null
        // The first comma ends the text; subject and body follow it.
        val firstComma = text.indexOf(',', j + 1).takeIf { it in (j + 1) until close } ?: close
        val rest = if (firstComma < close) text.substring(firstComma + 1, close).split(',', limit = 2) else emptyList()
        val query = listOfNotNull(
            rest.getOrNull(0)?.trim()?.takeIf { it.isNotEmpty() }?.let { "subject=" + encodeQueryValue(it) },
            rest.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { "body=" + encodeQueryValue(it) },
        )
        val inlines = if (text.substring(j + 1, firstComma).isBlank()) {
            listOf(InlineText(address, Location(map.position(addressStart), map.position(j - 1))))
        } else {
            parseLinkText(text, j + 1, firstComma, map, inCode)
        }
        val ref = InlineRef(
            variant = RefVariant.LINK,
            target = "mailto:" + address + if (query.isEmpty()) "" else "?" + query.joinToString("&"),
            inlines = inlines,
            location = Location(map.position(start), map.position(close)),
        )
        return ref to (close + 1)
    }

    /** Percent-encodes what may not stand in a URL query value as it is. */
    private fun encodeQueryValue(value: String): String = buildString {
        value.encodeToByteArray().forEach { byte ->
            val c = byte.toInt().toChar()
            if (byte >= 0 && (c.isLetterOrDigit() || c in "-._~")) {
                append(c)
            } else {
                append('%').append((byte.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0'))
            }
        }
    }

    /**
     * The `xref:` macro is a built-in like `link:`: `xref:target[text]` produces
     * the same [InlineRef] as the `<<target,text>>` shorthand. The target may be
     * an id, or a path with an optional `#fragment`; empty brackets leave the
     * text to whoever resolves the reference.
     */
    private fun tryParseXrefMacro(
        text: String,
        start: Int,
        to: Int,
        map: SegmentMap,
        inCode: Boolean,
    ): Pair<Inline, Int>? {
        if (!text.startsWith("xref:", start)) return null
        val targetStart = start + "xref:".length
        var j = targetStart
        while (j < to && text[j] != '[' && text[j] != ' ' && text[j] != '\n' && text[j] != ']') j++
        if (j >= to || text[j] != '[' || j == targetStart) return null
        var close = j + 1
        while (close < to && (text[close] != ']' || text[close - 1] == '\\')) close++
        if (close >= to) return null
        val ref = InlineRef(
            variant = RefVariant.XREF,
            target = text.substring(targetStart, j),
            inlines = if (close == j + 1) emptyList() else parseRange(text, j + 1, close, map, inCode),
            location = Location(map.position(start), map.position(close)),
        )
        return ref to (close + 1)
    }

    /**
     * Attempts an inline macro `name:target[attrlist]` starting at [start]
     * (which must be a letter at a word boundary). Returns the macro and the
     * offset just after the closing `]`, or null.
     */
    private fun tryParseInlineMacro(
        text: String,
        start: Int,
        to: Int,
        map: SegmentMap,
    ): Pair<InlineMacro, Int>? {
        var i = start
        while (i < to && (text[i].isLetterOrDigit() || text[i] == '_' || text[i] == '-')) i++
        if (i >= to || text[i] != ':' || i == start) return null
        val name = text.substring(start, i)
        if (name in excludedMacroNames) return null

        // Targets may themselves contain ':' (xref:module:page.adoc[], mailto:, URLs).
        val targetStart = i + 1
        // `name::target[]` is the form of a block macro or a directive; in a line of text it is text.
        if (targetStart < to && text[targetStart] == ':') return null
        var j = targetStart
        while (j < to && text[j] != '[' && text[j] != ' ' && text[j] != '\n') j++
        if (j >= to || text[j] != '[') return null
        val target = text.substring(targetStart, j)

        // The closing bracket is the first one not escaped as `\]`.
        var attrEnd = j + 1
        while (attrEnd < to && (text[attrEnd] != ']' || text[attrEnd - 1] == '\\')) attrEnd++
        if (attrEnd >= to) return null
        val attrlist = text.substring(j + 1, attrEnd).replace("\\]", "]")

        val positional = mutableListOf<String>()
        val named = LinkedHashMap<String, String>()
        if (name in rawContentMacroNames) {
            // The brackets hold content (a formula, footnote text), not an attribute list.
            if (attrlist.isNotEmpty()) positional += attrlist
        } else if (attrlist.isNotBlank()) {
            attrlist.split(',').forEach { part ->
                val trimmed = part.trim()
                if (trimmed.isEmpty()) return@forEach
                val eq = trimmed.indexOf('=')
                if (eq > 0) {
                    named[trimmed.substring(0, eq).trim()] = trimmed.substring(eq + 1).trim().removeSurrounding("\"")
                } else {
                    positional += trimmed.removeSurrounding("\"")
                }
            }
        }

        val macro = InlineMacro(
            name = name,
            target = target,
            positional = positional,
            named = named,
            location = Location(map.position(start), map.position(attrEnd)),
        )
        return macro to (attrEnd + 1)
    }

    /**
     * An xref shorthand `<<id>>` or `<<id,custom text>>` starting at [start]
     * (which must be a `<`). The location includes the `<<`/`>>` delimiters.
     * `<<<` (a page-break line, handled at block level) never opens an xref.
     */
    private fun tryParseXref(
        text: String,
        start: Int,
        to: Int,
        map: SegmentMap,
    ): Pair<Inline, Int>? {
        if (start + 1 >= to || text[start + 1] != '<') return null
        // `<<<` (page break) never opens an xref, whichever `<` we start from.
        if (start + 2 < to && text[start + 2] == '<') return null
        if (start > 0 && text[start - 1] == '<') return null
        val close = text.indexOf(">>", start + 2)
        if (close < 0 || close + 1 >= to) return null
        val inner = text.substring(start + 2, close)
        if (inner.isEmpty() || inner.contains('\n') || inner.contains('<')) return null
        val comma = inner.indexOf(',')
        val target = if (comma < 0) inner else inner.substring(0, comma)
        if (target.isEmpty()) return null
        val label = if (comma < 0) "" else inner.substring(comma + 1)
        val inlines = if (label.isEmpty()) {
            emptyList()
        } else {
            listOf(
                InlineText(
                    value = label,
                    location = Location(map.position(start + 2 + comma + 1), map.position(close - 1)),
                ),
            )
        }
        val ref = InlineRef(
            variant = RefVariant.XREF,
            target = target,
            inlines = inlines,
            location = Location(map.position(start), map.position(close + 1)),
        )
        return ref to (close + 2)
    }

    /**
     * Attempts a span starting at [start]. Returns the span and the offset just
     * after its closing delimiter, or null if no valid span starts here.
     */
    private fun tryParseSpan(
        text: String,
        start: Int,
        to: Int,
        delimiter: Char,
        variant: SpanVariant,
        map: SegmentMap,
        inCode: Boolean,
    ): Pair<InlineSpan, Int>? {
        val double = start + 1 < to && text[start + 1] == delimiter
        return if (double) {
            tryUnconstrained(text, start, to, delimiter, variant, map, inCode)
                ?: tryConstrained(text, start, to, delimiter, variant, map, inCode)
        } else {
            tryConstrained(text, start, to, delimiter, variant, map, inCode)
        }
    }

    private fun tryUnconstrained(
        text: String,
        start: Int,
        to: Int,
        delimiter: Char,
        variant: SpanVariant,
        map: SegmentMap,
        inCode: Boolean,
    ): Pair<InlineSpan, Int>? {
        val contentStart = start + 2
        var j = contentStart
        while (j + 1 < to) {
            val pass = skipPassthrough(text, j, to)
            if (pass != null) {
                j = pass
                continue
            }
            if (text[j] == delimiter && text[j + 1] == delimiter) {
                if (j == contentStart) return null // empty span
                val span = InlineSpan(
                    variant = variant,
                    form = SpanForm.UNCONSTRAINED,
                    inlines = parseRange(text, contentStart, j, map, inCode || variant == SpanVariant.CODE),
                    location = Location(map.position(start), map.position(j + 1)),
                )
                return span to (j + 2)
            }
            j++
        }
        return null
    }

    /**
     * A sub/superscript span `~sub~` / `^super^`: single-character delimiters
     * whose content must be non-empty and contain no whitespace (the standard
     * rule that keeps `~/.bashrc` and `2^10` literal). No word-boundary
     * requirement — `H~2~O` and `E=mc^2^` are the canonical uses.
     */
    private fun tryParseSubSup(
        text: String,
        start: Int,
        to: Int,
        delimiter: Char,
        variant: SpanVariant,
        map: SegmentMap,
    ): Pair<InlineSpan, Int>? {
        var j = start + 1
        while (j < to && text[j] != delimiter) {
            if (text[j] == ' ' || text[j] == '\n' || text[j] == '\t') return null
            j++
        }
        if (j >= to || j == start + 1) return null // unclosed or empty
        val span = InlineSpan(
            variant = variant,
            form = SpanForm.UNCONSTRAINED,
            inlines = parseRange(text, start + 1, j, map),
            location = Location(map.position(start), map.position(j)),
        )
        return span to (j + 1)
    }

    /** End of the passthrough starting at [index], so that marks inside it close no span. */
    private fun skipPassthrough(text: String, index: Int, to: Int): Int? {
        if (passSubs?.passthroughs == false) return null
        val c = text[index]
        if (c != '+' && c != 'p') return null
        return passthroughAt(text, index, to)?.end
    }

    private fun tryConstrained(
        text: String,
        start: Int,
        to: Int,
        delimiter: Char,
        variant: SpanVariant,
        map: SegmentMap,
        inCode: Boolean,
    ): Pair<InlineSpan, Int>? {
        // Opening: not preceded by a word char; followed by non-space, non-delimiter.
        val prev = if (start > 0) text[start - 1] else null
        if (prev != null && prev.isLetterOrDigit()) return null
        val contentStart = start + 1
        if (contentStart >= to) return null
        val first = text[contentStart]
        if (first == ' ' || first == '\n' || first == delimiter) return null

        var j = contentStart
        while (j < to) {
            val pass = if (j > contentStart) skipPassthrough(text, j, to) else null
            if (pass != null) {
                j = pass
                continue
            }
            if (text[j] == delimiter && j + 1 < to && text[j + 1] == delimiter) {
                // An unconstrained span inside (`*very **s**trong*`) is matched first; its marks close nothing here.
                val close = text.indexOf("$delimiter$delimiter", j + 3)
                if (close != -1 && close + 2 <= to) {
                    j = close + 2
                    continue
                }
            }
            if (text[j] == delimiter) {
                // Closing: preceded by non-space; followed by end or non-word char.
                val before = text[j - 1]
                val after = if (j + 1 < to) text[j + 1] else null
                if (before != ' ' && before != '\n' && (after == null || !after.isLetterOrDigit())) {
                    val span = InlineSpan(
                        variant = variant,
                        form = SpanForm.CONSTRAINED,
                        inlines = parseRange(text, contentStart, j, map, inCode || variant == SpanVariant.CODE),
                        location = Location(map.position(start), map.position(j)),
                    )
                    return span to (j + 1)
                }
            }
            j++
        }
        return null
    }
}
