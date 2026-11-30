package tw.dayplan.reminder;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;

final class BadgeMotion extends View {
    private static final float IMPACT = .46f;
    private static final int[] CONFETTI = {0xFFE8AE45, 0xFFC3659E, 0xFF438C76, 0xFF9972C8, 0xFF6A9FC6};
    private static final Shader WOOD_HANDLE = new LinearGradient(-21, 0, 21, 0,
            new int[]{0xFF66341A, 0xFFAC693B, 0xFFE7B27C, 0xFFAE6736, 0xFF67351C},
            null, Shader.TileMode.CLAMP);
    private static final Shader WOOD_BASE = new LinearGradient(0, -18, 0, 8,
            0xFFD29960, 0xFF75391F, Shader.TileMode.CLAMP);
    private static final Shader GLEAM = new LinearGradient(-19, 0, 19, 0,
            new int[]{0x00FFFFFF, 0x99FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP);

    private final ViewGroup stage;
    private final CompletionBadge badge;
    private final CompletionBadge.Animation animation;
    private final Runnable after;
    private final RectF bounds;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final OvershootInterpolator rebound = new OvershootInterpolator(1.12f);
    private final ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
    private final float density;
    private float progress;
    private boolean finished;

    BadgeMotion(ViewGroup stage, CompletionBadge badge, CompletionBadge.Animation animation, Runnable after) {
        super(stage.getContext());
        this.stage = stage;
        this.badge = badge;
        this.animation = animation;
        this.after = after;
        density = getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        int[] stagePosition = new int[2];
        int[] badgePosition = new int[2];
        stage.getLocationOnScreen(stagePosition);
        badge.setRotation(0f);
        badge.getLocationOnScreen(badgePosition);
        badge.setRotation(CompletionBadge.REST_ROTATION);
        float left = badgePosition[0] - stagePosition[0];
        float top = badgePosition[1] - stagePosition[1];
        bounds = new RectF(left, top, left + badge.getWidth(), top + badge.getHeight());

        animator.setDuration(animation.duration);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(frame -> {
            progress = (float) frame.getAnimatedValue();
            pose();
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                finish();
            }
        });
    }

    void start() {
        layout(0, 0, stage.getWidth(), stage.getHeight());
        stage.getOverlay().add(this);
        pose();
        animator.start();
    }

    void finish() {
        if (finished) return;
        finished = true;
        animator.cancel();
        stage.getOverlay().remove(this);
        badge.resetPose();
        after.run();
    }

    private void pose() {
        float scale;
        switch (animation) {
            case STAMP:
                badge.setAlpha(phase(progress, IMPACT, .55f));
                scale = 1f - .085f * pulse(progress, IMPACT, .67f);
                break;
            case SHINE:
                badge.setAlpha(phase(progress, 0f, .28f));
                scale = 1f;
                break;
            default:
                float arrival = phase(progress, 0f, .66f);
                badge.setAlpha(phase(progress, 0f, .23f));
                badge.setRotation(CompletionBadge.REST_ROTATION - 12f * (1f - arrival));
                scale = .69f + .31f * rebound.getInterpolation(arrival);
                break;
        }
        badge.setScaleX(scale);
        badge.setScaleY(scale);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        switch (animation) {
            case STAMP:
                drawStamp(canvas);
                break;
            case CONFETTI:
                drawConfetti(canvas);
                break;
            case SHINE:
                drawShine(canvas);
                break;
            default:
                drawSparkles(canvas);
                break;
        }
    }

    private void drawStamp(Canvas canvas) {
        float landing = phase(progress, 0f, IMPACT);
        float rebound = phase(progress, .60f, 1f);
        float rise = 65f * rebound * rebound * density;
        float drop = -63f * (1f - landing * landing) * density;
        float opacity = 1f - phase(progress, .64f, .94f);
        float centerX = bounds.centerX();
        float centerY = bounds.centerY();

        if (progress >= IMPACT) {
            float spread = phase(progress, IMPACT, .81f);
            fill(0xFFBB503B, (1f - spread) * .46f);
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(1.7f * density);
            canvas.drawCircle(centerX, centerY, (13 + 38 * spread) * density, ink);
        }
        if (opacity == 0f) return;

        fill(0xFF4D211B, opacity * .23f * landing);
        canvas.drawOval(centerX - 35 * density, centerY - 4 * density,
                centerX + 35 * density, centerY + 8 * density, ink);
        int frame = canvas.save();
        canvas.translate(centerX, centerY + drop - rise);
        canvas.scale(density, density);

        fill(0xFFFFFFFF, opacity);
        ink.setShader(WOOD_HANDLE);
        shape.reset();
        shape.moveTo(-12, -15);
        shape.cubicTo(-7, -27, -6, -35, -12, -42);
        shape.cubicTo(-31, -58, -15, -69, 0, -67);
        shape.cubicTo(15, -69, 31, -58, 12, -42);
        shape.cubicTo(6, -35, 7, -27, 12, -15);
        shape.close();
        canvas.drawPath(shape, ink);
        fill(0xFFFFE2BA, opacity * .47f);
        canvas.drawOval(-12, -63, 8, -59, ink);

        fill(0xFFFFFFFF, opacity);
        ink.setShader(WOOD_BASE);
        canvas.drawRoundRect(-38, -19, 38, 5, 11, 11, ink);
        fill(0xFF6C3023, opacity);
        canvas.drawOval(-37, -3, 37, 8, ink);
        fill(0xFFCB8B53, opacity * .8f);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(1.15f);
        for (int i = 0; i < 3; i++) {
            shape.reset();
            float y = -15 + i * 3;
            shape.moveTo(-30, y);
            shape.quadTo(-9, y - 3, 6, y + .5f);
            shape.quadTo(17, y + 2.2f, 32, y - .5f);
            canvas.drawPath(shape, ink);
        }
        canvas.restoreToCount(frame);
    }

    private void drawConfetti(Canvas canvas) {
        float burst = phase(progress, .16f, .95f);
        if (burst <= 0f || burst >= 1f) return;
        float spread = 1f - (1f - burst) * (1f - burst);
        float alpha = 1f - phase(burst, .50f, 1f);
        for (int i = 0; i < 16; i++) {
            double angle = i * 2.39996;
            float radius = (24 + (i * 17 % 53)) * density;
            float x = bounds.centerX() + (float) Math.cos(angle) * radius * spread;
            float y = bounds.centerY() + (float) Math.sin(angle) * radius * spread * .72f
                    - 21f * density * spread + 33f * density * burst * burst;
            fill(CONFETTI[i % CONFETTI.length], alpha);
            int particle = canvas.save();
            canvas.rotate(i * 31f + burst * 170f, x, y);
            canvas.drawRoundRect(x - 2.2f * density, y - 3.5f * density,
                    x + 2.2f * density, y + 3.5f * density, density, density, ink);
            canvas.restoreToCount(particle);
        }
    }

    private void drawShine(Canvas canvas) {
        float sweep = phase(progress, .31f, .84f);
        if (sweep <= 0f || sweep >= 1f) return;
        int frame = canvas.save();
        canvas.clipRect(bounds.left + bounds.width() * .16f, bounds.top + bounds.height() * .30f,
                bounds.right - bounds.width() * .16f, bounds.top + bounds.height() * .76f);
        canvas.translate(bounds.left + bounds.width() * sweep, bounds.centerY());
        canvas.rotate(22f);
        canvas.scale(density, density);
        fill(0xFFFFFFFF, .57f * pulse(sweep, 0f, 1f));
        ink.setShader(GLEAM);
        canvas.drawRect(-19, -bounds.height() / density, 19, bounds.height() / density, ink);
        canvas.restoreToCount(frame);
        drawSparkles(canvas);
    }

    private void drawSparkles(Canvas canvas) {
        float twinkle = pulse(progress, .25f, .91f);
        if (twinkle == 0f) return;
        fill(0xFFE3AC3E, twinkle);
        sparkle(canvas, bounds.right - 8 * density, bounds.top + 10 * density, 8 * density * twinkle);
        sparkle(canvas, bounds.left + 6 * density, bounds.bottom - 15 * density, 6 * density * twinkle);
    }

    private void sparkle(Canvas canvas, float x, float y, float radius) {
        shape.reset();
        shape.moveTo(x, y - radius);
        shape.lineTo(x + radius * .23f, y - radius * .24f);
        shape.lineTo(x + radius, y);
        shape.lineTo(x + radius * .23f, y + radius * .24f);
        shape.lineTo(x, y + radius);
        shape.lineTo(x - radius * .23f, y + radius * .24f);
        shape.lineTo(x - radius, y);
        shape.lineTo(x - radius * .23f, y - radius * .24f);
        shape.close();
        canvas.drawPath(shape, ink);
    }

    private void fill(int color, float opacity) {
        ink.setShader(null);
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(color);
        ink.setAlpha(Math.round(opacity * 255));
    }

    private static float phase(float value, float start, float end) {
        return Math.max(0f, Math.min(1f, (value - start) / (end - start)));
    }

    private static float pulse(float value, float start, float end) {
        float progress = phase(value, start, end);
        return 4f * progress * (1f - progress);
    }
}
