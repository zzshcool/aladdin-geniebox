package com.aladdin.geniebox.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CheatParserTest {

    @Test
    fun parsesStandardRetroArchChtFile() {
        val raw = """
            # Sample RetroArch cheat file
            cheats = 3

            cheat0_desc = "Infinite Lives"
            cheat0_code = "0001:09"
            cheat0_enable = true

            cheat1_desc = "Max \"Health\""
            cheat1_code = "7E0A10:FF"
            cheat1_enable = false

            cheat2_desc = "Missing code should be skipped"
            cheat2_code = "   "
            cheat2_enable = true

            cheat10_code = "ABCD-1234"
        """.trimIndent()

        var seq = 0
        val entries = CheatParser.parseRetroArchCht(raw) { "id_${seq++}" }
        assertEquals(3, entries.size)

        assertEquals("id_0", entries[0].id)
        assertEquals("Infinite Lives", entries[0].name)
        assertEquals("0001:09", entries[0].code)
        assertTrue(entries[0].enabled)

        assertEquals("id_1", entries[1].id)
        assertEquals("Max \"Health\"", entries[1].name)
        assertEquals("7E0A10:FF", entries[1].code)
        assertFalse(entries[1].enabled)

        assertEquals("id_2", entries[2].id)
        assertEquals("ABCD-1234", entries[2].name)
        assertEquals("ABCD-1234", entries[2].code)
        assertFalse(entries[2].enabled)
    }

    @Test
    fun skipsCommentsMalformedLinesAndEmptyContent() {
        val raw = """
            # comment
            cheats = 2
            not_a_key_value
            cheat0_desc = "No code"
            cheat_abc_code = "1234"
            cheat1_code = 00AA:FF
            cheat1_enable = false
        """.trimIndent()

        var seq = 0
        val entries = CheatParser.parseRetroArchCht(raw) { "id_${seq++}" }
        assertEquals(1, entries.size)
        assertEquals("00AA:FF", entries[0].code)
        assertFalse(entries[0].enabled)
        assertTrue(CheatParser.parseRetroArchCht("").isEmpty())
    }
}
