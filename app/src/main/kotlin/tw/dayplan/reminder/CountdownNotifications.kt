package tw.dayplan.reminder

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews

internal object CountdownNotifications {
    const val REFRESH = "tw.dayplan.reminder.REFRESH_COUNTDOWN_COLORS"
    private const val REQUEST_PROMOTION = "android.requestPromotedOngoing"
    private const val DEADLINE = "tw.dayplan.notification.deadline"
    private const val DETAIL = "tw.dayplan.notification.detail"
    private const val PHASE = "tw.dayplan.notification.phase"
    private const val COLORED = "tw.dayplan.notification.colored"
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
        return style(context, builder, title, detail, now, deadline, ongoing)
    }

    private fun style(
        context: Context,
        builder: Notification.Builder,
        title: String,
        detail: String,
        now: Long,
        deadline: Long,
        ongoing: Boolean,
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
        val useSystemStyle = Build.VERSION.SDK_INT >= 36 && !useColor
        val status = "$timing ${ReminderCountdown.format(remaining)}"
        builder.setContentText("$status · $detail")
            .setColor(phase.accent)
            .setColorized(false)
            .addExtras(Bundle().apply {
                putLong(DEADLINE, deadline)
                putString(DETAIL, detail)
                putBoolean(COLORED, useColor)
                putInt(PHASE, phase.ordinal)
                putBoolean(REQUEST_PROMOTION, ongoing && useSystemStyle)
            })

        if (useSystemStyle) {
            builder.setCustomContentView(null)
                .setCustomBigContentView(null)
                .setStyle(Notification.BigTextStyle().bigText("$status\n$detail"))
                .setWhen(deadline)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(countingDown)
            if (ongoing && !builder.build().hasPromotableCharacteristics()) {
                // Early Android 16 builds require a colorized standard card.
                builder.setColorized(true)
                if (!builder.build().hasPromotableCharacteristics()) builder.setColorized(false)
            }
        } else {
            val compact = RemoteViews(context.packageName, R.layout.reminder_notification).apply {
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
            builder.setCustomContentView(compact)
                .setCustomBigContentView(expanded)
                .setStyle(Notification.DecoratedCustomViewStyle())
                .setWhen(now)
                .setShowWhen(false)
                .setUsesChronometer(false)
        }
        return builder
    }

    @JvmStatic
    fun post(context: Context, tag: String, notice: Notification) {
        context.getSystemService(NotificationManager::class.java).notify(tag, 1, notice)
        if (notice.extras.getBoolean(COLORED)) {
            val next = nextTransition(System.currentTimeMillis(), notice.extras.getLong(DEADLINE))
            val pending = settings(context).getLong(NEXT_REFRESH, 0)
            if (next > 0 && (pending == 0L || pending <= System.currentTimeMillis() || next < pending)) {
                arm(context, next)
            }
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
            if (useColor) {
                val transition = nextTransition(now, deadline)
                if (transition > 0) next = minOf(next, transition)
            }
            val phase = ReminderCountdown.phase(deadline - now)
            val wasOverdue = info.getInt(PHASE) >= ReminderCountdown.Phase.DUE.ordinal
            val needsPhase = if (useColor) {
                wasOverdue != (deadline <= now) ||
                    (!wasOverdue && info.getInt(PHASE) != phase.ordinal)
            } else false
            if (!needsPhase && useColor == info.getBoolean(COLORED)) continue
            val title = info.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: continue
            val builder = Notification.Builder.recoverBuilder(context, notice)
            style(context, builder, title, info.getString(DETAIL, ""), now, deadline,
                notice.flags and Notification.FLAG_ONGOING_EVENT != 0)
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
