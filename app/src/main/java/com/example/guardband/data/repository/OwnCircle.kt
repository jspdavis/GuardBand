package com.example.guardband.data.repository

import kotlinx.coroutines.CancellationException

/**
 * Makes sure the account's band has its Circle (2026-12-10), **idempotently**:
 * create only if absent, never overwrite. Pure over two calls, so the race
 * it has to survive is a plain JVM test.
 *
 * **The race.** The Home gate reads "absent", and before its create lands a
 * pairing ([FirebaseBandRepository.claimBand]) makes the same Circle in its
 * own write. The rules accept a create only while the Circle is absent, so
 * the second write is refused. That refusal is not a failure: read again,
 * and a Circle that is there now is what was wanted.
 */
object OwnCircle {

    enum class Outcome {
        /** The account wears no band: nothing to make. */
        NO_BAND,

        /** It was already there (or a racing write made it). */
        ALREADY_THERE,

        /** This call made it. */
        CREATED
    }

    /**
     * [exists] reads whether the band's Circle is stored (a failure is a
     * failure: "could not tell" is never "absent"). [create] writes it.
     */
    suspend fun ensure(
        exists: suspend () -> Result<Boolean>,
        create: suspend () -> Result<Unit>
    ): Result<Outcome> {
        val before = exists().getOrElse { return Result.failure(it) }
        if (before) return Result.success(Outcome.ALREADY_THERE)

        val created = create()
        if (created.isSuccess) return Result.success(Outcome.CREATED)
        val error = created.exceptionOrNull()
        if (error is CancellationException) throw error

        // Refused: most likely a racing write made it first. Only a Circle
        // that is there now turns the refusal into success.
        val after = exists().getOrNull()
        return if (after == true) Result.success(Outcome.ALREADY_THERE)
        else Result.failure(error ?: CircleError.Network)
    }
}
