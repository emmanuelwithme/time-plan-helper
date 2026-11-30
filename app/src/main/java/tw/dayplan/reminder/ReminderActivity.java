package tw.dayplan.reminder;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ReminderActivity extends Activity {
    static boolean visible;
    private static final long RECENT = 6 * 60_000L;
    private static final int CARD = 0xFF2A233C;
    private static final int SOFT_TEXT = 0xFFE2D8F3;
    private static final int TIMER_INK = 0xFF20192E;
    private final Map<Long, Long> displayed = new LinkedHashMap<>();
    private final List<TimerCard> timers = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable updateTimers = this::tick;
    private final Runnable resumeScreenTimeout =
            () -> getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    private long lastShown;
    private ScrollView reminderScroll;
    private ReminderCountdown.Phase backdropPhase;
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
        handler.removeCallbacks(updateTimers);
        unregisterReceiver(refresh);
        super.onStop();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(updateTimers);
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
        handler.removeCallbacks(updateTimers);
        timers.clear();
        long now = System.currentTimeMillis();
        PlanStore store = PlanStore.get(this);
        Map<Long, PlanStore.Row> rows = new LinkedHashMap<>();
        for (PlanStore.Row row : store.recentReminders(now - RECENT)) {
            rows.put(row.id, row);
        }
        for (Map.Entry<Long, Long> entry : displayed.entrySet()) {
            PlanStore.Row row = store.getRow(entry.getKey());
            if (row != null && !row.completed && row.attempts > 0 && !row.attemptClosed && row.revision == entry.getValue()) {
                rows.putIfAbsent(row.id, row);
            }
        }
        displayed.clear();
        if (rows.isEmpty()) {
            finish();
            return;
        }

        long newest = rows.values().iterator().next().last;
        boolean newAttempt = newest > lastShown && newest >= now - 30_000L;
        if (newAttempt) {
            lastShown = newest;
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            handler.removeCallbacks(resumeScreenTimeout);
            handler.postDelayed(resumeScreenTimeout, 30_000L);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        reminderScroll = scroll;
        backdropPhase = null;
        LinearLayout body = Ui.column(this);
        body.setGravity(Gravity.CENTER_VERTICAL);
        Ui.pad(body, 19, 22, 19, 22);
        body.addView(new ReminderMarks(this), new LinearLayout.LayoutParams(-1, Ui.dp(this, 94)));
        TextView label = Ui.text(this, "現在要做", 22, SOFT_TEXT, true);
        label.setGravity(Gravity.CENTER);
        if (Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
        body.addView(label, new LinearLayout.LayoutParams(-1, -2));
        Ui.gap(body, 12);
        for (PlanStore.Row row : rows.values()) {
            displayed.put(row.id, row.revision);
            LinearLayout card = Ui.column(this);
            card.setBackground(Ui.shape(this, CARD, 24, 0xFF5E5278));
            Ui.pad(card, 16, 14, 16, 14);
            TextView title = Ui.text(this, row.item.title, 31, Ui.WHITE, true);
            if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
            card.addView(title);
            card.addView(Ui.text(this, row.item.range(), 16, SOFT_TEXT, true));
            Ui.gap(card, 12);
            HoldDismissButton dismiss = new HoldDismissButton(this, TIMER_INK, () -> {
                Reminders.closeAttempt(this, row.id, row.revision, row.attempts);
                render();
            });
            if (rows.size() > 1) dismiss.setContentDescription("長按關閉這次提醒：" + row.item.title);
            TimerCard timer = new TimerCard(row.item, dismiss);
            timers.add(timer);
            card.addView(timer.panel, new LinearLayout.LayoutParams(-1, -2));
            Ui.gap(card, 10);
            card.addView(Ui.text(this, "第 " + row.attempts + " / " + Reminders.MAX_ATTEMPTS + " 次提醒",
                    14, SOFT_TEXT, false));
            Ui.gap(card, 8);
            card.addView(dismiss, new LinearLayout.LayoutParams(-1, -2));
            body.addView(card, new LinearLayout.LayoutParams(-1, -2));
            Ui.gap(body, 10);
        }
        updateTimerViews(now);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        setContentView(scroll);
        if (visible) scheduleTick(now);
        if (newAttempt) {
            View content = findViewById(android.R.id.content);
            content.animate().cancel();
            content.setAlpha(0.65f);
            content.animate().alpha(1f).setDuration(400).start();
        }
    }

    private void tick() {
        if (isFinishing() || timers.isEmpty()) return;
        long now = System.currentTimeMillis();
        updateTimerViews(now);
        scheduleTick(now);
    }

    private void updateTimerViews(long now) {
        ZoneId zone = ZoneId.systemDefault();
        ReminderCountdown.Phase mostUrgent = ReminderCountdown.Phase.REMAINING;
        for (TimerCard timer : timers) {
            ReminderCountdown.Phase phase = timer.update(now, zone);
            if (phase.ordinal() > mostUrgent.ordinal()) mostUrgent = phase;
        }
        if (mostUrgent != backdropPhase) {
            reminderScroll.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{mostUrgent.backdropTop, mostUrgent.backdropBottom}));
            backdropPhase = mostUrgent;
        }
    }

    private void scheduleTick(long now) {
        handler.postDelayed(updateTimers, 1_000L - Math.floorMod(now, 1_000L));
    }

    private final class TimerCard {
        final LinearLayout panel = Ui.column(ReminderActivity.this);
        private final TextView status = Ui.text(ReminderActivity.this, "", 18, TIMER_INK, true);
        private final TextView digits = Ui.text(ReminderActivity.this, "", 52, TIMER_INK, true);
        private final PlanText.Item item;
        private final HoldDismissButton dismiss;
        private ReminderCountdown.Phase previousPhase;

        TimerCard(PlanText.Item item, HoldDismissButton dismiss) {
            this.item = item;
            this.dismiss = dismiss;
            Ui.pad(panel, 10, 9, 10, 9);
            status.setGravity(Gravity.CENTER);
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            digits.setGravity(Gravity.CENTER);
            digits.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            digits.setIncludeFontPadding(false);
            digits.setSingleLine(true);
            digits.setAutoSizeTextTypeUniformWithConfiguration(20, 52, 1, TypedValue.COMPLEX_UNIT_SP);
            panel.addView(status, new LinearLayout.LayoutParams(-1, -2));
            panel.addView(digits, new LinearLayout.LayoutParams(-1, -2));
        }

        ReminderCountdown.Phase update(long now, ZoneId zone) {
            long remaining = item.endMillis(zone) - now;
            ReminderCountdown.Phase phase = ReminderCountdown.phase(remaining);
            if (phase != previousPhase) {
                status.setText(phase.label);
                panel.setBackground(Ui.shape(ReminderActivity.this, phase.accent, 18, 0));
                dismiss.setProgressColor(phase.accent);
                previousPhase = phase;
            }
            String time = ReminderCountdown.format(remaining);
            if (!time.contentEquals(digits.getText())) digits.setText(time);
            return phase;
        }
    }
}
