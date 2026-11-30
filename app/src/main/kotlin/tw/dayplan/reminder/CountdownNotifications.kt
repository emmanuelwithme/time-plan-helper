package tw.dayplan.reminder

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews

internal object CountdownNotifications {
    const val REFRESH = "tw.dayplan.reminder.REFRESH_COUNTDOWN_COLORS"
    private const val DEADLINE = "tw.dayplan.notification.deadline"
    private const val DETAIL = "tw.dayplan.notification.detail"
    private const val PHASE = "tw.dayplan.notification.phase"
    private const val COLORED = "tw.dayplan.notification.colored"
    private const val LIVE_BODY = "tw.dayplan.notification.live_body"
    private const val NEXT_REFRESH = "next_refresh"
    private const val TEXT_INK = 0xFF20192E.toInt()

    private fun settings(context: Context) =
        context.getSharedPreferences("countdown_notifications", Context.MODE_PRIVATE)

    @JvmStatic
    fun colored(context: Context) = settings(context).getBoolean(COLORED, true)

    @JvmStatic
    fun hasPalette(notice: Notification) = notice.extras.containsKey(DEADLINE)

    @JvmStatic
    fun setColored(context: Context, enabled: Boolean) {
        settings(context).edit().putBoolean(COLORED, enabled).apply()
        refresh(context)
    }

    @JvmStatic
    fun build(
        context: Context,
        channel: String,
        title: String,
        detail: String,
        now: Long,
        deadline: Long,
        ongoing: Boolean,
    ): Notification.Builder {
        val builder = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(ongoing)
        if (ongoing) builder.setLargeIcon(ReminderMarks.notificationIcon(context))
        return style(context, builder, title, detail, now, deadline)
    }

    private fun style(
        context: Context,
        builder: Notification.Builder,
        title: String,
        detail: String,
        now: Long,
        deadline: Long,
    ): Notification.Builder {
        val remaining = deadline - now
        val phase = ReminderCountdown.phase(remaining)
        val countingDown = remaining > 0
        val timing = when {
            !countingDown -> "已超時"
            phase == ReminderCountdown.Phase.ENDING_SOON -> "即將到時"
            else -> "剩餘時間"
        }
        val useColor = colored(context)
        builder.extras.remove(Notification.EXTRA_BIG_TEXT)
        builder.extras.remove("android.requestPromotedOngoing")
        builder.setContentText("$timing · $detail")
            .setColor(if (useColor) phase.accent else Notification.COLOR_DEFAULT)
            .setColorized(false)
            .addExtras(Bundle().apply {
                putLong(DEADLINE, deadline)
                putString(DETAIL, detail)
                putBoolean(COLORED, useColor)
                putInt(PHASE, phase.ordinal)
                putBoolean(LIVE_BODY, true)
            })

        // System UI runs the timer inside the card, irrespective of the palette.
        val layout = if (useColor) R.layout.reminder_notification else R.layout.reminder_notification_plain
        val compact = RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.notification_task, title)
            setTextViewText(R.id.notification_status, timing)
            val base = SystemClock.elapsedRealtime() + deadline - System.currentTimeMillis()
            setChronometer(R.id.notification_timer, base, null, true)
            setChronometerCountDown(R.id.notification_timer, countingDown)
            if (useColor) {
                setInt(R.id.notification_surface, "setBackgroundColor", phase.accent)
                setTextColor(R.id.notification_task, TEXT_INK)
                setTextColor(R.id.notification_status, TEXT_INK)
                setTextColor(R.id.notification_timer, TEXT_INK)
                setTextColor(R.id.notification_detail, TEXT_INK)
            }
        }
        @Suppress("DEPRECATION") // clone also works on Android 8.0.
        val expanded = compact.clone().apply {
            setTextViewText(R.id.notification_detail, detail)
            setViewVisibility(R.id.notification_detail, View.VISIBLE)
        }
        return builder.setCustomContentView(compact)
            .setCustomBigContentView(expanded)
            .setCustomHeadsUpContentView(compact)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setWhen(now)
            .setShowWhen(false)
            .setUsesChronometer(false)
    }

    @JvmStatic
    fun post(context: Context, tag: String, notice: Notification) {
        context.getSystemService(NotificationManager::class.java).notify(tag, 1, notice)
        val now = System.currentTimeMillis()
        val deadline = notice.extras.getLong(DEADLINE)
        if (deadline <= now && notice.extras.getInt(PHASE) < ReminderCountdown.Phase.DUE.ordinal) {
            refresh(context)
            return
        }
        val next = nextTransition(now, deadline)
        val pending = settings(context).getLong(NEXT_REFRESH, 0)
        if (next > 0 && (pending <= now || next < pending)) {
            arm(context, next)
        }
    }

    @JvmStatic
    fun refresh(context: Context) {
        val now = System.currentTimeMillis()
        val useColor = colored(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        var next = Long.MAX_VALUE
        for (active in manager.activeNotifications) {
            val notice = active.notification
            val info = notice.extras
            if (!info.containsKey(DEADLINE)) continue
            val deadline = info.getLong(DEADLINE)
            val transition = nextTransition(now, deadline)
            if (transition > 0) next = minOf(next, transition)
            val phase = ReminderCountdown.phase(deadline - now)
            val wasOverdue = info.getInt(PHASE) >= ReminderCountdown.Phase.DUE.ordinal
            val needsPhase = wasOverdue != (deadline <= now) ||
                (!wasOverdue && info.getInt(PHASE) != phase.ordinal)
            if (!needsPhase && useColor == info.getBoolean(COLORED) && info.getBoolean(LIVE_BODY)) continue
            val title = info.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: continue
            val builder = Notification.Builder.recoverBuilder(context, notice)
            style(context, builder, title, info.getString(DETAIL, ""), now, deadline)
                .setOnlyAlertOnce(true)
                .setFullScreenIntent(null, false)
            if (notice.timeoutAfter > 0) {
                val originalExpiry = deadline + 60_000L // The test notice expires one minute after zero.
                if (now >= originalExpiry) {
                    manager.cancel(active.tag, active.id)
                    continue
                }
                builder.setTimeoutAfter(originalExpiry - now)
            }
            manager.notify(active.tag, active.id, builder.build())
        }
        arm(context, if (next == Long.MAX_VALUE) 0 else next)
    }

    private fun nextTransition(now: Long, deadline: Long): Long = when {
        deadline - now >= 300_000L -> deadline - 299_999L
        deadline > now -> deadline
        else -> 0
    }

    private fun arm(context: Context, time: Long) {
        val prefs = settings(context)
        val alarm = context.getSystemService(AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(context, 0,
            Intent(context, ReminderReceiver::class.java).setAction(REFRESH),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        prefs.edit().putLong(NEXT_REFRESH, time).apply()
        if (time == 0L) {
            alarm.cancel(pending)
            return
        }
        if (Reminders.canScheduleExactly(context)) {
            try {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC, time, pending)
                return
            } catch (_: SecurityException) {
                // Exact alarm access can change between the check and scheduling.
            }
        }
        alarm.setAndAllowWhileIdle(AlarmManager.RTC, time, pending)
    }
}
