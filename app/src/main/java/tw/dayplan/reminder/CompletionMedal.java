package tw.dayplan.reminder;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** The medal is drawn independently of its name so the TextView can size and read it normally. */
final class CompletionMedal extends Drawable {
    private static final float WIDTH = 152f;
    private static final float HEIGHT = 88f;
    private static final Shader GOLD = new LinearGradient(32, 3, 115, 83,
            new int[]{0xFFF6CC6F, 0xFFFFF6CB, 0xFFE3AB4A, 0xFF934A16, 0xFFFFD37A},
            new float[]{0f, .24f, .49f, .75f, 1f}, Shader.TileMode.CLAMP);
    private static final Shader ENAMEL = new LinearGradient(0, 13, 0, 81,
            0xFF276850, 0xFF0B3229, Shader.TileMode.CLAMP);
    private static final Path RIBBON = polygon(
            15, 44, 137, 44, 147, 54, 152, 54, 146, 64, 152, 74, 0, 74, 6, 64, 0, 54, 5, 54);
    private static final Path FOLDS = polygon(5, 54, 17, 50, 17, 75, 5, 74, 9, 64);
    private static final Path RIM = shield();
    private static final Path STAR = polygon(76, 12, 78.6f, 18.2f, 85.4f, 18.7f, 80.1f, 23.1f,
            81.8f, 29.6f, 76, 26.1f, 70.2f, 29.6f, 71.9f, 23.1f, 66.6f, 18.7f, 73.4f, 18.2f);
    private static final Path SMALL_STARS = smallStars();
    private static final Path LEAVES = leaves();

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int opacity = 255;

    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        int checkpoint = canvas.save();
        canvas.translate(bounds.left, bounds.top);
        canvas.scale(bounds.width() / WIDTH, bounds.height() / HEIGHT);

        fill(canvas, RIBBON, 0, GOLD);
        fill(canvas, FOLDS, 0xFF8A4919, null);
        mirror(canvas, FOLDS, 0xFF8A4919);
        fill(canvas, RIM, 0, GOLD);

        int plate = canvas.save();
        canvas.scale(.917f, .870f, 76, 44);
        fill(canvas, RIM, 0, ENAMEL);
        paint.setShader(null);
        paint.setColor(0xFFF9DA8B);
        paint.setAlpha(opacity);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.35f);
        canvas.scale(.945f, .92f, 76, 44);
        canvas.drawPath(RIM, paint);
        canvas.restoreToCount(plate);

        fill(canvas, STAR, 0, GOLD);
        fill(canvas, SMALL_STARS, 0xFFFFDC89, null);
        fill(canvas, LEAVES, 0xFFDFB65D, null);
        mirror(canvas, LEAVES, 0xFFDFB65D);
        paint.setColor(0xFFEBD08C);
        paint.setAlpha(opacity);
        paint.setStrokeWidth(1.2f);
        canvas.drawLine(65, 75, 87, 75, paint);
        canvas.restoreToCount(checkpoint);
    }

    private void mirror(Canvas canvas, Path path, int color) {
        int layer = canvas.save();
        canvas.scale(-1, 1, 76, 0);
        fill(canvas, path, color, null);
        canvas.restoreToCount(layer);
    }

    private void fill(Canvas canvas, Path path, int color, Shader shader) {
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(shader);
        paint.setColor(color);
        paint.setAlpha(opacity);
        canvas.drawPath(path, paint);
    }

    private static Path shield() {
        Path path = new Path();
        path.moveTo(76, 4);
        path.cubicTo(91, 15, 113, 19, 134, 21);
        path.quadTo(141, 22, 141, 31);
        path.lineTo(141, 58);
        path.cubicTo(137, 70, 114, 80, 76, 85);
        path.cubicTo(38, 80, 15, 70, 11, 58);
        path.lineTo(11, 31);
        path.quadTo(11, 22, 18, 21);
        path.cubicTo(39, 19, 61, 15, 76, 4);
        path.close();
        return path;
    }

    private static Path smallStars() {
        Path result = polygon(56, 22, 58, 26, 62, 28, 58, 30, 56, 34, 54, 30, 50, 28, 54, 26);
        result.addPath(polygon(96, 22, 98, 26, 102, 28, 98, 30, 96, 34, 94, 30, 90, 28, 94, 26));
        return result;
    }

    private static Path leaves() {
        Path path = new Path();
        path.moveTo(35, 70);
        path.quadTo(26, 68, 27, 59);
        path.quadTo(35, 62, 35, 70);
        path.moveTo(29, 64);
        path.quadTo(20, 60, 23, 52);
        path.quadTo(29, 55, 29, 64);
        path.moveTo(36, 72);
        path.quadTo(37, 66, 44, 66);
        path.quadTo(43, 71, 36, 72);
        return path;
    }

    private static Path polygon(float... points) {
        Path path = new Path();
        path.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
        path.close();
        return path;
    }

    @Override public void setAlpha(int alpha) {
        opacity = alpha;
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
