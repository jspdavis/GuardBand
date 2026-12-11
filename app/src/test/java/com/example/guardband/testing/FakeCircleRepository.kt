package com.example.guardband.testing

import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.model.CircleRole
import com.example.guardband.data.repository.CircleError
import com.example.guardband.data.repository.CircleRepository
import com.example.guardband.data.repository.OwnCircle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * In-memory test double for [CircleRepository].
 */
class FakeCircleRepository(
    private val currentUid: String = "uid-1",
    private val currentName: String = "User A"
) : CircleRepository {

    val circlesFlow = MutableStateFlow<Result<List<Circle>>>(Result.success(emptyList()))
    private val membersByCircle = mutableMapOf<String, MutableStateFlow<Result<List<CircleMember>>>>()

    /** Invite code -> (circleId, expired). */
    val inviteCodes = mutableMapOf<String, Pair<String, Boolean>>()

    var joinResultOverride: Result<Circle>? = null
    var regenerateResult: Result<String>? = null
    var removeResult: Result<Unit> = Result.success(Unit)
    var leaveResult: Result<Unit> = Result.success(Unit)

    private var nextId = 1

    fun setMembers(circleId: String, members: List<CircleMember>) {
        membersByCircle.getOrPut(circleId) {
            MutableStateFlow(Result.success(emptyList()))
        }.value = Result.success(members)
    }

    fun failMembers(circleId: String, error: Throwable) {
        membersByCircle.getOrPut(circleId) {
            MutableStateFlow(Result.success(emptyList()))
        }.value = Result.failure(error)
    }

    fun activeMemberCollectors(circleId: String): Int =
        membersByCircle[circleId]?.subscriptionCount?.value ?: 0

    override fun observeMyCircles(): Flow<Result<List<Circle>>> = circlesFlow

    /** The codes [joinCircleByCode] was called with, in order. */
    val joinedCodes = mutableListOf<String>()

    override fun observeCircleMembers(circleId: String): Flow<Result<List<CircleMember>>> =
        membersByCircle.getOrPut(circleId) {
            MutableStateFlow(Result.success(emptyList()))
        }.map { it }

    /** How many times [ensureOwnCircle] was called. */
    var ensureCalls = 0
        private set

    /** Answers [ensureOwnCircle] instead of the default when set. */
    var ensureResultOverride: Result<OwnCircle.Outcome>? = null

    /** The band the account wears, read when [ensureOwnCircle] runs. */
    var ownBand: () -> String? = { null }

    /**
     * Like the real one: no band is NO_BAND; a Circle already there for the
     * band (its id is the band's id) is ALREADY_THERE; otherwise it is made,
     * with the account as its wearer.
     */
    override suspend fun ensureOwnCircle(): Result<OwnCircle.Outcome> {
        ensureCalls++
        ensureResultOverride?.let { return it }
        val band = ownBand() ?: return Result.success(OwnCircle.Outcome.NO_BAND)
        val current = circlesFlow.value.getOrNull().orEmpty()
        if (current.any { it.id == band }) return Result.success(OwnCircle.Outcome.ALREADY_THERE)
        val circle = Circle(
            id = band,
            ownerUid = currentUid,
            ownerName = currentName,
            createdAt = 1000L,
            memberCount = 1,
            bandId = band
        )
        setMembers(
            band,
            listOf(
                CircleMember(
                    uid = currentUid,
                    displayName = currentName,
                    role = CircleRole.WEARER,
                    isCurrentUser = true
                )
            )
        )
        circlesFlow.value = Result.success(current + circle)
        return Result.success(OwnCircle.Outcome.CREATED)
    }

    override suspend fun joinCircleByCode(code: String): Result<Circle> {
        joinedCodes += code
        joinResultOverride?.let { return it }
        val normalized = code.trim().uppercase()
        val entry = inviteCodes[normalized] ?: return Result.failure(CircleError.CodeNotFound)
        if (entry.second) return Result.failure(CircleError.CodeExpired)
        val circleId = entry.first
        val existingCircles = circlesFlow.value.getOrNull().orEmpty()
        if (existingCircles.any { it.id == circleId }) {
            return Result.failure(CircleError.AlreadyMember)
        }
        val circle = Circle(
            id = circleId,
            ownerName = "Joined Wearer",
            ownerUid = "owner-uid",
            inviteCode = normalized,
            inviteExpiresAt = Long.MAX_VALUE,
            memberCount = 2
        )
        circlesFlow.value = Result.success(existingCircles + circle)
        return Result.success(circle)
    }

    /** The codes [circleAlreadyJoined] was asked about, in order. */
    val alreadyJoinedChecks = mutableListOf<String>()
    var alreadyJoinedOverride: Result<Circle?>? = null

    /** The Circle the code names, if [circlesFlow] has it (the account is in it). */
    override suspend fun circleAlreadyJoined(code: String): Result<Circle?> {
        alreadyJoinedChecks += code
        alreadyJoinedOverride?.let { return it }
        val circleId = inviteCodes[code.trim().uppercase()]?.first ?: return Result.success(null)
        return Result.success(circlesFlow.value.getOrNull().orEmpty().firstOrNull { it.id == circleId })
    }

    /** How many times [regenerateInviteCode] was called. */
    var regenerateCalls = 0
        private set

    override suspend fun regenerateInviteCode(circleId: String): Result<String> {
        regenerateCalls++
        regenerateResult?.let { return it }
        val newCode = "NEW00${nextId++}"
        val current = circlesFlow.value.getOrNull().orEmpty()
        circlesFlow.value = Result.success(
            current.map { if (it.id == circleId) it.copy(inviteCode = newCode) else it }
        )
        return Result.success(newCode)
    }

    override suspend fun removeMember(circleId: String, memberUid: String): Result<Unit> {
        if (removeResult.isSuccess) {
            val flow = membersByCircle[circleId]
            val current = flow?.value?.getOrNull().orEmpty()
            flow?.value = Result.success(current.filterNot { it.uid == memberUid })
        }
        return removeResult
    }

    override suspend fun leaveCircle(circleId: String): Result<Unit> {
        if (leaveResult.isSuccess) {
            val current = circlesFlow.value.getOrNull().orEmpty()
            circlesFlow.value = Result.success(current.filterNot { it.id == circleId })
        }
        return leaveResult
    }

    var revokeResult: Result<Unit> = Result.success(Unit)
    var deleteResult: Result<Unit> = Result.success(Unit)
    var refreshResult: Result<Unit> = Result.success(Unit)
    var removeAccountResult: Result<Unit> = Result.success(Unit)
    var refreshCalls = 0
    var removeAccountCalls = 0

    override suspend fun revokeInvite(circleId: String): Result<Unit> {
        if (revokeResult.isSuccess) {
            val current = circlesFlow.value.getOrNull().orEmpty()
            circlesFlow.value = Result.success(
                current.map { if (it.id == circleId) it.copy(inviteCode = "", inviteExpiresAt = 0L) else it }
            )
        }
        return revokeResult
    }

    override suspend fun deleteCircle(circleId: String): Result<Unit> {
        if (deleteResult.isSuccess) {
            val current = circlesFlow.value.getOrNull().orEmpty()
            circlesFlow.value = Result.success(current.filterNot { it.id == circleId })
        }
        return deleteResult
    }

    /** (circleId, memberUid, primary) for each [setPrimary], in order. */
    val primaryCalls = mutableListOf<Triple<String, String, Boolean>>()
    var setPrimaryResult: Result<Unit>? = null
    var stepDownCalls = mutableListOf<String>()
    var stepDownResult: Result<Unit> = Result.success(Unit)

    /** circleId -> (uid -> number) for [sharedPhones]. */
    val phonesByCircle = mutableMapOf<String, Map<String, String>>()
    var sharedPhonesResult: Result<Map<String, String>>? = null

    /**
     * Like the real one: at most three, a free slot taken in order; the
     * Circle in [circlesFlow] and the members gain or lose it.
     */
    override suspend fun setPrimary(circleId: String, memberUid: String, primary: Boolean): Result<Unit> {
        primaryCalls += Triple(circleId, memberUid, primary)
        setPrimaryResult?.let { return it }
        val circle = circlesFlow.value.getOrNull().orEmpty().firstOrNull { it.id == circleId }
            ?: return Result.failure(CircleError.NotMember)
        val next = when {
            primary && memberUid in circle.primaryUids -> circle.primaryUids
            primary && circle.primaryUids.size >= 3 -> return Result.failure(CircleError.PrimaryFull)
            primary -> circle.primaryUids + memberUid
            else -> circle.primaryUids - memberUid
        }
        applyPrimary(circleId, next)
        return Result.success(Unit)
    }

    override suspend fun stepDownAsPrimary(circleId: String): Result<Unit> {
        stepDownCalls += circleId
        if (stepDownResult.isSuccess) {
            val circle = circlesFlow.value.getOrNull().orEmpty().firstOrNull { it.id == circleId }
            if (circle != null) applyPrimary(circleId, circle.primaryUids - currentUid)
        }
        return stepDownResult
    }

    override suspend fun sharedPhones(circleId: String): Result<Map<String, String>> =
        sharedPhonesResult ?: Result.success(phonesByCircle[circleId].orEmpty())

    private fun applyPrimary(circleId: String, uids: List<String>) {
        val current = circlesFlow.value.getOrNull().orEmpty()
        circlesFlow.value = Result.success(current.map { if (it.id == circleId) it.copy(primaryUids = uids) else it })
        membersByCircle[circleId]?.let { flow ->
            val members = flow.value.getOrNull() ?: return@let
            flow.value = Result.success(members.map { it.copy(isPrimary = it.uid in uids) })
        }
    }

    override suspend fun refreshMyMemberships(): Result<Unit> {
        refreshCalls++
        return refreshResult
    }

    override suspend fun removeAccountFromCircles(): Result<Unit> {
        removeAccountCalls++
        if (removeAccountResult.isSuccess) circlesFlow.value = Result.success(emptyList())
        return removeAccountResult
    }
}
