package org.markup.poet.asciidoc.parser.asg

/**
 * The substitutions applied to the text of a block: the value of its `subs` attribute, resolved
 * against the block's default. Callouts and post replacements (hard line breaks) are accepted
 * as names and have no effect here.
 */
data class InlineSubstitutions(
    val specialChars: Boolean,
    val quotes: Boolean,
    val attributes: Boolean,
    val replacements: Boolean,
    val macros: Boolean,
) {
    companion object {
        /** A paragraph: everything. */
        val NORMAL = InlineSubstitutions(true, true, true, true, true)

        /** A listing or literal block: special characters only. */
        val VERBATIM = InlineSubstitutions(true, false, false, false, false)

        val NONE = InlineSubstitutions(false, false, false, false, false)

        /**
         * Resolves a `subs` value. A list of plain names (`quotes,attributes`) replaces [default].
         * Names with a modifier change it: `+name` and `name+` add, `-name` removes. Unknown
         * names are ignored.
         */
        fun of(spec: String, default: InlineSubstitutions): InlineSubstitutions {
            val names = spec.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val incremental = names.any { it.startsWith('+') || it.startsWith('-') || it.endsWith('+') }
            var result = if (incremental) default else NONE
            for (entry in names) {
                val remove = entry.startsWith('-')
                val group = groupOf(entry.trim('+', '-')) ?: continue
                result = if (remove) {
                    InlineSubstitutions(
                        specialChars = result.specialChars && !group.specialChars,
                        quotes = result.quotes && !group.quotes,
                        attributes = result.attributes && !group.attributes,
                        replacements = result.replacements && !group.replacements,
                        macros = result.macros && !group.macros,
                    )
                } else {
                    InlineSubstitutions(
                        specialChars = result.specialChars || group.specialChars,
                        quotes = result.quotes || group.quotes,
                        attributes = result.attributes || group.attributes,
                        replacements = result.replacements || group.replacements,
                        macros = result.macros || group.macros,
                    )
                }
            }
            return result
        }

        private fun groupOf(name: String): InlineSubstitutions? = when (name) {
            "none" -> NONE
            "normal", "n" -> NORMAL
            "verbatim", "v", "specialchars", "specialcharacters", "c" -> VERBATIM
            "quotes", "q" -> NONE.copy(quotes = true)
            "attributes", "a" -> NONE.copy(attributes = true)
            "replacements", "r" -> NONE.copy(replacements = true)
            "macros", "m" -> NONE.copy(macros = true)
            else -> null
        }
    }
}
