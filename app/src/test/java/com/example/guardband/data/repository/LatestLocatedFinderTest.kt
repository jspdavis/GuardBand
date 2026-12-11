package com.example.guardband.data.repository

import com.example.guardband.data.model.Alert
import com.example.guardband.testing.FakeAlertRepository.Companion.alert
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [LatestLocatedFinder]: the band's newest message with coordinates, from
 * `latest` or by paging history backward (2026-12-11).
 */
class LatestLocatedFinderTest {

    private fun located(seq: Long, type: String = "TRACKING_UPDATE") = alert(seq, type)

    private fun fixless(seq: Long, type: String = "TRACKING_UPDATE") = alert(seq, type).copy(location = null)

    /** A server holding [history], answering pages as `endAt(before - 1).limitToLast(limit)`. */
    private class Server(var history: List<Alert>) {
        val pagesRead = mutableListOf<Long>()
        var failWith: Throwable? = null

        suspend fun page(before: Long, limit: Int): Result<HistoryPage> {
            pagesRead += before
            failWith?.let { return Result.failure(it) }
            val page = history.filter { it.sequenceId < before }.sortedBy { it.sequenceId }.takeLast(limit)
            return Result.success(
                HistoryPage(
                    alerts = page.sortedByDescending { it.sequenceId },
                    rawCount = page.size,
                    lowestKey = page.minOfOrNull { it.sequenceId }
                )
            )
        }
    }

    private fun finder(server: Server, pageSize: Int = 3) =
        LatestLocatedFinder(pageSize) { before, limit -> server.page(before, limit) }

    @Test
    fun `a located latest is the answer, with no read`() = runTest {
        val server = Server(emptyList())
        val latest = located(9)

        assertSame(latest, finder(server).next(latest).getOrThrow())
        assertTrue(server.pagesRead.isEmpty())
    }

    @Test
    fun `no latest is no answer`() = runTest {
        assertNull(finder(Server(emptyList())).next(null).getOrThrow())
    }

    @Test
    fun `a fixless latest pages back to the newest located entry, of any type`() = runTest {
        val history = listOf(located(1), located(2, "CHECKIN")) + (3L..9L).map { fixless(it) }
        val server = Server(history)

        val found = finder(server, pageSize = 3).next(fixless(10)).getOrThrow()

        assertEquals(2L, found?.sequenceId)
        // 9..7, 6..4, then 3..1: three pages of three.
        assertEquals(listOf(10L, 7L, 4L), server.pagesRead)
    }

    @Test
    fun `a history with no location at all is null, after reading to its start`() = runTest {
        val server = Server((1L..7L).map { fixless(it) })

        assertNull(finder(server, pageSize = 3).next(fixless(8)).getOrThrow())
        assertEquals(listOf(8L, 5L, 2L), server.pagesRead)
    }

    @Test
    fun `a later fixless latest searches only down to where the last search began`() = runTest {
        val server = Server(listOf(located(1)) + (2L..10L).map { fixless(it) })
        val finder = finder(server, pageSize = 3)
        assertEquals(1L, finder.next(fixless(10)).getOrThrow()?.sequenceId)
        server.history = server.history + (11L..12L).map { fixless(it) }
        server.pagesRead.clear()

        val found = finder.next(fixless(13)).getOrThrow()

        assertEquals(1L, found?.sequenceId)
        // One page (12, 11, 10) reaches the old start; nothing below it is read again.
        assertEquals(listOf(13L), server.pagesRead)
    }

    @Test
    fun `a located entry newer than the last search wins`() = runTest {
        val server = Server(listOf(located(1)) + (2L..10L).map { fixless(it) })
        val finder = finder(server, pageSize = 3)
        finder.next(fixless(10))
        server.history = server.history + located(11) + fixless(12)

        assertEquals(11L, finder.next(fixless(12)).getOrThrow()?.sequenceId)
    }

    @Test
    fun `the same latest again costs no read`() = runTest {
        val server = Server(listOf(located(1), fixless(2)))
        val finder = finder(server)
        finder.next(fixless(3))
        server.pagesRead.clear()

        assertEquals(1L, finder.next(fixless(3)).getOrThrow()?.sequenceId)
        assertTrue(server.pagesRead.isEmpty())
    }

    @Test
    fun `a located latest after a search replaces the answer`() = runTest {
        val server = Server(listOf(located(1), fixless(2)))
        val finder = finder(server)
        finder.next(fixless(3))

        assertEquals(4L, finder.next(located(4)).getOrThrow()?.sequenceId)
        server.pagesRead.clear()
        // And a fixless one after it falls back on it without reading below it.
        server.history = server.history + listOf(fixless(3), located(4))
        assertEquals(4L, finder.next(fixless(5)).getOrThrow()?.sequenceId)
        assertTrue(server.pagesRead.isEmpty())
    }

    @Test
    fun `a lower latest means a wiped history, so it searches afresh`() = runTest {
        val server = Server(listOf(located(1)) + (2L..20L).map { fixless(it) })
        val finder = finder(server, pageSize = 3)
        finder.next(fixless(21))
        server.history = listOf(fixless(1))

        assertNull(finder.next(fixless(2)).getOrThrow())
    }

    @Test
    fun `a failed page fails the answer and the next latest tries again`() = runTest {
        val server = Server(listOf(located(1), fixless(2)))
        val finder = finder(server)
        server.failWith = AlertError.Network

        assertEquals(AlertError.Network, finder.next(fixless(3)).exceptionOrNull())

        server.failWith = null
        assertEquals(1L, finder.next(fixless(3)).getOrThrow()?.sequenceId)
    }

    @Test
    fun `a lost read passes through`() = runTest {
        val server = Server(listOf(located(1)))
        server.failWith = AlertError.PermissionDenied

        assertEquals(AlertError.PermissionDenied, finder(server).next(fixless(2)).exceptionOrNull())
    }
}
