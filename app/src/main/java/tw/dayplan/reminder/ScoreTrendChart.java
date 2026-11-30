package tw.dayplan.reminder;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

final class ScoreTrendChart extends View {
    private final double[] scores;
    private final String[] labels;
    private final int today;
    private final boolean hasScores;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DashPathEffect gapStroke;
    private final float density;
    private final float textSize;
    private ValueAnimator animator;
    private float animationProgress = 1;

    ScoreTrendChart(Context context, ScoreReport report) {
        super(context);
        today = report.todayIndex;
        scores = new double[report.scores.size()];
        labels = new String[scores.length];
        density = getResources().getDisplayMetrics().density;
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12,
                getResources().getDisplayMetrics());
        gapStroke = new DashPathEffect(new float[]{5 * density, 4 * density}, 0);
        boolean any = false;
        for (int i = 0; i < scores.length; i++) {
            scores[i] = report.scores.get(i);
            labels[i] = report.period.axisLabel(report.pointDate(i));
            any |= !Double.isNaN(scores[i]);
        }
        hasScores = any;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription(hasScores ? report.period.title + "分數折線圖，詳細分數列在下方。"
                : "這段期間尚無分數。");
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (hasScores && ValueAnimator.areAnimatorsEnabled()) {
            animationProgress = 0;
            animator = ValueAnimator.ofFloat(0, 1);
            animator.setDuration(520);
            animator.setInterpolator(new DecelerateInterpolator());
            animator.addUpdateListener(value -> {
                animationProgress = (float) value.getAnimatedValue();
                invalidate();
            });
            animator.start();
        }
    }

    @Override protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        animationProgress = 1;
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        paint.setTextSize(textSize);
        float left = paint.measureText("100") + 10 * density;
        float widestLabel = 0;
        for (String label : labels) widestLabel = Math.max(widestLabel, paint.measureText(label));
        float right = getWidth() - Math.max(8 * density, widestLabel / 2 + 2 * density);
        float top = Math.max(14 * density, textSize);
        float bottom = getHeight() - textSize - 18 * density;
        if (right <= left || bottom <= top) return;
        float step = (right - left) / Math.max(1, scores.length - 1);
        float centerText = -(paint.ascent() + paint.descent()) / 2;

        paint.setStrokeWidth(density);
        paint.setTextAlign(Paint.Align.RIGHT);
        for (int level = 0; level <= 100; level += 25) {
            float y = pointY(level, top, bottom);
            paint.setColor(Ui.LINE);
            canvas.drawLine(left, y, right, y, paint);
            paint.setColor(Ui.MUTED);
            canvas.drawText(Integer.toString(level), left - 7 * density, y + centerText, paint);
        }

        paint.setTextAlign(Paint.Align.CENTER);
        int labelEvery = Math.max(1, (int) Math.ceil((widestLabel + 5 * density) / step));
        int last = labels.length - 1;
        for (int i = 0; i < labels.length; i++) {
            float x = left + i * step;
            paint.setColor(0xFFE8EEE6);
            canvas.drawLine(x, top, x, bottom, paint);
            if (i == 0 || i == last || (i % labelEvery == 0 && last - i >= labelEvery)) {
                paint.setColor(i == today ? Ui.GREEN : Ui.MUTED);
                paint.setFakeBoldText(i == today);
                canvas.drawText(labels[i], x, bottom + 16 * density + centerText, paint);
            }
        }
        paint.setFakeBoldText(false);

        if (!hasScores) {
            paint.setColor(Ui.MUTED);
            canvas.drawText("這段期間尚無分數", (left + right) / 2, (top + bottom) / 2 + centerText, paint);
            return;
        }

        paint.setColor(Ui.GREEN);
        paint.setStrokeWidth(2.5f * density);
        paint.setStrokeCap(Paint.Cap.ROUND);
        int previous = -1;
        for (int i = 0; i < scores.length; i++) {
            if (Double.isNaN(scores[i])) continue;
            if (previous >= 0) {
                paint.setPathEffect(i > previous + 1 ? gapStroke : null);
                canvas.drawLine(left + previous * step, pointY(scores[previous] * animationProgress, top, bottom),
                        left + i * step, pointY(scores[i] * animationProgress, top, bottom), paint);
            }
            previous = i;
        }
        paint.setPathEffect(null);

        float dot = Math.min(3.5f * density, Math.max(1.5f * density, step / 4));
        for (int i = 0; i < scores.length; i++) {
            if (Double.isNaN(scores[i])) continue;
            float x = left + i * step;
            float y = pointY(scores[i] * animationProgress, top, bottom);
            paint.setColor(i == today ? Ui.LIME : Ui.WHITE);
            canvas.drawCircle(x, y, dot + (i == today ? 2.5f : 1.5f) * density, paint);
            paint.setColor(Ui.GREEN);
            canvas.drawCircle(x, y, dot, paint);
        }
    }

    private float pointY(double score, float top, float bottom) {
        return bottom - (float) (score / 100) * (bottom - top);
    }
}
