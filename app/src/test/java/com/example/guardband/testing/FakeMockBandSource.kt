package com.example.guardband.testing

import com.example.guardband.ui.onboarding.MockBandError
import com.example.guardband.ui.onboarding.MockBandSource

/**
 * [MockBandSource] with a stored identity a test can see: [bandId] answers
 * with the queued failures first, then [storedId]; [newBandId] replaces
 * [storedId] with a fresh id (`NewMockUid1`, `NewMockUid2`, ...) unless a
 * failure is queued for it.
 */
class FakeMockBandSource(var storedId: String = "MockUid123") : MockBandSource {

    /** What [bandId] fails with, one per call, before it succeeds. */
    val signInFailures = ArrayDeque<MockBandError>()

    /** What [newBandId] fails with, one per call, before it succeeds. */
    val newIdFailures = ArrayDeque<MockBandError>()

    var bandIdCalls = 0
        private set
    var newBandIdCalls = 0
        private set

    private var nextId = 1

    override suspend fun bandId(): Result<String> {
        bandIdCalls++
        signInFailures.removeFirstOrNull()?.let { return Result.failure(it) }
        return Result.success(storedId)
    }

    override suspend fun newBandId(): Result<String> {
        newBandIdCalls++
        newIdFailures.removeFirstOrNull()?.let { return Result.failure(it) }
        storedId = "NewMockUid${nextId++}"
        return Result.success(storedId)
    }
}
