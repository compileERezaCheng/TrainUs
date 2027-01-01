package com.compileerezacheng.trainus

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.compileerezacheng.trainus.data.VerifiedLogin
import com.compileerezacheng.trainus.ui.body.isBodyFigurePending
import com.compileerezacheng.trainus.ui.withAppLanguage
import com.google.firebase.auth.FirebaseAuth
import java.util.Calendar
import java.util.TimeZone

internal data class NotificationPreferences(
    val friendRequests: Boolean = false,
    val groupMessages: Boolean = false,
    val workoutReminder: Boolean = false,
    val hour: Int = 18,
    val minute: Int = 0,
)

internal data class AppNotificationRoute(val uid: String, val destination: String, val groupId: String? = null)

internal fun nextReminderMillis(hour: Int, minute: Int, now: Long, timeZone: TimeZone = TimeZone.getDefault()): Long =
    Calendar.getInstance(timeZone).apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        if (timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1)
    }.timeInMillis

internal object NotificationCenter {
    const val EXTRA_UID = "trainus.notification.uid"
    const val EXTRA_DESTINATION = "trainus.notification.destination"
    const val EXTRA_GROUP_ID = "trainus.notification.group"
    const val FRIEND_REQUESTS = "friend_requests"
    const val GROUP = "group"
    const val TRAINING = "training"
    private const val PREFS = "notification_preferences"
    private const val ACTIVE_UID = "active_uid"
    private const val FRIEND_CHANNEL = "friend_requests"
    private const val GROUP_CHANNEL = "group_messages"
    private const val REMINDER_CHANNEL = "workout_reminder"
    @Volatile var appInForeground = false
    @Volatile var activeChatGroupId: String? = null

    fun route(intent: Intent?): AppNotificationRoute? {
        val uid = intent?.getStringExtra(EXTRA_UID)?.takeIf(String::isNotBlank) ?: return null
        val destination = intent.getStringExtra(EXTRA_DESTINATION) ?: return null
        if (destination == GROUP) {
            val groupId = intent.getStringExtra(EXTRA_GROUP_ID)?.takeIf(String::isNotBlank) ?: return null
            return AppNotificationRoute(uid, destination, groupId)
        }
        return AppNotificationRoute(uid, destination)
    }

    fun clearRoute(intent: Intent?) {
        intent?.removeExtra(EXTRA_UID)
        intent?.removeExtra(EXTRA_DESTINATION)
        intent?.removeExtra(EXTRA_GROUP_ID)
    }

    fun preferences(context: Context, uid: String): NotificationPreferences {
        val values = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return NotificationPreferences(
            values.getBoolean("$uid.friend", false),
            values.getBoolean("$uid.group", false),
            values.getBoolean("$uid.reminder", false),
            values.getInt("$uid.hour", 18),
            values.getInt("$uid.minute", 0),
        )
    }

    fun savePreferences(context: Context, uid: String, value: NotificationPreferences) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("$uid.friend", value.friendRequests)
            .putBoolean("$uid.group", value.groupMessages)
            .putBoolean("$uid.reminder", value.workoutReminder)
            .putInt("$uid.hour", value.hour)
            .putInt("$uid.minute", value.minute)
            .apply()
        if (value.workoutReminder) scheduleReminder(context, uid, value)
        else cancelReminder(context, uid)
    }

    fun activateAccount(context: Context, uid: String?) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val oldUid = prefs.getString(ACTIVE_UID, null)
        if (oldUid != null && oldUid != uid) {
            cancelReminder(context, oldUid)
            NotificationManagerCompat.from(context).cancelAll()
            clearAccountData(context, oldUid)
        }
        if (uid == null) {
            VerifiedLogin.signedOut(context)
            prefs.edit().remove(ACTIVE_UID).apply()
            return
        }
        prefs.edit().putString(ACTIVE_UID, uid).apply()
        val settings = preferences(context, uid)
        if (settings.workoutReminder) scheduleReminder(context, uid, settings)
        else cancelReminder(context, uid)
    }

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel(FRIEND_CHANNEL, context.getString(R.string.notification_channel_friends), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(GROUP_CHANNEL, context.getString(R.string.notification_channel_groups), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(REMINDER_CHANNEL, context.getString(R.string.notification_channel_reminder), NotificationManager.IMPORTANCE_DEFAULT),
        ))
    }

    fun showFriendRequest(context: Context, uid: String, eventId: String) {
        if (!appInForeground || !preferences(context, uid).friendRequests) return
        post(
            context, uid, eventId, FRIEND_CHANNEL, FRIEND_REQUESTS,
            context.getString(R.string.notification_friend_title),
            context.getString(R.string.notification_friend_text),
        )
    }

    fun showGroupMessage(context: Context, uid: String, groupId: String, groupName: String, eventId: String) {
        if (!appInForeground || activeChatGroupId == groupId || !preferences(context, uid).groupMessages) return
        post(
            context, uid, eventId, GROUP_CHANNEL, GROUP, context.getString(R.string.notification_group_title),
            context.getString(R.string.notification_group_text, groupName),
            groupId,
        )
    }

    fun showSocialPush(context: Context, data: Map<String, String>) {
        val uid = data["uid"] ?: return
        val eventId = data["eventId"]?.takeIf(String::isNotBlank) ?: return
        if (appInForeground || FirebaseAuth.getInstance().currentUser?.uid != uid || !VerifiedLogin.isFor(context, uid)) return
        val localized = context.withAppLanguage()
        val settings = preferences(localized, uid)
        createChannels(localized)
        when (data["destination"]) {
            FRIEND_REQUESTS -> if (settings.friendRequests) post(
                localized, uid, eventId, FRIEND_CHANNEL, FRIEND_REQUESTS,
                localized.getString(R.string.notification_friend_title),
                localized.getString(R.string.notification_friend_text),
            )
            GROUP -> if (settings.groupMessages) {
                val groupId = data["groupId"]?.takeIf(String::isNotBlank) ?: return
                post(
                    localized, uid, eventId, GROUP_CHANNEL, GROUP,
                    localized.getString(R.string.notification_group_title),
                    localized.getString(R.string.notification_private_text),
                    groupId,
                )
            }
        }
    }

    fun showWorkoutReminder(context: Context, uid: String) {
        if (!notificationsAllowed(context)) return
        post(
            context, uid, "workout-reminder", REMINDER_CHANNEL, TRAINING,
            context.getString(R.string.notification_reminder_title),
            context.getString(R.string.notification_reminder_text),
        )
    }

    fun rescheduleActiveReminder(context: Context) {
        val uid = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ACTIVE_UID, null) ?: return
        activateAccount(context, uid.takeIf { FirebaseAuth.getInstance().currentUser?.uid == uid })
    }

    /** Clears what Firebase can restore. The workouts exist only on this device, so they always stay. */
    private fun clearAccountData(context: Context, uid: String) {
        context.getSharedPreferences("profile-cache", Context.MODE_PRIVATE).edit()
            .remove("$uid.nick").remove("$uid.photoGeneration").apply()
        if (!context.isBodyFigurePending(uid)) context.deleteSharedPreferences("body-$uid")
    }

    fun notificationsAllowed(context: Context) =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    private fun post(
        context: Context,
        uid: String,
        eventId: String,
        channel: String,
        destination: String,
        title: String,
        message: String,
        groupId: String? = null,
    ) {
        if (!notificationsAllowed(context)) return
        val localized = context.withAppLanguage()
        val intent = Intent(localized, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_UID, uid)
            putExtra(EXTRA_DESTINATION, destination)
            groupId?.let { putExtra(EXTRA_GROUP_ID, it) }
        }
        val requestCode = "$uid:$destination:$eventId".hashCode()
        val pending = PendingIntent.getActivity(
            localized, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(localized, channel)
            .setSmallIcon(R.drawable.ic_stat_trainus)
            .setContentTitle(title)
            .setContentText(message)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(localized, channel)
                    .setSmallIcon(R.drawable.ic_stat_trainus)
                    .setContentTitle(localized.getString(R.string.app_name))
                    .setContentText(localized.getString(R.string.notification_private_text))
                    .build(),
            )
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(localized).notify(requestCode, notification)
    }

    private fun scheduleReminder(context: Context, uid: String, value: NotificationPreferences) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val pending = reminderIntent(context, uid)
        alarm.cancel(pending)
        alarm.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            nextReminderMillis(value.hour, value.minute, System.currentTimeMillis()),
            pending,
        )
    }

    internal fun hasScheduledReminder(context: Context, uid: String) =
        reminderIntent(context, uid, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) != null

    private fun cancelReminder(context: Context, uid: String) {
        reminderIntent(context, uid)?.let { pending ->
            context.getSystemService(AlarmManager::class.java).cancel(pending)
            pending.cancel()
        }
    }

    private fun reminderIntent(
        context: Context,
        uid: String,
        flags: Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    ) = PendingIntent.getBroadcast(
        context,
        uid.hashCode(),
        Intent(context, WorkoutReminderReceiver::class.java).putExtra(EXTRA_UID, uid),
        flags,
    )
}

internal class WorkoutReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val uid = intent.getStringExtra(NotificationCenter.EXTRA_UID) ?: return
        if (FirebaseAuth.getInstance().currentUser?.uid != uid) {
            NotificationCenter.activateAccount(context, null)
            return
        }
        val settings = NotificationCenter.preferences(context, uid)
        if (!settings.workoutReminder) return
        NotificationCenter.showWorkoutReminder(context.withAppLanguage(), uid)
        NotificationCenter.savePreferences(context, uid, settings)
    }
}

internal class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) NotificationCenter.rescheduleActiveReminder(context)
    }
}
