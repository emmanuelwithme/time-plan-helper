package tw.dayplan.reminder;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** The comic punctuation drawn above a full-screen reminder. */
final class ReminderMarks extends View {
    private static final int OUTLINE = 0xFF20192E;
    private static Bitmap notificationIcon;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path burst = new Path();

    ReminderMarks(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        for (int point = 0; point < 28; point++) {
            double angle = Math.PI * point / 14 - Math.PI / 2;
            float radius = point % 2 == 0 ? 1f : .78f;
            float x = (float) (Math.cos(angle) * 49 * radius);
            float y = (float) (Math.sin(angle) * 34 * radius);
            if (point == 0) burst.moveTo(x, y);
            else burst.lineTo(x, y);
        }
        burst.close();
    }

    static Bitmap notificationIcon(Context context) {
        if (notificationIcon == null) {
            Bitmap bitmap = Bitmap.createBitmap(144, 64, Bitmap.Config.ARGB_8888);
            ReminderMarks marks = new ReminderMarks(context);
            marks.layout(0, 0, bitmap.getWidth(), bitmap.getHeight());
            marks.draw(new Canvas(bitmap));
            notificationIcon = bitmap;
        }
        return notificationIcon;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float scale = Math.min(getWidth() / 230f, getHeight() / 94f);
        int outer = canvas.save();
        canvas.translate((getWidth() - 230 * scale) / 2, (getHeight() - 94 * scale) / 2);
        canvas.scale(scale, scale);

        sparkle(canvas, 18, 34, 8, 0xFFFFC367);
        sparkle(canvas, 53, 81, 6, 0xFFB5A5FF);
        sparkle(canvas, 210, 30, 7, 0xFFB5A5FF);
        sparkle(canvas, 211, 74, 8, 0xFF7EF6D3);
        drawBurst(canvas, 62, 47, -17, .66f, 0xFFFFC367);
        drawBurst(canvas, 169, 46, 14, .69f, 0xFF7EF6D3);
        drawBurst(canvas, 115, 48, -4, 1f, 0xFFFF849E);
        canvas.restoreToCount(outer);
    }

    private void drawBurst(Canvas canvas, float x, float y, float angle, float scale, int color) {
        int outer = canvas.save();
        canvas.translate(x, y);
        canvas.rotate(angle);
        canvas.scale(scale, scale);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(OUTLINE);
        canvas.save();
        canvas.translate(3, 5);
        canvas.drawPath(burst, paint);
        canvas.restore();
        paint.setColor(color);
        canvas.drawPath(burst, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3.5f);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(OUTLINE);
        canvas.drawPath(burst, paint);
        paint.setStyle(Paint.Style.FILL);
        mark(canvas, 0, 1.05f);
        mark(canvas, -19, .64f);
        mark(canvas, 19, .64f);
        canvas.restoreToCount(outer);
    }

    private void mark(Canvas canvas, float x, float scale) {
        int outer = canvas.save();
        canvas.translate(x, 0);
        canvas.scale(scale, scale);
        paint.setColor(OUTLINE);
        canvas.drawRoundRect(-4.5f, -17, 4.5f, 5, 4.5f, 4.5f, paint);
        canvas.drawCircle(0, 12, 4.4f, paint);
        paint.setColor(0xFFF8E8FB);
        canvas.drawRoundRect(-2, -14, 0, -7, 1, 1, paint);
        canvas.restoreToCount(outer);
    }

    private void sparkle(Canvas canvas, float x, float y, float radius, int color) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2.2f);
        paint.setColor(color);
        canvas.drawLine(x - radius / 2, y, x + radius / 2, y, paint);
        canvas.drawLine(x, y - radius, x, y + radius, paint);
    }
}
