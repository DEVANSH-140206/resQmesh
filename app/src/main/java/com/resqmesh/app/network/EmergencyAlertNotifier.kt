package com.resqmesh.app.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.resqmesh.app.MainActivity
import com.resqmesh.app.domain.model.EmergencyMessage
import java.util.concurrent.ConcurrentHashMap

/**
 * Handles incoming SOS distress alert notifications and physical vibration feedback.
 *
 * Requirements:
 * - Vibrate receiving phone on newly received emergency SOS.
 * - Display prominent high-priority incoming SOS alert showing sender ID and urgency.
 * - Respect Android notification and vibration permissions.
 * - Avoid repeated vibration for duplicate SOS IDs.
 * - Support background reception where Android permits it.
 */
object EmergencyAlertNotifier {

    private const val TAG = "ResQMeshSOS"
    private const val CHANNEL_ID = "resqmesh_sos_distress_alerts"
    private const val CHANNEL_NAME = "Emergency SOS Alerts"

    // Set of message IDs already alerted to prevent repeated vibration on duplicates
    private val alertedMessageIds = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    /**
     * Alerts user with vibration and a high-priority system notification when a new SOS is received.
     * Guaranteed to execute at most once per unique [message.messageId].
     */
    fun notifyIncomingSos(context: Context, message: EmergencyMessage) {
        if (!alertedMessageIds.add(message.messageId)) {
            // Already alerted for this message ID (duplicate protection)
            return
        }

        android.util.Log.i(TAG, "INCOMING_SOS_ALERT: id=${message.messageId}, sender=${message.senderId}, priority=${message.priority}")

        // 1. Trigger haptic vibration feedback
        triggerVibration(context)

        // 2. Display high-priority notification
        showNotification(context, message)
    }

    private fun triggerVibration(context: Context) {
        try {
            val pattern = longArrayOf(0, 450, 180, 450, 180, 700)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                val vibrator = vibratorManager?.defaultVibrator
                if (vibrator?.hasVibrator() == true) {
                    val effect = VibrationEffect.createWaveform(pattern, -1)
                    vibrator.vibrate(effect)
                }
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (vibrator?.hasVibrator() == true) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
                    } else {
                        @Suppress("DEPRECATION")
                        vibrator.vibrate(pattern, -1)
                    }
                }
            }
        } catch (e: Exception) {
            android.util.Log.w(TAG, "Vibration failed: ${e.message}")
        }
    }

    private fun showNotification(context: Context, message: EmergencyMessage) {
        try {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Urgent distress signals received from offline mesh peers"
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 450, 180, 450, 180, 700)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                notificationManager.createNotificationChannel(channel)
            }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("MESSAGE_ID", message.messageId)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                message.messageId.hashCode(),
                openIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val urgencyTitle = "EMERGENCY SOS: ${message.senderId}"
            val urgencySubtitle = "${message.priority.name} PRIORITY • ${message.emergencyType.name.replace('_', ' ')}"
            val details = message.message?.takeIf { it.isNotBlank() } ?: "Immediate assistance requested by peer device."

            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setContentTitle(urgencyTitle)
                .setContentText(urgencySubtitle)
                .setStyle(NotificationCompat.BigTextStyle().bigText("$urgencySubtitle\n$details"))
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            notificationManager.notify(message.messageId.hashCode(), notif)
        } catch (e: Exception) {
            android.util.Log.w(TAG, "Notification post failed: ${e.message}")
        }
    }

    fun clearAlertedCache() {
        alertedMessageIds.clear()
    }
}
