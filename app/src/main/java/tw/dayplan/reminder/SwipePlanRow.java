package tw.dayplan.reminder;

import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

import java.util.function.Consumer;

final class SwipePlanRow extends FrameLayout {
    private final View actions;
    private final View more;
    private final int revealWidth;
    private final int touchSlop;
    private final Consumer<SwipePlanRow> onReveal;
    private boolean opened;
    private boolean dragging;
    private boolean vertical;
    private float downX;
    private float downY;
    private float initial;

    SwipePlanRow(Context context, View card, View actions, View more,
                 int revealWidth, Consumer<SwipePlanRow> onReveal) {
        super(context);
        this.actions = actions;
        this.more = more;
        this.revealWidth = revealWidth;
        this.onReveal = onReveal;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        addView(card, new FrameLayout.LayoutParams(-1, -2));
        addView(actions, new FrameLayout.LayoutParams(revealWidth, -1, Gravity.RIGHT));
        actions.setTranslationX(revealWidth);
        actions.setVisibility(INVISIBLE);
        actions.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                begin(event);
                return false;
            case MotionEvent.ACTION_MOVE:
                return detectSwipe(event);
            default:
                return false;
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                begin(event);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && !detectSwipe(event)) return true;
                float offset = Math.max(0f, Math.min(revealWidth, initial + event.getX() - downX));
                actions.setTranslationX(offset);
                return true;
            case MotionEvent.ACTION_UP:
                if (dragging) {
                    float distance = event.getX() - downX;
                    boolean reveal = opened ? distance < touchSlop : -distance >= Math.min(revealWidth / 3f, touchSlop * 3f);
                    settle(reveal, true);
                } else if (opened) {
                    close(true);
                } else {
                    performClick();
                }
                dragging = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (dragging) settle(opened, true);
                dragging = false;
                return true;
            default:
                return true;
        }
    }

    @Override public boolean performClick() {
        return super.performClick();
    }

    private void begin(MotionEvent event) {
        downX = event.getX();
        downY = event.getY();
        initial = actions.getTranslationX();
        dragging = false;
        vertical = false;
    }

    private boolean detectSwipe(MotionEvent event) {
        if (dragging) return true;
        if (vertical) return false;
        float dx = event.getX() - downX;
        float dy = event.getY() - downY;
        if (Math.abs(dy) > touchSlop && Math.abs(dy) >= Math.abs(dx)) {
            vertical = true;
            return false;
        }
        if (Math.abs(dx) < touchSlop || Math.abs(dx) <= Math.abs(dy) * 1.2f
                || (dx > 0 && !opened && initial == revealWidth)) return false;
        actions.animate().cancel();
        dragging = true;
        onReveal.accept(this);
        actions.setVisibility(VISIBLE);
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        return true;
    }

    void close(boolean animate) {
        settle(false, animate);
    }

    boolean isRevealed() {
        return opened;
    }

    private void settle(boolean reveal, boolean animate) {
        opened = reveal;
        actions.animate().cancel();
        actions.setImportantForAccessibility(reveal ? IMPORTANT_FOR_ACCESSIBILITY_YES
                : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        more.setImportantForAccessibility(reveal ? IMPORTANT_FOR_ACCESSIBILITY_NO : IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        if (reveal) actions.setVisibility(VISIBLE);
        float destination = reveal ? 0f : revealWidth;
        if (animate && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            actions.animate().translationX(destination).setDuration(190)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(() -> { if (!opened && !dragging) actions.setVisibility(INVISIBLE); }).start();
        } else {
            actions.setTranslationX(destination);
            if (!reveal) actions.setVisibility(INVISIBLE);
        }
    }
}
