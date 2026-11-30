package tw.dayplan.reminder

import android.app.Notification
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews

internal object CountdownNotifications {
    // The key documented for requesting Android 16 Live Updates.
    private const val REQUEST_PROMOTION = "android.requestPromotedOngoing"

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
        val remaining = deadline - now
        val countingDown = remaining > 0
        val timing = if (countingDown) "倒數（負號表示超時）" else "已超時"
        val builder = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setColor(ReminderCountdown.phase(remaining).accent)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(ongoing)
        if (ongoing) builder.setLargeIcon(ReminderMarks.notificationIcon(context))
        val status = "$timing ${ReminderCountdown.format(remaining)}"
        if (Build.VERSION.SDK_INT >= 36) {
            builder
                .setContentText("$status · $detail")
                .setStyle(Notification.BigTextStyle().bigText("$status\n$detail"))
                .setWhen(deadline)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(countingDown)
            if (ongoing) {
                builder.addExtras(Bundle().apply { putBoolean(REQUEST_PROMOTION, true) })
                // Early Android 16 builds required a colorized card for promotion.
                if (!builder.build().hasPromotableCharacteristics()) {
                    builder.setColorized(true)
                    if (!builder.build().hasPromotableCharacteristics()) builder.setColorized(false)
                }
            }
        } else {
            val compact = RemoteViews(context.packageName, R.layout.reminder_notification).apply {
                setTextViewText(R.id.notification_task, title)
                setTextViewText(R.id.notification_status, timing)
                val base = SystemClock.elapsedRealtime() + deadline - System.currentTimeMillis()
                setChronometer(R.id.notification_timer, base, null, true)
                setChronometerCountDown(R.id.notification_timer, countingDown)
            }
            @Suppress("DEPRECATION") // clone also works on Android 8.0.
            val expanded = compact.clone().apply {
                setTextViewText(R.id.notification_detail, detail)
                setViewVisibility(R.id.notification_detail, View.VISIBLE)
            }
            builder
                .setContentText("$status · $detail")
                .setCustomContentView(compact)
                .setCustomBigContentView(expanded)
                .setStyle(Notification.DecoratedCustomViewStyle())
                .setWhen(now)
                .setShowWhen(false)
        }
        return builder
    }
}
