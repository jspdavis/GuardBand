package com.example.guardband.data

import android.content.Context
import com.example.guardband.data.repository.AlertRepository
import com.example.guardband.data.repository.AuthRepository
import com.example.guardband.data.repository.BandRepository
import com.example.guardband.data.repository.BandSelectionStore
import com.example.guardband.data.repository.CircleRepository
import com.example.guardband.data.repository.CircleSelectionStore
import com.example.guardband.data.repository.ContactRepository
import com.example.guardband.data.repository.DisplayNameRepository
import com.example.guardband.data.repository.FirebaseAlertRepository
import com.example.guardband.data.repository.FirebaseAuthRepository
import com.example.guardband.data.repository.FirebaseBandRepository
import com.example.guardband.data.repository.FirebaseCircleRepository
import com.example.guardband.data.repository.FirebaseContactRepository
import com.example.guardband.data.repository.FirebaseDisplayNameRepository
import com.example.guardband.data.repository.FirebasePhoneRepository
import com.example.guardband.data.repository.FirebaseShareTokenRepository
import com.example.guardband.data.repository.FirebaseUserProfileRepository
import com.example.guardband.data.repository.PendingInviteStore
import com.example.guardband.data.repository.PhoneRepository
import com.example.guardband.data.repository.ShareTokenRepository
import com.example.guardband.data.repository.UserProfileRepository
import com.example.guardband.data.repository.WatchedBandAlertRepository

/**
 * Manual wiring for repositories (no DI framework).
 *
 * Auth, the user profile, contacts and alerts are all on Firebase.
 *
 * The InMemory* implementations stay in the codebase as the unit-test
 * doubles and are deliberately not wired here. Firebase instances
 * come from [FirebaseProvider], so this object has no Firebase imports of its
 * own.
 *
 * [bandSelectionStore] requires the application [Context] for
 * SharedPreferences; call [init] once in Application.onCreate before any
 * repository is used.
 */
object RepositoryProvider {

    private lateinit var _bandSelectionStore: BandSelectionStore
    private lateinit var _circleSelectionStore: CircleSelectionStore

    /**
     * Must be called in Application.onCreate before any lazy val below is
     * first accessed. Safe to call more than once (idempotent after the
     * first call).
     */
    fun init(context: Context) {
        if (!::_bandSelectionStore.isInitialized) {
            _bandSelectionStore = BandSelectionStore(
                context.getSharedPreferences("band_selection", Context.MODE_PRIVATE)
            )
        }
        if (!::_circleSelectionStore.isInitialized) {
            _circleSelectionStore = CircleSelectionStore(
                context.getSharedPreferences("circle_selection", Context.MODE_PRIVATE)
            )
        }
        if (!::_pendingInviteStore.isInitialized) {
            _pendingInviteStore = PendingInviteStore(
                context.getSharedPreferences("pending_invite", Context.MODE_PRIVATE)
            )
        }
    }

    private lateinit var _pendingInviteStore: PendingInviteStore

    /** An invite code from a tapped `/join` link, until the account can use it. */
    val pendingInviteStore: PendingInviteStore
        get() = _pendingInviteStore

    val userProfileRepository: UserProfileRepository by lazy {
        FirebaseUserProfileRepository(FirebaseProvider.database)
    }

    val authRepository: AuthRepository by lazy {
        FirebaseAuthRepository(FirebaseProvider.auth, userProfileRepository)
    }

    val contactRepository: ContactRepository by lazy {
        FirebaseContactRepository(FirebaseProvider.database, FirebaseProvider.auth)
    }

    /** The account's own mobile number, and its copies in the Circles it guards. */
    val phoneRepository: PhoneRepository by lazy {
        FirebasePhoneRepository(FirebaseProvider.database, FirebaseProvider.auth)
    }

    /** The account's display name, and its copies in every Circle it is in. */
    val displayNameRepository: DisplayNameRepository by lazy {
        FirebaseDisplayNameRepository(FirebaseProvider.database, FirebaseProvider.auth)
    }

    /**
     * The bands the account wears or watches, read live from Firebase: its
     * own band and the band of each Circle it is in.
     */
    val bandRepository: BandRepository by lazy {
        FirebaseBandRepository(FirebaseProvider.database, FirebaseProvider.auth, circleRepository, shareTokenRepository)
    }

    /** The own band's share token, for its live incident page (feature/web-share, docs/web-share.md). */
    val shareTokenRepository: ShareTokenRepository by lazy {
        FirebaseShareTokenRepository(FirebaseProvider.database, FirebaseProvider.auth)
    }

    /** The band Track shows, persisted across restarts. */
    val bandSelectionStore: BandSelectionStore
        get() = _bandSelectionStore

    /** The user's active Circle choice on Track, persisted per phone. */
    val circleSelectionStore: CircleSelectionStore
        get() = _circleSelectionStore

    /** Circles: the only way one account watches another's band. */
    val circleRepository: CircleRepository by lazy {
        FirebaseCircleRepository(FirebaseProvider.database, FirebaseProvider.auth)
    }

    /**
     * Follows [bandRepository] rather than capturing a band id, so one
     * instance serves every account this process signs in: it can never keep
     * reading the previous account's band. ViewModels never choose which band
     * to read.
     */
    val alertRepository: AlertRepository by lazy {
        WatchedBandAlertRepository(bandRepository, ::alertRepositoryFor, _bandSelectionStore)
    }

    /**
     * Reads one named band. For code that has already picked the band and
     * needs the id and the reads to agree (the alert watch keys its
     * high-water mark by it); screens use [alertRepository].
     */
    fun alertRepositoryFor(bandId: String): AlertRepository =
        FirebaseAlertRepository(FirebaseProvider.database, bandId, FirebaseProvider.auth)
}