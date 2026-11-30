package tw.dayplan.reminder;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;

import java.time.ZoneId;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

final class CurrentTaskNotifications {
    static final String STOP = "tw.dayplan.reminder.STOP_CURRENT_TASK";
    static final String CHANNEL = "current_task";
    static final String TAG = "current_task";
    static final String OPEN_DAY = "current_day";
    private static final int NOTICE_ID = 1;
    private static final int FLAGS = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
    private static final String ENABLED = "enabled";
    private static final String ROW_ID = "current_id";
    private static final String REVISION = "current_revision";
    private static final String STOPPED = "stopped";
    private static final String DEADLINE = "tw.dayplan.current.deadline";
    private static final String RANGE = "tw.dayplan.current.range";
    private static final String COUNTING_DOWN = "tw.dayplan.current.counting_down";

    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("current_task", Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context context) {
        return settings(context).getBoolean(ENABLED, true);
    }

    static void setEnabled(Context context, boolean enabled) {
        settings(context).edit().putBoolean(ENABLED, enabled).apply();
        sync(context, -1);
    }

    static void createChannel(NotificationManager manager) {
        if (manager.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL, "進行中行程倒數",
                NotificationManager.IMPORTANCE_DEFAULT);
        channel.setSound(null, null);
        channel.enableVibration(false);
        channel.setShowBadge(false);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        manager.createNotificationChannel(channel);
    }

    /** Returns the automatically tracked row, even when an alarm already shows its timer. */
    static long sync(Context context, long closingAlert) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        SharedPreferences prefs = settings(context);
        if (!isEnabled(context) || !manager.areNotificationsEnabled()) {
            manager.cancel(TAG, NOTICE_ID);
            return -1;
        }
        createChannel(manager);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        if (channel == null || channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
            manager.cancel(TAG, NOTICE_ID);
            return -1;
        }

        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.systemDefault();
        PlanStore store = PlanStore.get(context);
        long previousId = prefs.getLong(ROW_ID, -1);
        long previousRevision = prefs.getLong(REVISION, -1);
        PlanStore.Row row = store.currentTaskAt(now, zone);
        if (row == null && previousId > 0) {
            PlanStore.Row previous = store.getRow(previousId);
            if (previous != null && !previous.completed && previous.item.hasPlannedStart() && previous.revision == previousRevision
                    && previous.item.startMillis(zone) <= now) row = previous;
        }
        if (row == null) {
            if (previousId > 0) prefs.edit().remove(ROW_ID).remove(REVISION).apply();
            manager.cancel(TAG, NOTICE_ID);
            return -1;
        }
        if (row.id != previousId || row.revision != previousRevision) {
            prefs.edit().putLong(ROW_ID, row.id).putLong(REVISION, row.revision).apply();
        }

        if (prefs.getStringSet(STOPPED, Collections.emptySet()).contains(key(row.id, row.revision))) {
            manager.cancel(TAG, NOTICE_ID);
            return row.id;
        }

        Notification existing = null;
        for (StatusBarNotification active : manager.getActiveNotifications()) {
            if ((row.id != closingAlert && Reminders.tag(row.id).equals(active.getTag()))
                    || Reminders.countdownTag(row.id).equals(active.getTag())) {
                manager.cancel(TAG, NOTICE_ID);
                return row.id;
            }
            if (TAG.equals(active.getTag())) existing = active.getNotification();
        }
        long deadline = row.item.endMillis(zone);
        String title = "進行中｜" + row.item.title;
        String range = row.item.range();
        if (existing != null && CountdownNotifications.hasPalette(existing)
                && matches(existing.extras, row, title, range, deadline, deadline > now)) {
            return row.id;
        }

        Bundle info = new Bundle();
        info.putLong(ROW_ID, row.id);
        info.putLong(REVISION, row.revision);
        info.putLong(DEADLINE, deadline);
        info.putString(RANGE, range);
        info.putBoolean(COUNTING_DOWN, deadline > now);
        Intent open = new Intent(context, MainActivity.class)
                .setData(Uri.parse("dayplan://current/" + row.id))
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(OPEN_DAY, row.item.day.toString());
        Intent stop = new Intent(context, ReminderReceiver.class).setAction(STOP)
                .setData(Uri.parse("dayplan://stop-current/" + row.id + "/" + row.revision))
                .putExtra(Reminders.ID, row.id).putExtra(Reminders.REVISION, row.revision);
        Notification notice = CountdownNotifications.build(context, CHANNEL, title, range, now, deadline, true)
                .setOnlyAlertOnce(true)
                .addExtras(info)
                .setContentIntent(PendingIntent.getActivity(context, 0, open, FLAGS))
                .addAction(new Notification.Action.Builder(null, "停止倒數",
                        PendingIntent.getBroadcast(context, 0, stop, FLAGS)).build())
                .build();
        CountdownNotifications.post(context, TAG, notice);
        return row.id;
    }

    private static boolean matches(Bundle info, PlanStore.Row row, String title, String range,
                                   long deadline, boolean countingDown) {
        return info.getLong(ROW_ID) == row.id && info.getLong(REVISION) == row.revision
                && title.contentEquals(info.getCharSequence(Notification.EXTRA_TITLE, ""))
                && range.equals(info.getString(RANGE)) && deadline == info.getLong(DEADLINE)
                && countingDown == info.getBoolean(COUNTING_DOWN);
    }

    static void clearForTask(Context context, long id) {
        if (settings(context).getLong(ROW_ID, -1) == id) {
            context.getSystemService(NotificationManager.class).cancel(TAG, NOTICE_ID);
        }
    }

    static void stop(Context context, long id, long revision) {
        SharedPreferences prefs = settings(context);
        if (id <= 0 || prefs.getLong(ROW_ID, -1) != id || prefs.getLong(REVISION, -1) != revision) return;
        Set<String> stopped = new HashSet<>(prefs.getStringSet(STOPPED, Collections.emptySet()));
        stopped.add(key(id, revision));
        prefs.edit().putStringSet(STOPPED, stopped).apply();
        clearForTask(context, id);
    }

    private static String key(long id, long revision) {
        return id + ":" + revision;
    }
}
