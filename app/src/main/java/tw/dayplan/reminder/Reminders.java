package tw.dayplan.reminder;

import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.widget.RemoteViews;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

final class Reminders {
    static final String FIRE = "tw.dayplan.reminder.FIRE";
    static final String DISMISS = "tw.dayplan.reminder.DISMISS";
    static final String CHANGED = "tw.dayplan.reminder.CHANGED";
    static final String ID = "id";
    static final String REVISION = "revision";
    static final String ATTEMPT = "attempt";

    static final int MAX_ATTEMPTS = 3;
    static final long INTERVAL = 60_000L;
    private static final long LATE_GRACE = 10 * 60_000L;
    private static final String LEGACY_SOUND_ENABLED = "piano";
    private static final String SOUND_TYPE = "sound_type";
    private static final String VIBRATION_ENABLED = "vibration_enabled";
    static final String QUIET = "quiet";
    private static final String PREVIEW = "countdown_preview";
    private static final int FLAGS = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;

    enum Tone {
        PIANO("piano", "輕柔鋼琴", R.raw.piano),
        CHIME("chime", "清脆風鈴", R.raw.chime),
        BELL("bell", "溫和鐘聲", R.raw.bell);

        final String id;
        final String label;
        final int resource;

        Tone(String id, String label, int resource) {
            this.id = id;
            this.label = label;
            this.resource = resource;
        }
    }

    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    static boolean soundEnabled(Context context) {
        return settings(context).getBoolean(LEGACY_SOUND_ENABLED, true);
    }

    static void setSoundEnabled(Context context, boolean enabled) {
        settings(context).edit().putBoolean(LEGACY_SOUND_ENABLED, enabled).apply();
    }

    static Tone tone(Context context) {
        String id = settings(context).getString(SOUND_TYPE, Tone.PIANO.id);
        for (Tone option : Tone.values()) {
            if (option.id.equals(id)) return option;
        }
        return Tone.PIANO;
    }

    static void setTone(Context context, Tone tone) {
        settings(context).edit().putString(SOUND_TYPE, tone.id).apply();
    }

    static boolean vibrationEnabled(Context context) {
        return settings(context).getBoolean(VIBRATION_ENABLED, false);
    }

    static void setVibrationEnabled(Context context, boolean enabled) {
        settings(context).edit().putBoolean(VIBRATION_ENABLED, enabled).apply();
    }

    static boolean vibrate(Context context) {
        try {
            Vibrator vibrator = Build.VERSION.SDK_INT >= 31
                    ? context.getSystemService(VibratorManager.class).getDefaultVibrator()
                    : context.getSystemService(Vibrator.class);
            if (vibrator == null || !vibrator.hasVibrator()) return false;
            VibrationEffect effect = VibrationEffect.createWaveform(new long[]{0, 220, 140, 220}, -1);
            if (Build.VERSION.SDK_INT >= 33) {
                vibrator.vibrate(effect, new VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_ALARM).build());
            } else {
                vibrator.vibrate(effect, alarmAudio());
            }
            return true;
        } catch (RuntimeException error) {
            Log.w("DayPlan", "Unable to start reminder vibration", error);
            return false;
        }
    }

    static boolean canScheduleExactly(Context context) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        return Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms();
    }

    static boolean canUseLockScreen(Context context) {
        return Build.VERSION.SDK_INT < 34
                || context.getSystemService(NotificationManager.class).canUseFullScreenIntent();
    }

    static boolean isHighPriority(Context context, String id) {
        NotificationChannel channel = context.getSystemService(NotificationManager.class).getNotificationChannel(id);
        return channel != null && channel.getImportance() >= NotificationManager.IMPORTANCE_HIGH;
    }

    static void schedule(Context context) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        long next = PlanStore.get(context).nextAlarm();
        PendingIntent trigger = PendingIntent.getBroadcast(context, 0,
                new Intent(context, ReminderReceiver.class).setAction(FIRE), FLAGS);
        if (next == 0) {
            alarms.cancel(trigger);
            return;
        }
        long time = Math.max(System.currentTimeMillis(), next);
        if (canScheduleExactly(context)) {
            PendingIntent open = PendingIntent.getActivity(context, 0,
                    new Intent(context, MainActivity.class), FLAGS);
            try {
                // Keep a system alarm pending even while the service tracks the next retry.
                alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(time, open), trigger);
                return;
            } catch (SecurityException ignored) {
                // Permission can change between the check and the call.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, trigger);
    }

    static void deliver(Context context, Predicate<PlanStore.Row> playSound) {
        PlanStore store = PlanStore.get(context);
        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.systemDefault();
        List<PlanStore.Row> delivered = new ArrayList<>();
        for (PlanStore.Row row : store.due(now)) {
            if (now > Math.max(row.next, row.item.endMillis(zone)) + LATE_GRACE) {
                store.expire(row);
                continue;
            }
            long next = row.attempts + 1 < MAX_ATTEMPTS ? now + INTERVAL : 0;
            if (store.recordAttempt(row, now, next)) delivered.add(row);
        }
        schedule(context);
        if (delivered.isEmpty()) return;

        channels(context);
        boolean locked = context.getSystemService(KeyguardManager.class).isKeyguardLocked()
                || !context.getSystemService(PowerManager.class).isInteractive();
        boolean overlayAllowed = Settings.canDrawOverlays(context);
        PlanStore.Row first = delivered.get(0);
        boolean fallbackSound = soundEnabled(context) && (playSound == null || !playSound.test(first));
        String firstChannel = fallbackSound ? tone(context).id : QUIET;
        boolean lockScreenNotifications = canUseLockScreen(context)
                && context.getSystemService(NotificationManager.class).areNotificationsEnabled()
                && isHighPriority(context, firstChannel);
        boolean direct = locked ? overlayAllowed && !lockScreenNotifications
                : overlayAllowed || MainActivity.visible || ReminderActivity.visible;
        if (vibrationEnabled(context)) vibrate(context);
        if (direct) {
            try {
                context.startActivity(screen(context, first));
            } catch (RuntimeException ignored) {
                direct = false;
            }
        }
        for (int index = 0; index < delivered.size(); index++) {
            String channel = index == 0 ? firstChannel : QUIET;
            publish(context, delivered.get(index), !direct && index == 0, channel, now, zone);
        }
        refreshScreens(context);
    }

    static void closeAttempt(Context context, long id, long revision, int attempt) {
        if (PlanStore.get(context).closeAttempt(id, revision, attempt)) {
            clearNotification(context, id);
            refreshScreens(context);
        }
    }

    static void clearNotification(Context context, long id) {
        context.getSystemService(NotificationManager.class).cancel(tag(id), 1);
    }

    static void refreshScreens(Context context) {
        context.sendBroadcast(new Intent(CHANGED).setPackage(context.getPackageName()));
    }

    static void channels(Context context) {
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        for (Tone tone : Tone.values()) {
            NotificationChannel channel = new NotificationChannel(tone.id, tone.label + "提醒",
                    NotificationManager.IMPORTANCE_HIGH);
            channel.setSound(Uri.parse("android.resource://" + context.getPackageName() + "/raw/" + tone.id),
                    alarmAudio());
            channel.enableVibration(false);
            channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            notifications.createNotificationChannel(channel);
        }
        NotificationChannel quiet = new NotificationChannel(QUIET, "靜音行程提醒",
                NotificationManager.IMPORTANCE_HIGH);
        quiet.setSound(null, null);
        quiet.enableVibration(false);
        quiet.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        notifications.createNotificationChannel(quiet);
    }

    static AudioAttributes alarmAudio() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    }

    private static void publish(Context context, PlanStore.Row row, boolean fullScreen,
                                String channel, long now, ZoneId zone) {
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        PendingIntent open = PendingIntent.getActivity(context, 0, screen(context, row), FLAGS);
        int attempt = row.attempts + 1;
        Intent dismissIntent = new Intent(context, ReminderReceiver.class).setAction(DISMISS)
                .setData(data("dismiss", row).buildUpon().appendPath(Integer.toString(attempt)).build())
                .putExtra(ID, row.id).putExtra(REVISION, row.revision).putExtra(ATTEMPT, attempt);
        PendingIntent dismiss = PendingIntent.getBroadcast(context, 0, dismissIntent, FLAGS);
        Notification.Builder builder = countdownNotice(context, channel, "現在要做｜" + row.item.title,
                row.item.range() + " · 第 " + attempt + " 次提醒", now, row.item.endMillis(zone))
                .setOngoing(true)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "關閉這次提醒", dismiss).build());
        if (fullScreen) builder.setFullScreenIntent(open, true);
        clearNotification(context, row.id);
        notifications.notify(tag(row.id), 1, builder.build());
    }

    static boolean previewCountdown(Context context) {
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = notifications.getNotificationChannel(QUIET);
        if (!notifications.areNotificationsEnabled() || channel == null
                || channel.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
        long now = System.currentTimeMillis();
        notifications.notify(PREVIEW, 1, countdownNotice(context, QUIET, "倒數通知測試",
                "此通知會自動關閉", now, now + 60_000L).setTimeoutAfter(120_000L).build());
        return true;
    }

    private static Notification.Builder countdownNotice(Context context, String channel, String title,
                                                        String detail, long now, long deadline) {
        long remaining = deadline - now;
        boolean countingDown = remaining > 0;
        String timing = countingDown ? "倒數（負號表示超時）" : "已超時";
        RemoteViews content = new RemoteViews(context.getPackageName(), R.layout.reminder_notification);
        content.setTextViewText(R.id.notification_task, title);
        content.setTextViewText(R.id.notification_status, timing);
        long base = SystemClock.elapsedRealtime() + deadline - System.currentTimeMillis();
        content.setChronometer(R.id.notification_timer, base, null, true);
        content.setChronometerCountDown(R.id.notification_timer, countingDown);
        RemoteViews expanded = content.clone();
        expanded.setTextViewText(R.id.notification_detail, detail);
        expanded.setViewVisibility(R.id.notification_detail, View.VISIBLE);
        return new Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(timing + " " + ReminderCountdown.format(remaining) + " · " + detail)
                .setCustomContentView(content)
                .setCustomBigContentView(expanded)
                .setStyle(new Notification.DecoratedCustomViewStyle())
                .setColor(ReminderCountdown.phase(remaining).accent)
                .setWhen(now)
                .setShowWhen(false)
                .setPriority(Notification.PRIORITY_MAX)
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
    }

    private static Intent screen(Context context, PlanStore.Row row) {
        return new Intent(context, ReminderActivity.class).setData(data("open", row))
                .putExtra(ID, row.id).putExtra(REVISION, row.revision)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    private static Uri data(String action, PlanStore.Row row) {
        return Uri.parse("dayplan://" + action + "/" + row.id + "/" + row.revision);
    }

    private static String tag(long id) {
        return "plan:" + id;
    }
}
