package org.markup.poet.asciidoc.asg

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SectionIdGeneratorTest {

    @Test
    fun titleBecomesLowerCaseWithPrefixAndSeparator() {
        val ids = SectionIdGenerator()
        assertEquals("_section_1", ids.next("Section 1"))
        assertEquals("_section_1_1", ids.next("Section 1.1"))
        assertEquals("_version_1_0_release_notes", ids.next("Version 1.0 Release Notes"))
    }

    @Test
    fun charactersOutsideWordsAreRemovedAndRunsCollapse() {
        val ids = SectionIdGenerator()
        assertEquals("_a_b_c_d_e", ids.next("A.b-c  d & e"))
        assertEquals("_section_with_emoji", ids.next("Section 🎉 with emoji"))
        assertEquals("_whats_new", ids.next("What's new?"))
    }

    @Test
    fun lettersOfAnyScriptAreKept() {
        assertEquals("_第一节", SectionIdGenerator().next("第一节"))
    }

    @Test
    fun repeatedTitlesAreNumberedFromTwo() {
        val ids = SectionIdGenerator()
        assertEquals("_same", ids.next("Same"))
        assertEquals("_same_2", ids.next("Same"))
        assertEquals("_same_3", ids.next("Same"))
    }

    @Test
    fun generatedIdNeverRepeatsADeclaredOne() {
        val ids = SectionIdGenerator()
        ids.reserve("_intro")
        assertEquals("_intro_2", ids.next("Intro"))
    }

    @Test
    fun prefixAndSeparatorComeFromTheDocumentAttributes() {
        val ids = assertNotNull(SectionIdGenerator.forDocument(mapOf("idprefix" to "", "idseparator" to "-")))
        assertEquals("getting-started", ids.next("Getting Started"))
        assertEquals("getting-started-2", ids.next("Getting Started"))
    }

    @Test
    fun emptySeparatorJoinsTheWords() {
        val ids = assertNotNull(SectionIdGenerator.forDocument(mapOf("idseparator" to "")))
        assertEquals("_gettingstarted", ids.next("Getting Started"))
    }

    @Test
    fun unsettingSectidsSwitchesGenerationOff() {
        assertNull(SectionIdGenerator.forDocument(emptyMap(), unset = setOf("sectids")))
    }
}
