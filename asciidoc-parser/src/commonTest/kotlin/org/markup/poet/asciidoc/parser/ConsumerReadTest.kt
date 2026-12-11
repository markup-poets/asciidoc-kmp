package org.markup.poet.asciidoc.parser

import org.markup.poet.asciidoc.asg.Block
import org.markup.poet.asciidoc.asg.ConditionalBlock
import org.markup.poet.asciidoc.asg.IncludeBlock
import org.markup.poet.asciidoc.asg.InlineSpan
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.LeafBlockName
import org.markup.poet.asciidoc.asg.ListBlock
import org.markup.poet.asciidoc.asg.ParentBlock
import org.markup.poet.asciidoc.asg.ParentBlockName
import org.markup.poet.asciidoc.asg.SectionBlock
import org.markup.poet.asciidoc.asg.TableBlock
import org.markup.poet.asciidoc.asg.plainText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Reads a slide deck the way a consumer of the library does: one call, with includes,
 * conditionals and attributes from outside, then a walk over sections, roles and block text.
 * The constructs are the ones a deck for a video pipeline uses.
 */
class ConsumerReadTest {
    private val deck = """
        = L'atelier *AsciiDoc*
        Jane Doe
        :frame-width: 1920

        == L'introduction *rapide*

        [NOTE.speaker,role="aside"]
        --
        Say hello to {audience}.
        --

        [.deck-background]
        ----
        color: #102030
        image: {imagesdir}/intro.png
        ----

        include::scenes/content.adoc[leveloffset=+1]

        == Code

        [source,kotlin]
        ----
        include::snippets/Main.kt[tag=main,indent=0]
        ----

        ifdef::draft[]
        == Draft only

        Not ready.
        endif::[]

        ifndef::draft[]
        == Closing

        [%step]
        * one
        * two

        |===
        |a |b

        |c |d
        |===
        endif::[]
    """.trimIndent()

    private val files = mapOf(
        "scenes/content.adoc" to "= Content\n\nFirst point.\n\ninclude::detail.adoc[]\n",
        "scenes/detail.adoc" to "== Detail\n\nA detail.\n",
        "snippets/Main.kt" to "class Main {\n    // tag::main[]\n    fun main() {\n        run()\n    }\n    // end::main[]\n}\n",
    )

    private val result = DefaultAsciidocParser().parse(
        deck,
        ParseOptions("deck.adoc", mapOf("audience" to "everyone", "imagesdir" to "img"), { files[it] }),
    )
    private val document = result.document
    private val scenes = document.blocks.filterIsInstance<SectionBlock>()

    private fun all(blocks: List<Block>): List<Block> = blocks.flatMap { block ->
        listOf(block) + when (block) {
            is SectionBlock -> all(block.blocks)
            is ParentBlock -> all(block.blocks)
            else -> emptyList()
        }
    }

    @Test
    fun theDeckReadsWithoutProblems() {
        assertTrue(result.errors.isEmpty())
        assertTrue(result.diagnostics.isEmpty(), result.diagnostics.toString())
        assertTrue(all(document.blocks).none { it is IncludeBlock || it is ConditionalBlock })
    }

    @Test
    fun scenesAreTheLevelOneSectionsInDocumentOrder() {
        assertEquals(document.blocks, scenes, "every top-level block is a scene")
        assertEquals(listOf("L’introduction rapide", "Content", "Code", "Closing"), scenes.map { plainText(it.title) })
        assertEquals(listOf(1, 1, 1, 1), scenes.map { it.level })
    }

    @Test
    fun theIncludedSceneKeepsItsOwnSubsection() {
        val content = scenes[1]
        val detail = assertIs<SectionBlock>(content.blocks.last())
        assertEquals(2, detail.level)
        assertEquals("Detail", plainText(detail.title))
    }

    @Test
    fun theTitleIsAvailableAsItStandsInTheSource() {
        assertEquals("L'atelier *AsciiDoc*", result.sourceText(document.header!!.title))
        assertEquals("L'introduction *rapide*", result.sourceText(scenes[0].title))
        assertEquals("Content", result.sourceText(scenes[1].title))
        assertIs<InlineSpan>(scenes[0].title.last())
    }

    @Test
    fun aSpeakerNoteIsAnAdmonitionWithItsRoles() {
        val note = assertIs<ParentBlock>(scenes[0].blocks[0])
        assertEquals(ParentBlockName.ADMONITION, note.name)
        assertEquals("NOTE", note.variant?.uppercase())
        val roles = note.metadata!!.roles + note.metadata!!.named["role"].orEmpty().split(' ', ',').filter { it.isNotEmpty() }
        assertEquals(setOf("speaker", "aside"), roles.toSet())
        assertEquals("Say hello to everyone.", plainText((note.blocks.single() as LeafBlock).inlines))
    }

    @Test
    fun aRoleMarksAListingAndItsTextIsVerbatim() {
        val background = assertIs<LeafBlock>(scenes[0].blocks[1])
        assertEquals(LeafBlockName.LISTING, background.name)
        assertEquals(listOf("deck-background"), background.metadata!!.roles)
        assertEquals("color: #102030\nimage: {imagesdir}/intro.png", plainText(background.inlines))
    }

    @Test
    fun aSourceBlockHasItsLanguageAndTheSelectedLines() {
        val code = assertIs<LeafBlock>(scenes[2].blocks.single())
        assertEquals(listOf("source", "kotlin"), code.metadata!!.positional)
        assertEquals("fun main() {\n    run()\n}", plainText(code.inlines))
    }

    @Test
    fun theBranchThatHoldsIsTheOnlyOneRead() {
        val closing = scenes[3]
        val list = assertIs<ListBlock>(closing.blocks[0])
        assertEquals(listOf("step"), list.metadata!!.options)
        assertEquals(listOf("one", "two"), list.items.map { plainText(it.principal) })
        val table = assertIs<TableBlock>(closing.blocks[1])
        assertEquals(2, table.columns.size)
    }

    @Test
    fun locationsLeadBackToTheFiles() {
        assertEquals(null, scenes[0].location?.start?.file)
        assertEquals(5, scenes[0].location?.start?.line)

        val content = scenes[1]
        assertEquals(listOf("scenes/content.adoc"), content.location?.start?.file)
        assertEquals(1, content.location?.start?.line)

        val detail = content.blocks.last()
        assertEquals(listOf("scenes/detail.adoc"), detail.location?.start?.file)

        val code = (scenes[2].blocks.single() as LeafBlock).inlines.first()
        assertEquals(listOf("snippets/Main.kt"), code.location?.start?.file)
        assertEquals(3 to 5, code.location?.start?.let { it.line to it.col })
        assertEquals("fun main() {\n    run()\n}", result.sourceText(code.location)?.trimIndent())

        // After the includes and the branch that is left out, lines are still lines of the deck.
        assertEquals(null, scenes[3].location?.start?.file)
        assertEquals(34, scenes[3].location?.start?.line)
    }

    @Test
    fun headerDataIsThere() {
        assertEquals(listOf("Jane Doe"), document.header!!.authors.map { it.fullname })
        assertEquals("1920", document.attributes["frame-width"])
        assertEquals("everyone", document.attributes["audience"])
    }
}
