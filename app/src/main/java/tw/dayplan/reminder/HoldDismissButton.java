package tw.dayplan.reminder;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.Button;

final class HoldDismissButton extends Button {
    static final long HOLD_MILLIS = 1200;
    private final Runnable dismiss;
    private final GradientDrawable fill;
    private final ClipDrawable progress;
    private final Runnable tick = this::updateHold;
    private long started = -1;
    private boolean committed;

    HoldDismissButton(Context context, int textColor, Runnable dismiss) {
        super(context);
        this.dismiss = dismiss;
        setText("長按關閉這次提醒");
        setTextSize(17);
        setTextColor(textColor);
        setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        setGravity(Gravity.CENTER);
        setAllCaps(false);
        setMinHeight(Ui.dp(context, 50));
        setMinimumHeight(Ui.dp(context, 50));
        setStateListAnimator(null);
        setBackgroundTintList(null);
        setLongClickable(true);
        Ui.pad(this, 12, 8, 12, 8);

        fill = Ui.shape(context, ReminderCountdown.Phase.REMAINING.accent, 14, 0);
        progress = new ClipDrawable(fill, Gravity.LEFT, ClipDrawable.HORIZONTAL);
        setBackground(new LayerDrawable(new android.graphics.drawable.Drawable[]{
                Ui.shape(context, 0xFFE6DBFF, 14, 0), progress
        }));
    }

    void setProgressColor(int color) {
        fill.setColor(color);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                beginHold();
                break;
            case MotionEvent.ACTION_MOVE:
                if (event.getX() < 0 || event.getX() >= getWidth()
                        || event.getY() < 0 || event.getY() >= getHeight()) cancelHold();
                break;
            case MotionEvent.ACTION_UP:
                endHold();
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                cancelHold();
                break;
            default:
                break;
        }
        return true;
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (!isHoldKey(keyCode)) return super.onKeyDown(keyCode, event);
        if (event.getRepeatCount() == 0) beginHold();
        return true;
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (!isHoldKey(keyCode)) return super.onKeyUp(keyCode, event);
        if (event.isCanceled()) cancelHold();
        else endHold();
        return true;
    }

    @Override public boolean performClick() {
        announceForAccessibility("請長按，等進度填滿");
        return true;
    }

    @Override public boolean performLongClick() {
        // Assistive technology can request a deliberate long-click without holding a pointer.
        beginHold();
        return true;
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) cancelHold();
    }

    @Override protected void onDetachedFromWindow() {
        cancelHold();
        super.onDetachedFromWindow();
    }

    private static boolean isHoldKey(int code) {
        return code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
                || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_SPACE;
    }

    private void beginHold() {
        if (committed || started >= 0 || !isEnabled()) return;
        started = SystemClock.uptimeMillis();
        updateHold();
    }

    private void endHold() {
        if (started < 0) return;
        if (SystemClock.uptimeMillis() - started >= HOLD_MILLIS) commit();
        else cancelHold();
    }

    private void updateHold() {
        if (started < 0) return;
        long elapsed = SystemClock.uptimeMillis() - started;
        if (elapsed >= HOLD_MILLIS) {
            commit();
        } else {
            progress.setLevel((int) (10_000 * elapsed / HOLD_MILLIS));
            postDelayed(tick, Math.min(16L, HOLD_MILLIS - elapsed));
        }
    }

    private void commit() {
        removeCallbacks(tick);
        started = -1;
        committed = true;
        progress.setLevel(10_000);
        postDelayed(() -> {
            if (isAttachedToWindow()) dismiss.run();
        }, 60L);
    }

    private void cancelHold() {
        removeCallbacks(tick);
        started = -1;
        if (!committed) progress.setLevel(0);
    }
}
