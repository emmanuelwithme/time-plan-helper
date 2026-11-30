package tw.dayplan.reminder;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

final class PlanCardMotion extends View {
    private static final long DELETE_DURATION = 1450;
    private static final long EDIT_DURATION = 1760;
    private static final float DELETE_BREAK = .12f;
    private static final float DROP_START = .14f;
    private static final float IMPACT = .43f;
    private static final float FRAGMENTS_END = .88f;
    private final FrameLayout stage;
    private final View original;
    private final Runnable after;
    private final Bitmap oldCard;
    private final Bitmap newCard;
    private final RectF target;
    private final RectF newTarget;
    private final List<Shard> shards;
    private final Paint image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint gray = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint fracture = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
    private float progress;
    private boolean finished;

    static PlanCardMotion create(FrameLayout stage, View card, View previous, View replacement, Runnable after) {
        if (!ValueAnimator.areAnimatorsEnabled() || card == null || stage.getWidth() <= 0
                || stage.getHeight() <= 0 || card.getWidth() <= 0 || card.getHeight() <= 0
                || !card.getGlobalVisibleRect(new Rect())) return null;
        return new PlanCardMotion(stage, card, previous, replacement, after);
    }

    private PlanCardMotion(FrameLayout stage, View card, View previous, View replacement, Runnable after) {
        super(stage.getContext());
        this.stage = stage;
        original = card;
        this.after = after;
        oldCard = previous == null ? snapshot(card) : snapshot(previous, card.getWidth());
        int[] parent = new int[2];
        int[] position = new int[2];
        stage.getLocationOnScreen(parent);
        card.getLocationOnScreen(position);
        float left = position[0] - parent[0];
        float top = position[1] - parent[1];
        target = new RectF(left, top, left + card.getWidth(), top + card.getHeight());

        if (replacement != null) {
            newCard = snapshot(replacement, card.getWidth());
            newTarget = new RectF(left, top, target.right, top + replacement.getHeight());
        } else {
            newCard = null;
            newTarget = null;
        }
        ColorMatrix faded = new ColorMatrix();
        faded.setSaturation(0f);
        ColorMatrix dimmed = new ColorMatrix();
        dimmed.setScale(.88f, .88f, .88f, 1f);
        faded.postConcat(dimmed);
        gray.setColorFilter(new ColorMatrixColorFilter(faded));
        fracture.setColor(0xFF967F65);
        fracture.setStyle(Paint.Style.STROKE);
        fracture.setStrokeWidth(Ui.dp(getContext(), 1));
        shards = cut(target);

        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        animator.setDuration(newCard == null ? DELETE_DURATION : EDIT_DURATION);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(value -> {
            progress = (float) value.getAnimatedValue();
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                finish();
            }
        });
    }

    private static Bitmap snapshot(View view) {
        int width = view.getWidth();
        int height = view.getHeight();
        float scale = Math.min(1f, 1024f / Math.max(width, height));
        Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(width * scale)),
                Math.max(1, Math.round(height * scale)), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(scale, scale);
        view.draw(canvas);
        return bitmap;
    }

    private static Bitmap snapshot(View view, int width) {
        view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, width, view.getMeasuredHeight());
        return snapshot(view);
    }

    void start() {
        original.setVisibility(INVISIBLE);
        stage.addView(this, new FrameLayout.LayoutParams(-1, -1));
        layout(0, 0, stage.getWidth(), stage.getHeight());
        animator.start();
    }

    void finish() {
        if (finished) return;
        finished = true;
        animator.cancel();
        stage.removeView(this);
        original.setVisibility(VISIBLE);
        after.run();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (newCard == null) {
            if (progress < DELETE_BREAK) {
                canvas.drawBitmap(oldCard, null, target, image);
            } else {
                drawShards(canvas, phase(progress, DELETE_BREAK, 1f), true);
            }
            return;
        }

        if (progress < IMPACT) {
            canvas.drawBitmap(oldCard, null, target, image);
            gray.setAlpha(Math.round(255 * phase(progress, 0f, DROP_START)));
            canvas.drawBitmap(oldCard, null, target, gray);
            gray.setAlpha(255);
            float fall = phase(progress, DROP_START, IMPACT);
            float heightAbove = newTarget.bottom + Ui.dp(getContext(), 18);
            drawArriving(canvas, -heightAbove * (1f - fall * fall));
        } else {
            float hit = phase(progress, IMPACT, FRAGMENTS_END);
            float rebound = (float) (-Math.sin(hit * Math.PI * 2f) * (1f - hit) * Ui.dp(getContext(), 8));
            drawArriving(canvas, rebound);
            if (progress < FRAGMENTS_END) drawShards(canvas, hit, false);
        }
    }

    private void drawArriving(Canvas canvas, float y) {
        int layer = canvas.save();
        canvas.translate(0f, y);
        canvas.drawBitmap(newCard, null, newTarget, image);
        canvas.restoreToCount(layer);
    }

    private void drawShards(Canvas canvas, float time, boolean upward) {
        Paint ink = upward ? image : gray;
        float opacity = 1f - phase(time, upward ? .70f : .58f, 1f);
        ink.setAlpha(Math.round(255 * opacity));
        fracture.setAlpha(Math.round(140 * opacity));
        float burst = phase(time, 0f, .38f);
        float travel = phase(time, .31f, 1f);
        float scatter = .43f * burst + .57f * travel;
        float spread = Ui.dp(getContext(), upward ? 124 : 150);
        float lift = target.bottom + target.height() + Ui.dp(getContext(), 60);
        for (Shard shard : shards) {
            int level = canvas.save();
            float x = shard.side * spread * scatter;
            float y = shard.kick * spread * scatter + (upward ? -lift : Ui.dp(getContext(), 80)) * travel * travel;
            canvas.translate(x, y);
            canvas.rotate(shard.turn * scatter, shard.x, shard.y);
            canvas.clipPath(shard.shape);
            canvas.drawBitmap(oldCard, null, target, ink);
            canvas.drawPath(shard.shape, fracture);
            canvas.restoreToCount(level);
        }
        ink.setAlpha(255);
    }

    private static float phase(float progress, float start, float end) {
        return Math.max(0f, Math.min(1f, (progress - start) / (end - start)));
    }

    private static List<Shard> cut(RectF bounds) {
        int columns = 6;
        int rows = 3;
        Random random = new Random(981_351);
        float[][] x = new float[rows + 1][columns + 1];
        float[][] y = new float[rows + 1][columns + 1];
        for (int row = 0; row <= rows; row++) {
            for (int col = 0; col <= columns; col++) {
                float dx = col == 0 || col == columns ? 0f : (random.nextFloat() - .5f) * .60f;
                float dy = row == 0 || row == rows ? 0f : (random.nextFloat() - .5f) * .60f;
                x[row][col] = bounds.left + (col + dx) * bounds.width() / columns;
                y[row][col] = bounds.top + (row + dy) * bounds.height() / rows;
            }
        }
        List<Shard> pieces = new ArrayList<>(rows * columns * 2);
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < columns; col++) {
                pieces.add(new Shard(x[row][col], y[row][col], x[row][col + 1], y[row][col + 1],
                        x[row + 1][col + 1], y[row + 1][col + 1], bounds, random));
                pieces.add(new Shard(x[row][col], y[row][col], x[row + 1][col + 1], y[row + 1][col + 1],
                        x[row + 1][col], y[row + 1][col], bounds, random));
            }
        }
        return pieces;
    }

    private static final class Shard {
        final Path shape = new Path();
        final float x;
        final float y;
        final float side;
        final float kick;
        final float turn;

        Shard(float ax, float ay, float bx, float by, float cx, float cy, RectF bounds, Random random) {
            shape.moveTo(ax, ay);
            shape.lineTo(bx, by);
            shape.lineTo(cx, cy);
            shape.close();
            x = (ax + bx + cx) / 3f;
            y = (ay + by + cy) / 3f;
            side = (x - bounds.centerX()) / bounds.width() * 2.2f + (random.nextFloat() - .5f) * .55f;
            kick = (random.nextFloat() - .5f) * 1.1f;
            turn = (random.nextFloat() - .5f) * 190f;
        }
    }
}
