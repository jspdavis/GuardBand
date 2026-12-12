package com.example.guardband.testing

import com.example.guardband.data.repository.ShareTokenRepository

/** A [ShareTokenRepository] that answers [result] and counts its calls. */
class FakeShareTokenRepository(
    var result: Result<String?> = Result.success("AbCdEfGhIjKlMnOpQrSt_-")
) : ShareTokenRepository {

    var ensureCalls = 0
        private set

    override suspend fun ensureShareToken(): Result<String?> {
        ensureCalls++
        return result
    }
}
