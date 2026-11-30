package tw.dayplan.reminder;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

final class BadgeArtwork extends Drawable {
    private static final Shader VIOLET_ENAMEL = new LinearGradient(0, 12, 0, 78,
            0xFF854589, 0xFF402149, Shader.TileMode.CLAMP);
    private static final Shader SILVER_RIM = new LinearGradient(0, 12, 0, 78,
            0xFFE4F1FC, 0xFF899EB7, Shader.TileMode.CLAMP);
    private static final Shader BLUE_ENAMEL = new LinearGradient(0, 12, 0, 78,
            0xFF3E6080, 0xFF17283F, Shader.TileMode.CLAMP);
    private final CompletionBadge.Style style;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF arc = new RectF();
    private int alpha = 255;

    BadgeArtwork(CompletionBadge.Style style) {
        this.style = style;
    }

    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        int layer = canvas.save();
        canvas.translate(bounds.left, bounds.top);
        if (style == CompletionBadge.Style.WOOD) {
            float size = Math.min(bounds.width(), bounds.height());
            canvas.translate((bounds.width() - size) / 2, (bounds.height() - size) / 2);
            canvas.scale(size / 100, size / 100);
            drawSeal(canvas);
        } else {
            canvas.scale(bounds.width() / 144f, bounds.height() / 88f);
            if (style == CompletionBadge.Style.RIBBON) drawRibbon(canvas);
            else drawSilver(canvas);
        }
        canvas.restoreToCount(layer);
    }

    private void drawSeal(Canvas canvas) {
        fill(0xFFFFF2E1);
        canvas.drawCircle(50, 50, 47.5f, paint);
        stroke(0xFFAB3026, 3.05f);
        canvas.drawCircle(50, 50, 44, paint);
        stroke(0xFFBA3B2D, 1.25f);
        canvas.drawCircle(50, 50, 39.2f, paint);
        fill(0xFFB43429);
        star(canvas, 50, 19, 5.2f);
        star(canvas, 50, 81, 4.5f);
        canvas.drawCircle(34, 21, 1.3f, paint);
        canvas.drawCircle(66, 21, 1.3f, paint);
        canvas.drawCircle(35, 78, 1.3f, paint);
        canvas.drawCircle(65, 78, 1.3f, paint);

        stroke(0xFFF6D6BC, .85f);
        arc.set(6, 6, 94, 94);
        canvas.drawArc(arc, 32, 10, false, paint);
        canvas.drawArc(arc, 140, 5, false, paint);
        canvas.drawArc(arc, 211, 8, false, paint);
        canvas.drawArc(arc, 292, 6, false, paint);
    }

    private void drawRibbon(Canvas canvas) {
        fill(0xFFA85094);
        polygon(canvas, 25, 49, 8, 56, 13, 65, 2, 74, 32, 75);
        polygon(canvas, 119, 49, 136, 56, 131, 65, 142, 74, 112, 75);
        fill(0xFF733777);
        polygon(canvas, 24, 57, 32, 72, 11, 72);
        polygon(canvas, 120, 57, 112, 72, 133, 72);
        fill(0xFFDCA953);
        canvas.drawRoundRect(14, 10, 130, 79, 26, 26, paint);
        gradient(VIOLET_ENAMEL);
        canvas.drawRoundRect(17, 13, 127, 76, 23, 23, paint);
        stroke(0xFFF7D998, 1f);
        canvas.drawRoundRect(21, 17, 123, 72, 19, 19, paint);
        fill(0xFFFFDE8B);
        star(canvas, 72, 24, 7);
        star(canvas, 56, 26, 3.5f);
        star(canvas, 88, 26, 3.5f);
        canvas.drawRoundRect(59, 67, 85, 69, 1, 1, paint);
    }

    private void drawSilver(Canvas canvas) {
        gradient(SILVER_RIM);
        shield(canvas, 0);
        gradient(BLUE_ENAMEL);
        shield(canvas, 3.5f);
        fill(0xFFE9F3FF);
        polygon(canvas, 72, 13, 81, 22, 72, 30, 63, 22);
        fill(0xFFACC4DB);
        polygon(canvas, 72, 13, 72, 30, 63, 22);
        for (int i = 0; i < 4; i++) {
            float x = 30 + i * 4.8f;
            float y = 61 + i * 3;
            fill(0xFFC6D9EC);
            leaf(canvas, x, y, -28f + 13f * i);
            leaf(canvas, 144 - x, y, 28f - 13f * i);
        }
    }

    private void shield(Canvas canvas, float inset) {
        int layer = canvas.save();
        canvas.scale(1f - inset / 72f, 1f - inset / 44f, 72, 44);
        path.reset();
        path.moveTo(72, 4);
        path.lineTo(128, 17);
        path.lineTo(132, 50);
        path.quadTo(129, 71, 72, 84);
        path.quadTo(15, 71, 12, 50);
        path.lineTo(16, 17);
        path.close();
        canvas.drawPath(path, paint);
        canvas.restoreToCount(layer);
    }

    private void leaf(Canvas canvas, float x, float y, float rotation) {
        int layer = canvas.save();
        canvas.rotate(rotation, x, y);
        canvas.drawOval(x - 2.2f, y - 5, x + 2.2f, y + 5, paint);
        canvas.restoreToCount(layer);
    }

    private void star(Canvas canvas, float x, float y, float radius) {
        path.reset();
        for (int i = 0; i < 10; i++) {
            double angle = -Math.PI / 2 + i * Math.PI / 5;
            float length = i % 2 == 0 ? radius : radius * .45f;
            float px = x + (float) Math.cos(angle) * length;
            float py = y + (float) Math.sin(angle) * length;
            if (i == 0) path.moveTo(px, py);
            else path.lineTo(px, py);
        }
        path.close();
        canvas.drawPath(path, paint);
    }

    private void polygon(Canvas canvas, float... coordinates) {
        path.reset();
        path.moveTo(coordinates[0], coordinates[1]);
        for (int i = 2; i < coordinates.length; i += 2) path.lineTo(coordinates[i], coordinates[i + 1]);
        path.close();
        canvas.drawPath(path, paint);
    }

    private void fill(int color) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setAlpha(alpha);
    }

    private void stroke(int color, float width) {
        fill(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
    }

    private void gradient(Shader shader) {
        fill(0xFFFFFFFF);
        paint.setShader(shader);
    }

    @Override public void setAlpha(int alpha) {
        this.alpha = alpha;
        invalidateSelf();
    }

    @Override public void setColorFilter(ColorFilter filter) {
        paint.setColorFilter(filter);
        invalidateSelf();
    }

    @Override public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
