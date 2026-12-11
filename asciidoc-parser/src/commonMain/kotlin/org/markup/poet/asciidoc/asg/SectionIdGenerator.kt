package org.markup.poet.asciidoc.asg

/**
 * Generates the id of a section or discrete heading from its title, the way
 * Asciidoctor does: lower case, characters other than letters, digits, `_`,
 * space, `-` and `.` removed, runs of space, `-` and `.` replaced by the
 * separator, the prefix in front. A second section with the same title gets
 * the next free number appended (`_title_2`).
 *
 * [prefix] and [separator] are the `idprefix` and `idseparator` document
 * attributes; both default to `_`. Ids declared in the source are made known
 * with [reserve] so a generated id never repeats one.
 */
class SectionIdGenerator(
    private val prefix: String = "_",
    private val separator: String = "_",
) {
    private val used = mutableSetOf<String>()

    fun reserve(id: String) {
        used += id
    }

    fun next(title: String): String {
        val kept = buildString {
            append(prefix)
            for (char in title.lowercase()) {
                if (char.isLetterOrDigit() || char == '_' || char == ' ' || char == '-' || char == '.') append(char)
            }
        }
        var base = if (separator.isEmpty()) {
            kept.replace(" ", "")
        } else {
            // Like Ruby's tr_s: every run of space, '-' and '.' becomes one separator.
            buildString {
                var inRun = false
                for (char in kept) {
                    if (char == ' ' || char == '-' || char == '.') {
                        if (!inRun) append(separator)
                        inRun = true
                    } else {
                        append(char)
                        inRun = false
                    }
                }
            }.let { squeezed ->
                var result = squeezed.removeSuffix(separator)
                if (prefix.isEmpty()) result = result.removePrefix(separator)
                result
            }
        }
        if (base in used) {
            var count = 2
            while ("$base$separator$count" in used) count++
            base = "$base$separator$count"
        }
        used += base
        return base
    }

    companion object {
        /**
         * The generator for a document with these [attributes], or null when the
         * document switched generated ids off with `:sectids!:` ([unset]).
         */
        fun forDocument(attributes: Map<String, String>, unset: Set<String> = emptySet()): SectionIdGenerator? =
            if ("sectids" in unset) null
            else SectionIdGenerator(
                prefix = attributes["idprefix"] ?: "_",
                separator = attributes["idseparator"] ?: "_",
            )
    }
}
