package tw.dayplan.reminder;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.PathShape;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    static final int CREAM = Color.rgb(245, 245, 238);
    static final int WHITE = Color.WHITE;
    static final int GREEN = Color.rgb(23, 76, 65);
    static final int DEEP = Color.rgb(18, 62, 53);
    static final int INK = Color.rgb(27, 46, 39);
    static final int MUTED = Color.rgb(75, 95, 85);
    static final int SOFT = Color.rgb(230, 241, 222);
    static final int LIME = Color.rgb(222, 243, 203);
    static final int LINE = Color.rgb(215, 224, 213);
    static final int RED = Color.rgb(153, 51, 43);

    static int dp(Context c, float value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }

    static LinearLayout column(Context c) {
        LinearLayout layout = new LinearLayout(c);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    static LinearLayout row(Context c) {
        LinearLayout layout = new LinearLayout(c);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    static TextView text(Context c, String value, float size, int color, boolean bold) {
        TextView view = new TextView(c);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setIncludeFontPadding(true);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    static Button button(Context c, String value, int textColor, int fill, float size) {
        Button view = new Button(c);
        view.setText(value);
        view.setTextColor(textColor);
        view.setTextSize(size);
        view.setGravity(Gravity.CENTER);
        view.setAllCaps(false);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setStateListAnimator(null);
        view.setMinHeight(0);
        view.setMinimumHeight(0);
        view.setMinWidth(0);
        view.setMinimumWidth(0);
        view.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8));
        view.setBackground(buttonBackground(c, fill));
        return view;
    }

    static ImageButton navigationArrow(Context c, boolean left) {
        float tip = left ? 4 : 20;
        float tail = left ? 20 : 4;
        float shoulder = left ? 11 : 13;
        Path path = new Path();
        path.moveTo(tail, 12);
        path.lineTo(tip, 12);
        path.moveTo(shoulder, 5);
        path.lineTo(tip, 12);
        path.lineTo(shoulder, 19);
        return iconButton(c, lineIcon(c, path, 26), SOFT);
    }

    static ShapeDrawable copyIcon(Context c) {
        Path path = new Path();
        path.addRoundRect(3, 7, 16, 22, 2, 2, Path.Direction.CW);
        path.moveTo(8, 3);
        path.lineTo(19, 3);
        path.quadTo(21, 3, 21, 5);
        path.lineTo(21, 17);
        return lineIcon(c, path, 22);
    }

    static ShapeDrawable checkIcon(Context c) {
        Path path = new Path();
        path.moveTo(4, 12);
        path.lineTo(9, 17);
        path.lineTo(20, 6);
        return lineIcon(c, path, 22);
    }

    static ShapeDrawable closeIcon(Context c) {
        Path path = new Path();
        path.moveTo(6, 6);
        path.lineTo(18, 18);
        path.moveTo(18, 6);
        path.lineTo(6, 18);
        return lineIcon(c, path, 22);
    }

    static ShapeDrawable addIcon(Context c) {
        Path path = new Path();
        path.moveTo(5, 12);
        path.lineTo(19, 12);
        path.moveTo(12, 5);
        path.lineTo(12, 19);
        ShapeDrawable icon = lineIcon(c, path, 27);
        icon.setTint(WHITE);
        return icon;
    }

    static ShapeDrawable moreIcon(Context c) {
        Path path = new Path();
        for (int x : new int[]{5, 12, 19}) path.addCircle(x, 12, .75f, Path.Direction.CW);
        return lineIcon(c, path, 20);
    }

    static ShapeDrawable agendaIcon(Context c) {
        Path path = new Path();
        path.addRoundRect(3, 4, 21, 21, 3, 3, Path.Direction.CW);
        path.moveTo(7, 2);
        path.lineTo(7, 6);
        path.moveTo(17, 2);
        path.lineTo(17, 6);
        path.moveTo(4, 10);
        path.lineTo(20, 10);
        path.moveTo(8, 15);
        path.lineTo(16, 15);
        return lineIcon(c, path, 22);
    }

    static ShapeDrawable statisticsIcon(Context c) {
        Path path = new Path();
        path.moveTo(4, 3);
        path.lineTo(4, 20);
        path.lineTo(21, 20);
        path.moveTo(8, 15);
        path.lineTo(12, 10);
        path.lineTo(16, 13);
        path.lineTo(21, 6);
        return lineIcon(c, path, 22);
    }

    static ShapeDrawable settingsIcon(Context c) {
        Path path = new Path();
        for (int y : new int[]{6, 12, 18}) {
            int thumb = y == 12 ? 15 : 8;
            path.moveTo(3, y);
            path.lineTo(thumb - 2, y);
            path.moveTo(thumb + 2, y);
            path.lineTo(21, y);
            path.addCircle(thumb, y, 1.35f, Path.Direction.CW);
        }
        return lineIcon(c, path, 22);
    }

    private static ShapeDrawable lineIcon(Context c, Path path, int size) {
        ShapeDrawable icon = new ShapeDrawable(new PathShape(path, 24, 24));
        icon.setIntrinsicWidth(dp(c, size));
        icon.setIntrinsicHeight(dp(c, size));
        Paint paint = icon.getPaint();
        paint.setAntiAlias(true);
        paint.setColor(GREEN);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.6f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        return icon;
    }

    static ImageButton iconButton(Context c, ShapeDrawable icon, int fill) {
        ImageButton button = new ImageButton(c);
        button.setBackground(buttonBackground(c, fill));
        button.setStateListAnimator(null);
        button.setPadding(0, 0, 0, 0);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setImageDrawable(icon);
        return button;
    }

    private static RippleDrawable buttonBackground(Context c, int fill) {
        return new RippleDrawable(ColorStateList.valueOf(0x220C2B25),
                shape(c, fill, 14, 0), shape(c, WHITE, 14, 0));
    }

    static GradientDrawable shape(Context c, int fill, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(c, radius));
        if (stroke != 0) shape.setStroke(dp(c, 1), stroke);
        return shape;
    }

    static void pad(View view, int left, int top, int right, int bottom) {
        Context c = view.getContext();
        view.setPadding(dp(c, left), dp(c, top), dp(c, right), dp(c, bottom));
    }

    static void gap(LinearLayout target, int height) {
        View child = new View(target.getContext());
        target.addView(child, new LinearLayout.LayoutParams(1, dp(target.getContext(), height)));
    }

    static void inset(Activity activity, View pane, View top, View bottom) {
        if (Build.VERSION.SDK_INT >= 35) {
            activity.getWindow().setDecorFitsSystemWindows(false);
            pane.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(android.view.WindowInsets.Type.ime());
                pane.setPadding(bars.left, 0, bars.right, 0);
                top.getLayoutParams().height = bars.top;
                bottom.getLayoutParams().height = Math.max(bars.bottom, ime.bottom);
                top.requestLayout();
                bottom.requestLayout();
                return insets;
            });
        }
    }
}
