package org.markup.poet.asciidoc.processing

import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.plainText
import org.markup.poet.asciidoc.parser.DefaultAsciidocParser
import kotlin.test.Test
import kotlin.test.assertEquals

/** Conditional directives in a parsed document are decided by the attributes that document sets. */
class DocumentAttributeConditionalsTest {

    private val processor = DefaultDocumentProcessor(
        includeResolver = DefaultIncludeResolver(DefaultAsciidocParser()),
        fragmentProcessor = DefaultFragmentProcessor(),
        conditionalProcessor = DefaultConditionalProcessor(),
        attributeSubstitutor = DefaultAttributeSubstitutor(),
        macroExpander = DefaultMacroExpander(),
        admonitionProcessor = DefaultAdmonitionProcessor(),
        calloutProcessor = DefaultCalloutProcessor(),
        bibliographyManager = DefaultBibliographyManager(),
        crossReferenceResolver = DefaultCrossReferenceResolver(),
        tocGenerator = DefaultTocGenerator(),
        documentValidator = DefaultDocumentValidator(),
    )

    private fun paragraphs(source: String, defaults: Map<String, String> = emptyMap()): List<String> {
        val document = DefaultAsciidocParser().parse(source).document
        val config = ProcessingConfig(enableIncludes = false, attributeDefaults = defaults)
        return processor.process(document, config).document.blocks
            .filterIsInstance<LeafBlock>().map { plainText(it.inlines) }
    }

    private val source = "= T\n:cloud:\n:version: 3\n\n" +
        "ifdef::cloud[]\nA\nendif::[]\n\n" +
        "ifndef::cloud[]\nB\nendif::[]\n\n" +
        "ifeval::[{version} >= 2]\nC\nendif::[]\n\n" +
        "ifeval::[{version} > 5]\nD\nendif::[]\n\nEnd."

    @Test
    fun attributesOfTheDocumentDecideConditionals() {
        assertEquals(listOf("A", "C", "End."), paragraphs(source))
    }

    @Test
    fun documentValueWinsOverTheDefault() {
        assertEquals(listOf("A", "C", "End."), paragraphs(source, mapOf("version" to "9")))
    }

    @Test
    fun defaultIsUsedWhenTheDocumentDoesNotSetTheAttribute() {
        assertEquals(listOf("Yes", "End."), paragraphs("ifeval::[{level} == 2]\nYes\nendif::[]\n\nEnd.", mapOf("level" to "2")))
    }
}
