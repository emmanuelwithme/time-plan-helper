package tw.dayplan.reminder;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.TextView;

final class CompletionBadge extends TextView {
    enum Animation {
        MATCH("搭配樣式", 0),
        BOUNCE("星光彈出", 520),
        STAMP("木印蓋章", 920),
        CONFETTI("彩帶綻放", 860),
        SHINE("流光掃過", 880);

        final String label;
        final long duration;

        Animation(String label, long duration) {
            this.label = label;
            this.duration = duration;
        }
    }

    enum Style {
        GOLD("金星獎章", Animation.BOUNCE, 0xFFFFF4CE),
        WOOD("木製圓章", Animation.STAMP, 0xFF9F241D),
        RIBBON("紫金彩帶", Animation.CONFETTI, 0xFFFFF4DD),
        SILVER("銀葉勳章", Animation.SHINE, 0xFFF2F8FF);

        final String label;
        final Animation animation;
        final int textColor;

        Style(String label, Animation animation, int textColor) {
            this.label = label;
            this.animation = animation;
            this.textColor = textColor;
        }
    }

    static final float REST_ROTATION = -7f;
    private final Style style;
    private ViewGroup pendingStage;
    private BadgeMotion motion;

    CompletionBadge(Context context, String label) {
        super(context);
        style = selectedStyle(context);
        boolean round = style == Style.WOOD;
        setText(label);
        setTextColor(style.textColor);
        setTextSize(round ? 14 : 16);
        setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        setBackground(style == Style.GOLD ? new CompletionMedal() : new BadgeArtwork(style));
        setGravity(Gravity.CENTER);
        setMinWidth(Ui.dp(context, round ? 108 : 128));
        setMaxWidth(Ui.dp(context, round ? 116 : 152));
        setMinHeight(Ui.dp(context, round ? 108 : 84));
        setMaxLines(2);
        setEllipsize(TextUtils.TruncateAt.END);
        setContentDescription(label);
        if (round) Ui.pad(this, 17, 18, 17, 18);
        else Ui.pad(this, 18, 28, 18, 17);
        resetPose();
    }

    static Style selectedStyle(Context context) {
        return savedValue(context, "badge_style", Style.GOLD);
    }

    static Animation selectedAnimation(Context context) {
        return savedValue(context, "badge_animation", Animation.MATCH);
    }

    static void saveStyle(Context context, Style style) {
        preferences(context).edit().putString("badge_style", style.name()).apply();
    }

    static void saveAnimation(Context context, Animation animation) {
        preferences(context).edit().putString("badge_animation", animation.name()).apply();
    }

    private static <E extends Enum<E>> E savedValue(Context context, String key, E fallback) {
        String value = preferences(context).getString(key, fallback.name());
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), value);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    void play(ViewGroup stage) {
        stopMotion();
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        pendingStage = stage;
        if (isLaidOut() && getWidth() > 0 && !isLayoutRequested()) startPending();
        else if (stage.getHeight() > 0) setAlpha(0f);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (pendingStage != null) post(this::startPending);
    }

    private void startPending() {
        ViewGroup stage = pendingStage;
        pendingStage = null;
        if (stage == null || !isShown() || !isAttachedToWindow() || getWidth() == 0
                || stage.getWidth() == 0 || stage.getHeight() == 0) {
            resetPose();
            return;
        }
        Animation chosen = selectedAnimation(getContext());
        if (chosen == Animation.MATCH) chosen = style.animation;
        motion = new BadgeMotion(stage, this, chosen, () -> motion = null);
        motion.start();
    }

    void stopMotion() {
        pendingStage = null;
        if (motion != null) motion.finish();
        resetPose();
    }

    @Override protected void onDetachedFromWindow() {
        stopMotion();
        super.onDetachedFromWindow();
    }

    void resetPose() {
        setAlpha(1f);
        setScaleX(1f);
        setScaleY(1f);
        setTranslationY(0f);
        setRotation(REST_ROTATION);
    }
}
