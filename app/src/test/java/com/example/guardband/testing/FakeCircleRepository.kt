package com.example.guardband.testing

import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.model.CircleRole
import com.example.guardband.data.repository.CircleError
import com.example.guardband.data.repository.CircleRepository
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

    var createResultOverride: Result<Circle>? = null
    var joinResultOverride: Result<Circle>? = null
    var renameResult: Result<Unit> = Result.success(Unit)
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

    /** The names [createCircle] was called with, in order. */
    val createdNames = mutableListOf<String>()

    override fun observeCircleMembers(circleId: String): Flow<Result<List<CircleMember>>> =
        membersByCircle.getOrPut(circleId) {
            MutableStateFlow(Result.success(emptyList()))
        }.map { it }

    override suspend fun createCircle(name: String): Result<Circle> {
        createdNames += name
        createResultOverride?.let { return it }
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return Result.failure(CircleError.InvalidName)

        val id = "circle-${nextId++}"
        val code = "CODE0${nextId}"
        val circle = Circle(
            id = id,
            name = trimmed,
            ownerUid = currentUid,
            inviteCode = code,
            inviteExpiresAt = Long.MAX_VALUE,
            createdAt = 1000L,
            memberCount = 1
        )
        inviteCodes[code] = id to false
        setMembers(
            id,
            listOf(
                CircleMember(
                    uid = currentUid,
                    displayName = currentName,
                    role = CircleRole.WEARER,
                    isCurrentUser = true
                )
            )
        )
        val current = circlesFlow.value.getOrNull().orEmpty()
        circlesFlow.value = Result.success(current + circle)
        return Result.success(circle)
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
            name = "Joined Circle",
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

    override suspend fun renameCircle(circleId: String, newName: String): Result<Unit> {
        if (renameResult.isSuccess) {
            val current = circlesFlow.value.getOrNull().orEmpty()
            circlesFlow.value = Result.success(
                current.map { if (it.id == circleId) it.copy(name = newName.trim()) else it }
            )
        }
        return renameResult
    }

    override suspend fun regenerateInviteCode(circleId: String): Result<String> {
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
