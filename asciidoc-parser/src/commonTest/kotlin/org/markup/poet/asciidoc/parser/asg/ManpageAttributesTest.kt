package org.markup.poet.asciidoc.parser.asg

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Attributes derived for `:doctype: manpage`, and escaped references in attribute values. */
class ManpageAttributesTest {
    private fun attributes(source: String) = BlockTreeParser().parseDocument(source).attributes

    @Test
    fun titleAndNameSectionGiveTheManpageAttributes() {
        val attributes = attributes("= Git Commit(1)\n:doctype: manpage\n\n== NAME\n\ngit-commit, gc - record changes\n\n== SYNOPSIS\n\ntext")
        assertEquals("git commit", attributes["mantitle"])
        assertEquals("1", attributes["manvolnum"])
        assertEquals("git-commit", attributes["manname"])
        assertEquals("record changes", attributes["manpurpose"])
        assertEquals("NAME", attributes["manname-title"])
        assertNull(attributes["outfilesuffix"])
    }

    @Test
    fun nameAndPurposeFromTheHeaderWin() {
        val attributes = attributes("= tool(8)\n:doctype: manpage\n:manname: mine\n:manpurpose: my purpose\n\n== NAME\n\ntool - other")
        assertEquals("mine", attributes["manname"])
        assertEquals("my purpose", attributes["manpurpose"])
        assertEquals("Name", attributes["manname-title"])
        assertEquals("8", attributes["manvolnum"])
    }

    @Test
    fun withoutANameSectionTheNameIsCommand() {
        val attributes = attributes("= tool(1)\n:doctype: manpage\n:backend: manpage\n\nPreamble.\n\n== NAME\n\ntool - purpose")
        assertEquals("command", attributes["manname"])
        assertNull(attributes["manpurpose"])
        assertEquals("command", attributes["docname"])
        assertEquals(".1", attributes["outfilesuffix"])
    }

    @Test
    fun otherDoctypesGetNothing() {
        assertFalse("mantitle" in attributes("= tool(1)\n\n== NAME\n\ntool - purpose"))
    }

    @Test
    fun manpageNameIsAvailableInTheBody() {
        val document = BlockTreeParser().parseDocument("= tool(1)\n:doctype: manpage\n\n== NAME\n\ntool - purpose\n\n== USE\n\nRun {manname}.")
        assertEquals("tool", document.attributes["manname"])
    }

    @Test
    fun escapedReferenceInAnAttributeValueStaysAReference() {
        val attributes = attributes("= T\n:inner: value\n:outer: \\{inner}\n:both: {inner}")
        assertEquals("{inner}", attributes["outer"])
        assertEquals("value", attributes["both"])
    }
}
