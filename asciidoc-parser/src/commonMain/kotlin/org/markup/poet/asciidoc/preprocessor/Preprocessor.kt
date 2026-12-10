package org.markup.poet.asciidoc.preprocessor

/** One output line of the [Preprocessor], with the place it comes from. */
data class PreprocessedLine(
    /** The text of the line, without its line terminator. */
    val text: String,
    /** The path of the source file the line comes from. */
    val path: String,
    /** The 1-based number of the line in that file. */
    val line: Int,
    /** The level offset set by the `leveloffset` attribute of the include directives that brought the line in. */
    val leveloffset: Int = 0,
)

enum class PreprocessorSeverity { INFO, WARNING, ERROR }

/** A problem the [Preprocessor] found in a directive. */
data class PreprocessorDiagnostic(
    val severity: PreprocessorSeverity,
    val path: String,
    val line: Int,
    val message: String,
)

data class PreprocessorResult(
    val lines: List<PreprocessedLine>,
    val diagnostics: List<PreprocessorDiagnostic>,
) {
    /** The output lines joined into one source text, ready for the parser. */
    val text: String get() = lines.joinToString("\n") { it.text }
}

/**
 * The AsciiDoc preprocessor: a stage that works on lines, before the parser.
 *
 * It evaluates the conditional directives (`ifdef`, `ifndef`, `ifeval`, `endif`) and resolves the
 * `include` directive. Every output line keeps the file and line number it comes from.
 * The rules follow Asciidoctor.
 *
 * @param attributes attributes set from outside the document. They win over attribute entries in
 *   the document. A `null` value keeps the attribute unset. A value that ends with `@` is a default
 *   the document may change.
 * @param readFile returns the contents of the file at a path relative to the root directory
 *   (forward slashes), or `null` if there is no such file. Used for `include`.
 */
class Preprocessor(
    attributes: Map<String, String?> = emptyMap(),
    private val readFile: (path: String) -> String? = { null },
    private val maxIncludeDepth: Int = 64,
) {
    private val initialAttributes = mutableMapOf<String, String>()
    private val lockedAttributes = mutableSetOf<String>()

    init {
        for ((name, value) in attributes) {
            when {
                value == null -> lockedAttributes += name
                value.endsWith("@") -> initialAttributes[name] = value.dropLast(1)
                else -> {
                    initialAttributes[name] = value
                    lockedAttributes += name
                }
            }
        }
    }

    fun process(contents: String, path: String): PreprocessorResult = Run().apply { file(contents, path, 0, 0) }.result()

    private class Conditional(val target: String, val skip: Boolean)

    private inner class Run {
        private val attributes = initialAttributes.toMutableMap()
        private val lines = mutableListOf<PreprocessedLine>()
        private val diagnostics = mutableListOf<PreprocessorDiagnostic>()
        private val conditionals = ArrayDeque<Conditional>()
        private val skipping: Boolean get() = conditionals.lastOrNull()?.skip == true

        /** Delimiter of the verbatim block the current line is in; attribute entries are not read there. */
        private var verbatimDelimiter: String? = null

        /** Name of an attribute entry whose value continues on the next line. */
        private var continuedAttribute: String? = null

        fun result() = PreprocessorResult(lines.toList(), diagnostics.toList())

        fun file(contents: String, path: String, leveloffset: Int, depth: Int, select: ((Int, String) -> Boolean)? = null, indent: Int? = null) {
            val start = lines.size
            splitLines(contents).forEachIndexed { index, text ->
                val number = index + 1
                if (select == null || select(number, text)) line(text, path, number, leveloffset, depth)
            }
            if (indent != null) reindent(start, indent)
        }

        private fun line(text: String, path: String, number: Int, leveloffset: Int, depth: Int) {
            val conditional = conditionalRegex.matchEntire(text)
            if (conditional != null) {
                if (conditional.groupValues[1].isNotEmpty()) {
                    emit(text.substring(1), path, number, leveloffset)
                } else {
                    conditional(conditional, text, path, number, leveloffset, depth)
                }
                return
            }
            if (skipping) return
            val include = includeRegex.matchEntire(text)
            if (include != null) {
                if (include.groupValues[1].isNotEmpty()) {
                    emit(text.substring(1), path, number, leveloffset)
                } else if (!include(include, text, path, number, leveloffset, depth)) {
                    emit(text, path, number, leveloffset)
                }
                return
            }
            emit(text, path, number, leveloffset)
        }

        private fun emit(text: String, path: String, number: Int, leveloffset: Int) {
            if (skipping) return
            lines += PreprocessedLine(text, path, number, leveloffset)
            trackAttributes(text)
        }

        private fun report(severity: PreprocessorSeverity, path: String, number: Int, message: String) {
            diagnostics += PreprocessorDiagnostic(severity, path, number, message)
        }

        // --- conditionals ---

        private fun conditional(match: MatchResult, text: String, path: String, number: Int, leveloffset: Int, depth: Int) {
            val keyword = match.groupValues[2]
            val target = match.groupValues[3]
            val delimiter = match.groupValues[4]
            val content = match.groupValues[5]

            if (keyword == "endif") {
                when {
                    content.isNotEmpty() ->
                        report(PreprocessorSeverity.ERROR, path, number, "malformed preprocessor directive - text not permitted: $text")
                    conditionals.isEmpty() ->
                        report(PreprocessorSeverity.ERROR, path, number, "unmatched preprocessor directive: $text")
                    target.isEmpty() || target == conditionals.last().target -> conditionals.removeLast()
                    else -> report(
                        PreprocessorSeverity.ERROR,
                        path,
                        number,
                        "mismatched preprocessor directive: $text, expected endif::${conditionals.last().target}[]",
                    )
                }
                return
            }

            if (keyword == "ifeval") {
                if (target.isNotEmpty()) {
                    report(PreprocessorSeverity.ERROR, path, number, "malformed preprocessor directive - target not permitted: $text")
                    return
                }
                if (skipping) {
                    conditionals += Conditional(target, skip = true)
                    return
                }
                val keep = evaluate(content)
                if (keep == null) report(PreprocessorSeverity.WARNING, path, number, "malformed ifeval expression: $text")
                conditionals += Conditional(target, skip = keep != true)
                return
            }

            if (target.isEmpty()) {
                report(PreprocessorSeverity.ERROR, path, number, "malformed preprocessor directive - missing target: $text")
                return
            }
            if (skipping) {
                // Only the multi-line form opens a region that needs its own endif.
                if (content.isEmpty()) conditionals += Conditional(target, skip = true)
                return
            }
            val defined: (String) -> Boolean = { it in attributes }
            val set = when (delimiter) {
                "," -> target.split(',').any(defined)
                "+" -> target.split('+').all(defined)
                else -> defined(target)
            }
            val keep = if (keyword == "ifdef") set else !set
            if (content.isEmpty()) {
                conditionals += Conditional(target, skip = !keep)
            } else if (keep) {
                // Single-line form: the text in the brackets replaces the directive.
                line(content, path, number, leveloffset, depth)
            }
        }

        /** The value of an `ifeval` expression, or `null` if it is malformed. */
        private fun evaluate(expression: String): Boolean? {
            val match = evalRegex.matchEntire(expression.trim()) ?: return null
            val left = operand(match.groupValues[1])
            val operator = match.groupValues[2]
            val right = operand(match.groupValues[3])
            if (operator == "==") return left == right
            if (operator == "!=") return left != right
            val order = when {
                left is String && right is String -> left.compareTo(right)
                left is Number && right is Number -> left.toDouble().compareTo(right.toDouble())
                else -> return false // values that cannot be ordered: the region is left out
            }
            return when (operator) {
                "<" -> order < 0
                ">" -> order > 0
                "<=" -> order <= 0
                else -> order >= 0
            }
        }

        private fun operand(raw: String): Any? {
            val quoted = raw.length >= 2 &&
                ((raw.startsWith('"') && raw.endsWith('"')) || (raw.startsWith('\'') && raw.endsWith('\'')))
            val value = substitute(if (quoted) raw.substring(1, raw.length - 1) else raw, dropMissing = true)
            return when {
                quoted -> value
                value.isEmpty() -> null
                value == "true" -> true
                value == "false" -> false
                '.' in value -> value.toDoubleOrNull() ?: value
                else -> value.toLongOrNull()?.toDouble() ?: value
            }
        }

        // --- attributes ---

        private fun substitute(text: String, dropMissing: Boolean = false): String {
            if ('{' !in text) return text
            return attributeReferenceRegex.replace(text) { match ->
                attributes[match.groupValues[1].lowercase()] ?: if (dropMissing) "" else match.value
            }
        }

        private fun trackAttributes(text: String) {
            val continued = continuedAttribute
            if (continued != null) {
                val more = text.trim()
                val ends = !more.endsWith(" \\")
                attributes[continued] = (attributes[continued].orEmpty() + " " + more.removeSuffix("\\").trim()).trim()
                if (ends) continuedAttribute = null
                return
            }
            val delimiter = verbatimDelimiter
            if (delimiter != null) {
                if (text == delimiter) verbatimDelimiter = null
                return
            }
            if (verbatimDelimiterRegex.matches(text)) {
                verbatimDelimiter = text
                return
            }
            val entry = attributeEntryRegex.matchEntire(text) ?: return
            val rawName = entry.groupValues[1]
            val unset = rawName.startsWith('!') || rawName.endsWith('!')
            val name = rawName.trim('!').lowercase()
            if (name in lockedAttributes) return
            if (unset) {
                attributes.remove(name)
                return
            }
            val value = entry.groupValues[2]
            if (value.endsWith(" \\")) {
                continuedAttribute = name
                attributes[name] = substitute(value.dropLast(2).trim())
            } else {
                attributes[name] = substitute(value)
            }
        }

        // --- include ---

        /** Handles an include directive. Returns `false` if the line is not processed and stays as it is. */
        private fun include(match: MatchResult, text: String, path: String, number: Int, leveloffset: Int, depth: Int): Boolean {
            val target = substitute(match.groupValues[2])
            if (uriRegex.containsMatchIn(target)) return false
            val options = parseIncludeAttributes(match.groupValues[3])
            val optional = options["opts"]?.split(',')?.any { it.trim() == "optional" } == true || "optional-option" in options

            if (depth >= maxIncludeDepth) {
                report(PreprocessorSeverity.ERROR, path, number, "maximum include depth of $maxIncludeDepth exceeded")
                return true
            }
            val resolved = resolve(path, target)
            val contents = resolved?.let(readFile)
            if (resolved == null || contents == null) {
                if (!optional) report(PreprocessorSeverity.ERROR, path, number, "include file not found: $target")
                return true
            }

            val offset = options["leveloffset"]?.trim()?.let { value ->
                val amount = value.toIntOrNull()
                when {
                    amount == null -> null
                    value.startsWith('+') || value.startsWith('-') -> leveloffset + amount
                    else -> amount
                }
            } ?: leveloffset
            val indent = options["indent"]?.trim()?.toIntOrNull()?.takeIf { it >= 0 }

            val lineSpec = options["lines"]
            val tagSpec = options["tag"]?.let { listOf(it) } ?: options["tags"]?.split(',', ';')
            val select: ((Int, String) -> Boolean)? = when {
                lineSpec != null -> lineSelector(lineSpec, splitLines(contents).size)
                tagSpec != null -> tagSelector(tagSpec, target, path, number)
                else -> null
            }
            file(contents, resolved, offset, depth + 1, select, indent)
            return true
        }

        private fun reindent(start: Int, indent: Int) {
            val added = lines.subList(start, lines.size)
            val common = added.filter { it.text.isNotBlank() }.minOfOrNull { it.text.length - it.text.trimStart(' ').length } ?: 0
            val prefix = " ".repeat(indent)
            for (i in added.indices) {
                val line = added[i]
                added[i] = line.copy(text = if (line.text.isBlank()) "" else prefix + line.text.drop(common))
            }
        }

        private fun lineSelector(spec: String, total: Int): (Int, String) -> Boolean {
            val ranges = spec.split(',', ';').mapNotNull { part ->
                val range = part.trim()
                if (range.isEmpty()) return@mapNotNull null
                if (".." in range) {
                    val from = range.substringBefore("..").trim().toIntOrNull() ?: return@mapNotNull null
                    val toText = range.substringAfter("..").trim()
                    val to = if (toText.isEmpty()) total else toText.toIntOrNull() ?: return@mapNotNull null
                    from..(if (to < 0) total else to)
                } else {
                    range.toIntOrNull()?.let { it..it }
                }
            }
            return { number, _ -> ranges.any { number in it } }
        }

        /** Selects the lines in tagged regions, using Asciidoctor's rules for `*`, `**` and `!name`. */
        private fun tagSelector(spec: List<String>, target: String, path: String, number: Int): (Int, String) -> Boolean {
            val wanted = LinkedHashMap<String, Boolean>()
            for (raw in spec) {
                val tag = raw.trim()
                if (tag.isEmpty() || tag == "!") continue
                if (tag.startsWith('!')) wanted[tag.substring(1)] = false else wanted[tag] = true
            }
            var wildcard: Boolean? = null
            val baseSelect: Boolean
            if ("**" in wanted) {
                baseSelect = wanted.remove("**")!!
                if ("*" in wanted) {
                    wildcard = wanted.remove("*")
                } else if (!baseSelect && wanted.values.firstOrNull() == false) {
                    wildcard = true
                }
            } else if ("*" in wanted) {
                if (wanted.keys.first() == "*") {
                    val all = wanted.remove("*")!!
                    wildcard = all
                    baseSelect = !all
                } else {
                    baseSelect = false
                    wildcard = wanted.remove("*")
                }
            } else {
                baseSelect = true !in wanted.values
            }

            var select = baseSelect
            var active: String? = null
            val stack = ArrayDeque<Pair<String, Boolean>>()
            return selector@{ _, text ->
                val directive = if ("::" in text && "[]" in text) tagDirectiveRegex.find(text) else null
                if (directive == null) return@selector select
                val tag = directive.groupValues[2]
                if (directive.groupValues[1].isNotEmpty()) {
                    if (tag == active) {
                        stack.removeLast()
                        active = stack.lastOrNull()?.first
                        select = stack.lastOrNull()?.second ?: baseSelect
                    } else if (tag in wanted) {
                        report(PreprocessorSeverity.WARNING, path, number, "mismatched end tag '$tag' in include file: $target")
                    }
                } else if (tag in wanted) {
                    select = wanted.getValue(tag)
                    active = tag
                    stack += tag to select
                } else if (wildcard != null) {
                    select = if (active != null && !select) false else wildcard
                    active = tag
                    stack += tag to select
                }
                false
            }
        }
    }

    private companion object {
        val conditionalRegex = Regex("""^(\\)?(ifdef|ifndef|ifeval|endif)::(\S*?(?:([,+])\S*?)?)\[(.+)?\]$""")
        val includeRegex = Regex("""^(\\)?include::([^\s\[](?:[^\[]*[^\s\[])?)\[(.+)?\]$""")
        // A quoted left operand is taken whole, so an operator inside the quotes is text.
        val evalRegex = Regex("""^("[^"]*"|'[^']*'|.+?) *([=!><]=|[><]) *(.+)$""")
        val attributeReferenceRegex = Regex("""\{([A-Za-z0-9_][A-Za-z0-9_-]*)\}""")
        val attributeEntryRegex = Regex("""^:(!?[A-Za-z0-9_][A-Za-z0-9_-]*!?):(?:[ \t]+(.*))?$""")
        val verbatimDelimiterRegex = Regex("""^(-{4,}|\.{4,}|\+{4,}|/{4,})$""")
        val tagDirectiveRegex = Regex("""\b(?:tag|(e)nd)::(\S+?)\[\](?=$|[ \r])""")
        val uriRegex = Regex("""^[A-Za-z][A-Za-z0-9+.-]*://""")

        fun splitLines(contents: String): List<String> {
            if (contents.isEmpty()) return emptyList()
            val lines = contents.split('\n').map { it.removeSuffix("\r") }
            return if (contents.endsWith('\n')) lines.dropLast(1) else lines
        }

        /** The path of [target] seen from the file at [from], or `null` if it leaves the root directory. */
        fun resolve(from: String, target: String): String? {
            val parts = ArrayDeque<String>()
            if (!target.startsWith('/')) parts.addAll(from.split('/').dropLast(1).filter { it.isNotEmpty() && it != "." })
            for (part in target.split('/')) {
                when (part) {
                    "", "." -> {}
                    ".." -> if (parts.isEmpty()) return null else parts.removeLast()
                    else -> parts += part
                }
            }
            return if (parts.isEmpty()) null else parts.joinToString("/")
        }

        fun parseIncludeAttributes(text: String): Map<String, String> {
            val result = mutableMapOf<String, String>()
            val current = StringBuilder()
            var quote: Char? = null
            val parts = mutableListOf<String>()
            for (c in text) {
                when {
                    quote != null -> if (c == quote) quote = null else current.append(c)
                    c == '"' || c == '\'' -> quote = c
                    c == ',' -> {
                        parts += current.toString()
                        current.clear()
                    }
                    else -> current.append(c)
                }
            }
            parts += current.toString()
            for (part in parts) {
                val trimmed = part.trim()
                if (trimmed.isEmpty()) continue
                val eq = trimmed.indexOf('=')
                when {
                    eq > 0 -> result[trimmed.substring(0, eq).trim()] = trimmed.substring(eq + 1).trim()
                    trimmed.startsWith('%') -> result["${trimmed.substring(1)}-option"] = ""
                    else -> result[trimmed] = ""
                }
            }
            return result
        }
    }
}
