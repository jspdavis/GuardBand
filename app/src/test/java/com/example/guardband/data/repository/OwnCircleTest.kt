package com.example.guardband.data.repository

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class OwnCircleTest {

    /** Answers the reads in order, and counts the creates. */
    private class Calls(reads: List<Result<Boolean>>, val createResult: Result<Unit> = Result.success(Unit)) {
        private val pending = ArrayDeque(reads)
        var readCount = 0
        var createCount = 0

        suspend fun exists(): Result<Boolean> {
            readCount++
            return pending.removeFirst()
        }

        suspend fun create(): Result<Unit> {
            createCount++
            return createResult
        }
    }

    private suspend fun ensure(calls: Calls) = OwnCircle.ensure(calls::exists, calls::create)

    @Test
    fun `a Circle already there is left alone`() = runTest {
        val calls = Calls(listOf(Result.success(true)))
        assertEquals(OwnCircle.Outcome.ALREADY_THERE, ensure(calls).getOrThrow())
        assertEquals(0, calls.createCount)
    }

    @Test
    fun `an absent Circle is made once`() = runTest {
        val calls = Calls(listOf(Result.success(false)))
        assertEquals(OwnCircle.Outcome.CREATED, ensure(calls).getOrThrow())
        assertEquals(1, calls.createCount)
        assertEquals(1, calls.readCount)
    }

    @Test
    fun `the race - a claim makes the Circle between the read and the create, and that is success`() = runTest {
        // The Home gate reads "absent"; claimBand's own write lands first; the
        // rules then refuse the gate's create, since the Circle is no longer absent.
        val calls = Calls(
            listOf(Result.success(false), Result.success(true)),
            createResult = Result.failure(CircleError.PermissionDenied)
        )
        assertEquals(OwnCircle.Outcome.ALREADY_THERE, ensure(calls).getOrThrow())
        assertEquals(1, calls.createCount)
        assertEquals(2, calls.readCount)
    }

    @Test
    fun `a refused create with still no Circle is the create's failure`() = runTest {
        val calls = Calls(
            listOf(Result.success(false), Result.success(false)),
            createResult = Result.failure(CircleError.PermissionDenied)
        )
        assertSame(CircleError.PermissionDenied, ensure(calls).exceptionOrNull())
    }

    @Test
    fun `a refused create whose second read fails is the create's failure`() = runTest {
        val calls = Calls(
            listOf(Result.success(false), Result.failure(CircleError.Network)),
            createResult = Result.failure(CircleError.PermissionDenied)
        )
        assertSame(CircleError.PermissionDenied, ensure(calls).exceptionOrNull())
    }

    @Test
    fun `a failed first read is a failure and never a create`() = runTest {
        val calls = Calls(listOf(Result.failure(CircleError.Network)))
        assertSame(CircleError.Network, ensure(calls).exceptionOrNull())
        assertEquals(0, calls.createCount)
    }
}
