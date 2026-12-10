package org.markup.poet.asciidoc.processing

import org.markup.poet.asciidoc.asg.AsgDocument

/**
 * Interface for processing conditional content directives (ifdef, ifndef, ifeval).
 * Evaluates conditional directives and includes/excludes content based on attribute presence
 * and expression evaluation.
 */
interface ConditionalProcessor {
    /**
     * Process conditional directives in the document.
     *
     * @param document The document to process
     * @param config Configuration for conditional processing
     * @return Result containing the processed document and any errors/warnings
     */
    fun process(document: AsgDocument, config: ConditionalConfig): ConditionalResult
}

/**
 * Configuration for conditional content processing.
 */
data class ConditionalConfig(
    /**
     * Set of attributes that are defined for conditional evaluation.
     */
    val definedAttributes: Set<String>,

    /**
     * The values of attributes, by name, for `ifeval`. An attribute with a value here is
     * defined, whether [definedAttributes] names it or not; one named only there has an
     * empty value.
     */
    val attributeValues: Map<String, String> = emptyMap(),

    /**
     * Whether to allow nested conditional directives.
     */
    val allowNestedConditionals: Boolean = true,

    /**
     * Maximum nesting depth for conditional directives.
     */
    val maxNestingDepth: Int = 10
) {
    /** True if [name] is defined, by [definedAttributes] or by a value in [attributeValues]. */
    fun isDefined(name: String): Boolean = name in definedAttributes || name in attributeValues
}

/**
 * Result of conditional content processing.
 */
data class ConditionalResult(
    /**
     * The processed document with conditional content evaluated.
     */
    val document: AsgDocument,

    /**
     * Errors encountered during processing.
     */
    val errors: List<ProcessingError>,

    /**
     * Warnings encountered during processing.
     */
    val warnings: List<ProcessingWarning>,

    /**
     * Number of conditional directives that were evaluated.
     */
    val evaluatedConditionals: Int
)
