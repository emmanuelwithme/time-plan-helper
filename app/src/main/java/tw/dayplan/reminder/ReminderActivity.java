package tw.dayplan.reminder;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.LinkedHashMap;
import java.util.Map;

public final class ReminderActivity extends Activity {
    static boolean visible;
    private static final long RECENT = 6 * 60_000L;
    private final Map<Long, Long> displayed = new LinkedHashMap<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable resumeScreenTimeout =
            () -> getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    private long lastShown;
    private final BroadcastReceiver refresh = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            render();
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setVolumeControlStream(AudioManager.STREAM_ALARM);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        includePrimary();
        render();
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        IntentFilter filter = new IntentFilter(Reminders.CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(refresh, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(refresh, filter);
        render();
    }

    @Override protected void onStop() {
        visible = false;
        unregisterReceiver(refresh);
        super.onStop();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(resumeScreenTimeout);
        super.onDestroy();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        includePrimary();
        render();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) return;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(WindowInsets.Type.systemBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    private void includePrimary() {
        long id = getIntent().getLongExtra(Reminders.ID, -1);
        long revision = getIntent().getLongExtra(Reminders.REVISION, -1);
        if (id > 0) displayed.put(id, revision);
    }

    private void render() {
        PlanStore store = PlanStore.get(this);
        Map<Long, PlanStore.Row> rows = new LinkedHashMap<>();
        for (PlanStore.Row row : store.recentReminders(System.currentTimeMillis() - RECENT)) {
            rows.put(row.id, row);
        }
        for (Map.Entry<Long, Long> entry : displayed.entrySet()) {
            PlanStore.Row row = store.getRow(entry.getKey());
            if (row != null && row.attempts > 0 && !row.attemptClosed && row.revision == entry.getValue()) {
                rows.putIfAbsent(row.id, row);
            }
        }
        displayed.clear();
        if (rows.isEmpty()) {
            finish();
            return;
        }

        long newest = rows.values().iterator().next().last;
        boolean newAttempt = newest > lastShown && newest >= System.currentTimeMillis() - 30_000L;
        if (newAttempt) {
            lastShown = newest;
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            handler.removeCallbacks(resumeScreenTimeout);
            handler.postDelayed(resumeScreenTimeout, 30_000L);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.DEEP);
        scroll.setFillViewport(true);
        LinearLayout body = Ui.column(this);
        body.setGravity(Gravity.CENTER_VERTICAL);
        Ui.pad(body, 24, 34, 24, 34);
        TextView label = Ui.text(this, "現在要做", 23, Ui.LIME, true);
        body.addView(label);
        Ui.gap(body, 12);
        for (PlanStore.Row row : rows.values()) {
            displayed.put(row.id, row.revision);
            LinearLayout card = Ui.column(this);
            card.setBackground(Ui.shape(this, Ui.GREEN, 23, 0xFF5B8374));
            Ui.pad(card, 18, 17, 18, 16);
            card.addView(Ui.text(this, row.item.title, 36, Ui.WHITE, true));
            Ui.gap(card, 5);
            card.addView(Ui.text(this, row.item.range(), 21, Ui.LIME, true));
            card.addView(Ui.text(this, "第 " + row.attempts + " / " + Reminders.MAX_ATTEMPTS + " 次提醒",
                    15, 0xFFCEE3D7, false));
            Ui.gap(card, 15);
            TextView dismiss = Ui.button(this, "關閉這次提醒", Ui.DEEP, Ui.LIME, 19);
            if (rows.size() > 1) dismiss.setContentDescription("關閉這次提醒：" + row.item.title);
            dismiss.setOnClickListener(v -> {
                Reminders.closeAttempt(this, row.id, row.revision, row.attempts);
                render();
            });
            card.addView(dismiss, new LinearLayout.LayoutParams(-1, Ui.dp(this, 62)));
            body.addView(card, new LinearLayout.LayoutParams(-1, -2));
            Ui.gap(body, 10);
        }
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        setContentView(scroll);
        if (newAttempt) {
            View content = findViewById(android.R.id.content);
            content.animate().cancel();
            content.setAlpha(0.65f);
            content.animate().alpha(1f).setDuration(400).start();
        }
    }
}
