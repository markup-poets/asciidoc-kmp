package org.markup.poet.asciidoc.preprocessor

/**
 * The expression in the brackets of an `ifeval` directive: two operands and one of
 * `==`, `!=`, `<`, `>`, `<=`, `>=`, as in `{version} >= 2` or `"{backend}" == "html5"`.
 * The rules follow Asciidoctor.
 */
object IfevalExpression {
    // A quoted left operand is taken whole, so an operator inside the quotes is text.
    private val expressionRegex = Regex("""^("[^"]*"|'[^']*'|.+?) *([=!><]=|[><]) *(.+)$""")
    private val attributeReferenceRegex = Regex("""\{([A-Za-z0-9_][A-Za-z0-9_-]*)\}""")

    /**
     * The value of [expression], or `null` if it is malformed. [attribute] gives the value
     * of an attribute by its lower-case name, or `null` if it is not set; a reference to an
     * attribute that is not set is replaced by nothing.
     *
     * A quoted operand is a string. An operand without quotes is a number, `true`, `false`,
     * nothing (when empty) or else a string. Two strings or two numbers can be ordered; for
     * any other pair `<`, `>`, `<=` and `>=` are false.
     */
    fun evaluate(expression: String, attribute: (name: String) -> String?): Boolean? {
        val match = expressionRegex.matchEntire(expression.trim()) ?: return null
        val left = operand(match.groupValues[1], attribute)
        val operator = match.groupValues[2]
        val right = operand(match.groupValues[3], attribute)
        if (operator == "==") return left == right
        if (operator == "!=") return left != right
        val order = when {
            left is String && right is String -> left.compareTo(right)
            left is Number && right is Number -> left.toDouble().compareTo(right.toDouble())
            else -> return false
        }
        return when (operator) {
            "<" -> order < 0
            ">" -> order > 0
            "<=" -> order <= 0
            else -> order >= 0
        }
    }

    private fun operand(raw: String, attribute: (String) -> String?): Any? {
        val quoted = raw.length >= 2 &&
            ((raw.startsWith('"') && raw.endsWith('"')) || (raw.startsWith('\'') && raw.endsWith('\'')))
        val text = if (quoted) raw.substring(1, raw.length - 1) else raw
        val value = if ('{' !in text) text else attributeReferenceRegex.replace(text) { attribute(it.groupValues[1].lowercase()).orEmpty() }
        return when {
            quoted -> value
            value.isEmpty() -> null
            value == "true" -> true
            value == "false" -> false
            '.' in value -> value.toDoubleOrNull() ?: value
            else -> value.toLongOrNull()?.toDouble() ?: value
        }
    }
}
