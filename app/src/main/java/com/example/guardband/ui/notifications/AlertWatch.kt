package com.example.guardband.ui.notifications

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.guardband.data.RepositoryProvider

/**
 * Starts and stops [AlertWatchService]. The only way in, so the conditions
 * live in one place ([shouldRun]).
 *
 * Call [start] from foreground code only: Android 12 and later refuse to
 * start a foreground service from the background.
 */
object AlertWatch {

    /** The switch is on, someone is signed in, and the phone lets the app post. */
    fun shouldRun(enabled: Boolean, signedIn: Boolean, notificationsAllowed: Boolean): Boolean =
        enabled && signedIn && notificationsAllowed

    /** Starts the watch if [shouldRun]; the Home host calls this once its gate opens. */
    fun startIfEnabled(context: Context) {
        val run = shouldRun(
            enabled = AlertNotificationPrefs.from(context).watchEnabled,
            signedIn = RepositoryProvider.authRepository.isLoggedIn(),
            notificationsAllowed = notificationsAllowed(context)
        )
        if (run) start(context)
    }

    /** The phone lets the app post notifications right now. */
    fun notificationsAllowed(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    /**
     * The runtime prompt exists (API 33+) and has not been granted. The
     * system may still refuse to show it (asked and refused twice), in which
     * case the request answers "denied" at once.
     */
    fun canAskPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    /**
     * Where this phone stands, for the alert-notifications offer
     * ([AlertPermission.of]): it reads the rationale flag, which only an
     * Activity can, and the "asked before" mark ([AlertNotificationPrefs.permissionRequested]).
     */
    fun permissionState(activity: Activity, askedBefore: Boolean): AlertPermission =
        AlertPermission.of(
            allowed = notificationsAllowed(activity),
            sdkInt = Build.VERSION.SDK_INT,
            granted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED,
            askedBefore = askedBefore,
            rationale = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
        )

    /** This app's page in the notification settings; the app's details page before API 26. */
    fun notificationSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.fromParts("package", context.packageName, null))
        }

    fun start(context: Context) {
        try {
            ContextCompat.startForegroundService(context, intent(context))
        } catch (e: IllegalStateException) {
            // Started from the background after all; the next foreground
            // visit to Home tries again.
        }
    }

    fun stop(context: Context) {
        context.stopService(intent(context))
    }

    private fun intent(context: Context) = Intent(context, AlertWatchService::class.java)
}
