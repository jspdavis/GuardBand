package com.example.guardband.ui.alert

import com.example.guardband.data.model.CircleMember
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "<name> is on it" (Batch C1), including a name that can no longer be found. */
class OnItTest {

    private val members = listOf(
        CircleMember(uid = "uid-a", displayName = "Ana Cruz"),
        CircleMember(uid = "uid-b", displayName = "Ben Reyes")
    )

    @Test
    fun `nobody acknowledged it, so there is no line`() {
        assertNull(OnIt.of(emptyMap(), members))
    }

    @Test
    fun `one guardian, by first name`() {
        assertEquals(OnIt("Ana", 0), OnIt.of(mapOf("uid-a" to 10L), members))
    }

    @Test
    fun `the earliest comes first, with the rest counted`() {
        assertEquals(OnIt("Ben", 1), OnIt.of(mapOf("uid-a" to 20L, "uid-b" to 10L), members))
    }

    @Test
    fun `equal times are ordered by uid, so the line never flickers`() {
        assertEquals(OnIt("Ana", 1), OnIt.of(mapOf("uid-b" to 10L, "uid-a" to 10L), members))
    }

    @Test
    fun `a guardian whose name cannot be found reads as no name, never a blank`() {
        assertEquals(OnIt(null, 0), OnIt.of(mapOf("uid-gone" to 10L), members))
        assertEquals(OnIt(null, 0), OnIt.of(mapOf("uid-a" to 10L), emptyList()))
        assertEquals(OnIt(null, 0), OnIt.of(mapOf("uid-c" to 1L), listOf(CircleMember(uid = "uid-c", displayName = " "))))
    }

    @Test
    fun `a guardian with a display name is shown by it (2026-12-12)`() {
        val withNickname = listOf(CircleMember(uid = "uid-a", displayName = "Alberto Cruz", nickname = "Big Al"))
        assertEquals(OnIt("Big Al", 0), OnIt.of(mapOf("uid-a" to 10L), withNickname))
    }
}
