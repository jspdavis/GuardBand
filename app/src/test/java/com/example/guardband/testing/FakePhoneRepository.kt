package com.example.guardband.testing

import com.example.guardband.data.repository.PhoneError
import com.example.guardband.data.repository.PhoneRepository
import com.example.guardband.data.repository.PhoneWritePlan
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** In-memory [PhoneRepository]: the same input rule as the real one ([PhoneWritePlan.inputOf]). */
class FakePhoneRepository(
    stored: String? = null,
    var suggested: String? = null
) : PhoneRepository {

    val phone = MutableStateFlow<Result<String?>>(Result.success(stored))

    /** Every [savePhone] argument, in order. */
    val saved = mutableListOf<String?>()

    /** Answers [savePhone] instead of storing when set. */
    var saveResult: Result<String?>? = null

    override fun observeOwnPhone(): Flow<Result<String?>> = phone

    override fun suggestedPhone(): String? = suggested

    override suspend fun savePhone(raw: String?): Result<String?> {
        saved += raw
        saveResult?.let { return it }
        val next = when (val input = PhoneWritePlan.inputOf(raw)) {
            PhoneWritePlan.Input.Invalid -> return Result.failure(PhoneError.Invalid)
            PhoneWritePlan.Input.Remove -> null
            is PhoneWritePlan.Input.Store -> input.phone
        }
        phone.value = Result.success(next)
        return Result.success(next)
    }
}
