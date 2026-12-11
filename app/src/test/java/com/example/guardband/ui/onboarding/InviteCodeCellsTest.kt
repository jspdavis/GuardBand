package com.example.guardband.ui.onboarding

import org.junit.Assert.assertEquals
import org.junit.Test

/** The join step's eight boxes: what each shows and which one is current. */
class InviteCodeCellsTest {

    private fun shown(cells: InviteCodeCells): String =
        cells.chars.joinToString("") { it?.toString() ?: "_" }

    @Test
    fun `an empty field shows eight empty boxes, the first current`() {
        val cells = InviteCodeCells.of("", focused = true)
        assertEquals("________", shown(cells))
        assertEquals(0, cells.current)
    }

    @Test
    fun `four characters fill the first group and the fifth box is next`() {
        val cells = InviteCodeCells.of("ABCD", focused = true)
        assertEquals("ABCD____", shown(cells))
        assertEquals(4, cells.current)
    }

    @Test
    fun `the hyphen takes no box`() {
        val cells = InviteCodeCells.of("ABCD-EF", focused = true)
        assertEquals("ABCDEF__", shown(cells))
        assertEquals(6, cells.current)
    }

    @Test
    fun `a whole code fills every box and the last stays current`() {
        val cells = InviteCodeCells.of("ABCD-2345", focused = true)
        assertEquals("ABCD2345", shown(cells))
        assertEquals(7, cells.current)
    }

    @Test
    fun `no box is current without focus`() {
        assertEquals(-1, InviteCodeCells.of("ABC", focused = false).current)
        assertEquals(-1, InviteCodeCells.of("", focused = false).current)
    }

    @Test
    fun `more than eight characters show only the first eight`() {
        assertEquals("ABCDEFGH", shown(InviteCodeCells.of("ABCD-EFGHJK", focused = true)))
    }

    @Test
    fun `there are always eight boxes`() {
        assertEquals(8, InviteCodeCells.of("AB", focused = false).chars.size)
    }
}
