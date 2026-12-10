package com.example.guardband.ui.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.guardband.data.RepositoryProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The alarm notification's **Acknowledge** (Batch C1): in one step it stops
 * this phone's alarm and writes the acknowledgement
 * (`incidentAcks/{band}/{seq}/{uid}`).
 *
 * The stop comes first and does not wait for the write: [PanicAlarmSignals]
 * tells the watch service at once, which silences the sound and re-posts the
 * notification calmly. The write then goes through the repository; offline
 * it queues and lands later, and a refusal (the account is no longer a
 * guardian of that band) changes nothing else. Nothing is logged.
 *
 * Not exported: only this app's own immutable PendingIntent reaches it. A
 * broadcast rather than an Activity, so it works from the lock screen
 * without unlocking (where the phone shows the action at all).
 */
class PanicAckReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ACKNOWLEDGE) return
        val bandId = intent.getStringExtra(EXTRA_BAND)?.takeIf { it.isNotBlank() } ?: return
        val sequenceId = intent.getLongExtra(EXTRA_SEQUENCE, -1L).takeIf { it >= 0 } ?: return

        PanicAlarmSignals.shared.markAcknowledged(PanicKey(bandId, sequenceId))

        val pending = goAsync()
        scope.launch {
            try {
                withTimeoutOrNull(WRITE_BUDGET_MS) {
                    RepositoryProvider.alertRepositoryFor(bandId).acknowledgePanic(sequenceId)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_ACKNOWLEDGE = "com.example.guardband.action.ACKNOWLEDGE_PANIC"
        private const val EXTRA_BAND = "com.example.guardband.extra.ACK_BAND"
        private const val EXTRA_SEQUENCE = "com.example.guardband.extra.ACK_SEQUENCE"

        /** Under goAsync's ten seconds; an offline write keeps queuing in the SDK after it. */
        private const val WRITE_BUDGET_MS = 8_000L

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        fun intent(context: Context, bandId: String, sequenceId: Long): Intent =
            Intent(context, PanicAckReceiver::class.java)
                .setAction(ACTION_ACKNOWLEDGE)
                .putExtra(EXTRA_BAND, bandId)
                .putExtra(EXTRA_SEQUENCE, sequenceId)
    }
}
