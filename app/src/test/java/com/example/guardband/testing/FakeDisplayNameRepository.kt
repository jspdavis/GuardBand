package com.example.guardband.testing

import com.example.guardband.data.repository.DisplayNameError
import com.example.guardband.data.repository.DisplayNameRepository
import com.example.guardband.data.repository.DisplayNameWritePlan

/** In-memory [DisplayNameRepository]: the same input rule as the real one ([DisplayNameWritePlan.inputOf]). */
class FakeDisplayNameRepository(var stored: String? = null) : DisplayNameRepository {

    /** Every [saveDisplayName] argument, in order. */
    val saved = mutableListOf<String?>()

    /** Answers [saveDisplayName] instead of storing when set. */
    var saveResult: Result<String?>? = null

    override suspend fun saveDisplayName(raw: String?): Result<String?> {
        saved += raw
        saveResult?.let { return it }
        val next = when (val input = DisplayNameWritePlan.inputOf(raw)) {
            DisplayNameWritePlan.Input.TooLong -> return Result.failure(DisplayNameError.TooLong)
            DisplayNameWritePlan.Input.Invalid -> return Result.failure(DisplayNameError.Invalid)
            DisplayNameWritePlan.Input.Reset -> null
            is DisplayNameWritePlan.Input.Store -> input.name
        }
        stored = next
        return Result.success(next)
    }
}
