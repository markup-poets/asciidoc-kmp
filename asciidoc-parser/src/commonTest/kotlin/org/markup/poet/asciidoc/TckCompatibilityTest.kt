package org.markup.poet.asciidoc

import kotlin.test.Test
import kotlin.test.assertTrue

class TckCompatibilityTest {
    @Test
    fun theCommitIsAFullHash() {
        assertTrue(Regex("[0-9a-f]{40}").matches(TckCompatibility.COMMIT), TckCompatibility.COMMIT)
    }

    @Test
    fun theVersionNamesTheSameCommit() {
        // `git describe` ends with `-g` and the start of the hash.
        val short = TckCompatibility.VERSION.substringAfterLast("-g")
        assertTrue(TckCompatibility.COMMIT.startsWith(short), TckCompatibility.VERSION)
    }

    @Test
    fun theCountsAreAResult() {
        assertTrue(TckCompatibility.TOTAL > 0)
        assertTrue(TckCompatibility.PASSING in 0..TckCompatibility.TOTAL)
    }
}
