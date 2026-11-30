package tw.dayplan.reminder;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.widget.Toast;

public final class ReminderService extends Service {
    private static final String PREVIEW = "tw.dayplan.reminder.PREVIEW";
    private static final String CHANNEL = "active_reminder";
    private static final int FOREGROUND_ID = 2;
    private static final long WAKE_MARGIN = 20_000L;

    static boolean start(Context context, boolean preview) {
        Intent intent = new Intent(context, ReminderService.class);
        intent.setAction(preview ? PREVIEW : Reminders.FIRE);
        try {
            context.startForegroundService(intent);
            return true;
        } catch (IllegalStateException | SecurityException e) {
            Log.w("DayPlan", "Unable to start the reminder service", e);
            return false;
        }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable retry = this::deliver;
    private final BroadcastReceiver changed = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            updateWork();
        }
    };

    private MediaPlayer player;
    private AudioFocusRequest audioFocus;
    private PowerManager.WakeLock wakeLock;
    private long playingId;
    private long playingRevision;
    private int latestStartId;

    @Override public void onCreate() {
        super.onCreate();
        wakeLock = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DayPlan:reminder");
        wakeLock.setReferenceCounted(false);
        IntentFilter filter = new IntentFilter(Reminders.CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(changed, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(changed, filter);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        latestStartId = startId;
        boolean preview = intent != null && PREVIEW.equals(intent.getAction());
        try {
            promote(preview || Reminders.soundEnabled(this));
        } catch (RuntimeException e) {
            Log.w("DayPlan", "Unable to run the reminder service in the foreground", e);
            if (preview) showPreviewError();
            else Reminders.deliver(this, null);
            stopSelfResult(startId);
            return START_NOT_STICKY;
        }

        if (preview) {
            if (playingId == 0 && !play(null)) showPreviewError();
            updateWork();
        } else {
            deliver();
        }
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(retry);
        unregisterReceiver(changed);
        stopSound();
        if (wakeLock.isHeld()) wakeLock.release();
        super.onDestroy();
    }

    private void promote(boolean sound) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "提醒處理中",
                NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification notice = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getApplicationInfo().loadLabel(getPackageManager()) + "進行中")
                .setContentIntent(open)
                .setOngoing(true)
                .setShowWhen(false)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            int type = sound ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    : ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE;
            if (Build.VERSION.SDK_INT >= 34) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
            startForeground(FOREGROUND_ID, notice, type);
        } else {
            startForeground(FOREGROUND_ID, notice);
        }
    }

    private void deliver() {
        Reminders.deliver(this, this::play);
        updateWork();
    }

    private void updateWork() {
        PlanStore store = PlanStore.get(this);
        if (playingId > 0) {
            PlanStore.Row current = store.getRow(playingId);
            if (current == null || current.completed || current.attemptClosed || current.revision != playingRevision
                    || !Reminders.soundEnabled(this)) {
                stopSound();
            }
        }

        handler.removeCallbacks(retry);
        long next = store.nextRetry();
        long delay = Math.max(0, next - System.currentTimeMillis());
        boolean waiting = next > 0 && delay <= Reminders.INTERVAL;
        if (wakeLock.isHeld()) wakeLock.release();
        if (waiting) {
            wakeLock.acquire(delay + WAKE_MARGIN);
            handler.postDelayed(retry, delay);
        } else if (player != null) {
            wakeLock.acquire(WAKE_MARGIN);
        } else {
            stopSelfResult(latestStartId);
        }
    }

    private boolean play(PlanStore.Row owner) {
        stopSound();
        AudioManager audio = getSystemService(AudioManager.class);
        AudioAttributes attributes = Reminders.alarmAudio();
        AudioFocusRequest request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener(change -> {
                    if (change == AudioManager.AUDIOFOCUS_LOSS
                            || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        stopSound();
                        updateWork();
                    }
                }, handler)
                .build();
        if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false;
        audioFocus = request;

        try {
            player = MediaPlayer.create(this, Reminders.tone(this).resource, attributes,
                    AudioManager.AUDIO_SESSION_ID_GENERATE);
            if (player == null) {
                stopSound();
                return false;
            }
            playingId = owner == null ? 0 : owner.id;
            playingRevision = owner == null ? 0 : owner.revision;
            player.setOnCompletionListener(this::playbackEnded);
            player.setOnErrorListener((ended, what, extra) -> {
                Log.w("DayPlan", "Reminder sound failed (" + what + ", " + extra + ")");
                playbackEnded(ended);
                return true;
            });
            player.start();
            return true;
        } catch (RuntimeException e) {
            Log.w("DayPlan", "Unable to play the reminder sound", e);
            stopSound();
            return false;
        }
    }

    private void playbackEnded(MediaPlayer ended) {
        if (player == ended) {
            stopSound();
            updateWork();
        }
    }

    private void stopSound() {
        if (player != null) {
            player.release();
            player = null;
        }
        if (audioFocus != null) {
            getSystemService(AudioManager.class).abandonAudioFocusRequest(audioFocus);
            audioFocus = null;
        }
        playingId = 0;
        playingRevision = 0;
    }

    private void showPreviewError() {
        Toast.makeText(this, "暫時無法試聽提醒聲", Toast.LENGTH_SHORT).show();
    }
}
