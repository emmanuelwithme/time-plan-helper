package tw.dayplan.reminder;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.TextStyle;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    private enum Page { QUERY, ADD, EDIT, DELETE, COMPLETE, STATS, HELP, SETTINGS }

    static boolean visible;
    private Page page = Page.QUERY;
    private LocalDate day = LocalDate.now();
    private LocalDate addDay = day;
    private LocalDate statisticsDay = day;
    private ScorePeriod statisticsPeriod = ScorePeriod.WEEK;
    private PlanStore store;
    private LinearLayout root;
    private LinearLayout body;
    private EditText draft;
    private PlanCardMotion cardMotion;
    private String draftText = "";
    private float downX;
    private float downY;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        store = PlanStore.get(this);
        if (state != null) {
            page = Page.valueOf(state.getString("page", "QUERY"));
            day = LocalDate.parse(state.getString("day", day.toString()));
            addDay = LocalDate.parse(state.getString("addDay", day.toString()));
            statisticsDay = LocalDate.parse(state.getString("statisticsDay", statisticsDay.toString()));
            statisticsPeriod = ScorePeriod.valueOf(state.getString("statisticsPeriod", statisticsPeriod.name()));
            draftText = state.getString("draft", "");
        }
        Reminders.channels(this);
        render();
    }

    @Override public void onStart() {
        super.onStart();
        visible = true;
    }

    @Override public void onResume() {
        super.onResume();
        Reminders.schedule(this);
        if (page == Page.SETTINGS || page == Page.QUERY || page == Page.COMPLETE || page == Page.STATS) render();
    }

    @Override public void onStop() {
        visible = false;
        if (cardMotion != null) cardMotion.finish();
        super.onStop();
    }

    @Override public void onSaveInstanceState(Bundle out) {
        captureDraft();
        out.putString("page", page.name());
        out.putString("day", day.toString());
        out.putString("addDay", addDay.toString());
        out.putString("statisticsDay", statisticsDay.toString());
        out.putString("statisticsPeriod", statisticsPeriod.name());
        out.putString("draft", draftText);
        super.onSaveInstanceState(out);
    }

    @Override public void onBackPressed() {
        if (cardMotion != null) {
            cardMotion.finish();
            return;
        }
        if (page == Page.QUERY) super.onBackPressed();
        else switchTo(Page.QUERY);
    }

    private void captureDraft() {
        if (draft != null) draftText = draft.getText().toString();
    }

    private void switchTo(Page next) {
        if (next == page || cardMotion != null) return;
        captureDraft();
        if (page == Page.ADD && !draftText.trim().isEmpty()) {
            new AlertDialog.Builder(this).setTitle("要離開新增頁面嗎？")
                    .setMessage("輸入的文字會保留在新增頁面，回來可以繼續編輯。")
                    .setNegativeButton("繼續編輯", null)
                    .setPositiveButton("離開", (d, w) -> openPage(next))
                    .show();
        } else {
            openPage(next);
        }
    }

    private void openPage(Page next) {
        if (draft != null) keyboardOff(draft);
        if (next == Page.ADD && draftText.isEmpty()) addDay = day;
        page = next;
        render();
    }

    private void render() {
        draft = null;
        setVolumeControlStream(page == Page.SETTINGS ? AudioManager.STREAM_ALARM
                : AudioManager.USE_DEFAULT_STREAM_TYPE);
        root = Ui.column(this);
        root.setBackgroundColor(Ui.CREAM);
        root.setFocusableInTouchMode(true);
        View topInset = new View(this);
        topInset.setBackgroundColor(Ui.GREEN);
        root.addView(topInset, new LinearLayout.LayoutParams(-1, 0));

        LinearLayout header = Ui.row(this);
        Ui.pad(header, 22, 12, 20, 14);
        header.setBackgroundColor(Ui.GREEN);
        String appName = getApplicationInfo().loadLabel(getPackageManager()).toString();
        TextView name = Ui.text(this, appName, 22, Ui.WHITE, true);
        header.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView setup = Ui.button(this, page == Page.SETTINGS ? "返回" : "設定",
                Ui.LIME, 0xFF286457, 14);
        setup.setOnClickListener(v -> switchTo(page == Page.SETTINGS ? Page.QUERY : Page.SETTINGS));
        header.addView(setup, new LinearLayout.LayoutParams(-2, Ui.dp(this, 44)));
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));

        if (page != Page.SETTINGS) renderMenu();

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        body = Ui.column(this);
        Ui.pad(body, 20, 16, 20, 24);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        View bottomInset = new View(this);
        root.addView(bottomInset, new LinearLayout.LayoutParams(-1, 0));
        Ui.inset(this, root, topInset, bottomInset);

        if (page == Page.ADD) renderAdd();
        else if (page == Page.SETTINGS) renderSettings();
        else if (page == Page.STATS) renderStatistics();
        else if (page == Page.HELP) renderHelp();
        else renderDay();

        setContentView(root);
    }

    private void renderMenu() {
        LinearLayout first = Ui.row(this);
        Ui.pad(first, 16, 10, 16, 0);
        addMenu(first, "新增", Page.ADD);
        addMenu(first, "修改", Page.EDIT);
        addMenu(first, "刪除", Page.DELETE);
        root.addView(first, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout second = Ui.row(this);
        Ui.pad(second, 16, 6, 16, 0);
        addMenu(second, "查詢", Page.QUERY);
        addMenu(second, "完成", Page.COMPLETE);
        addMenu(second, "統計", Page.STATS);
        addMenu(second, "說明", Page.HELP);
        root.addView(second, new LinearLayout.LayoutParams(-1, -2));
    }

    private void addMenu(LinearLayout menu, String label, Page target) {
        boolean selected = page == target;
        TextView button = Ui.button(this, label, selected ? Ui.WHITE : Ui.GREEN,
                selected ? Ui.GREEN : Ui.SOFT, 16);
        Ui.pad(button, 4, 6, 4, 6);
        button.setSelected(selected);
        button.setOnClickListener(v -> switchTo(target));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1);
        size.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        menu.addView(button, size);
    }

    private void renderDay() {
        List<PlanStore.Row> rows = store.list(day);
        LinearLayout datePanel = Ui.column(this);
        Ui.pad(datePanel, 12, 15, 12, 12);
        datePanel.setBackground(Ui.shape(this, Ui.WHITE, 22, Ui.LINE));
        LinearLayout controls = Ui.row(this);
        addArrow(controls, true, "前一天", () -> setDay(day.minusDays(1)));
        LinearLayout dateLabels = Ui.column(this);
        dateLabels.setGravity(Gravity.CENTER);
        TextView date = Ui.text(this, day.getMonthValue() + " 月 " + day.getDayOfMonth() + " 日", 26, Ui.INK, true);
        date.setGravity(Gravity.CENTER);
        dateLabels.addView(date);
        String weekday = day.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.TAIWAN);
        TextView meta = Ui.text(this, day.getYear() + " 年  ·  " + weekday, 14, Ui.MUTED, false);
        meta.setGravity(Gravity.CENTER);
        dateLabels.addView(meta);
        Ui.pad(dateLabels, 4, 4, 4, 4);
        dateLabels.setContentDescription(day + " " + weekday + "，選擇日期");
        dateLabels.setFocusable(true);
        dateLabels.setOnClickListener(v -> chooseDate(day, this::setDay));
        controls.addView(dateLabels, new LinearLayout.LayoutParams(0, -2, 1));
        addArrow(controls, false, "後一天", () -> setDay(day.plusDays(1)));
        datePanel.addView(controls);
        Ui.gap(datePanel, 9);

        LinearLayout shortcuts = Ui.row(this);
        shortcuts.setGravity(Gravity.CENTER);
        TextView picker = Ui.button(this, "選擇日期", Ui.GREEN, Ui.SOFT, 14);
        picker.setOnClickListener(v -> chooseDate(day, this::setDay));
        shortcuts.addView(picker, new LinearLayout.LayoutParams(-2, Ui.dp(this, 44)));
        TextView today = Ui.button(this, "回今天", Ui.GREEN, Ui.CREAM, 14);
        today.setOnClickListener(v -> setDay(LocalDate.now()));
        LinearLayout.LayoutParams todaySize = new LinearLayout.LayoutParams(-2, Ui.dp(this, 44));
        todaySize.leftMargin = Ui.dp(this, 8);
        shortcuts.addView(today, todaySize);
        datePanel.addView(shortcuts);
        body.addView(datePanel);

        Runnable refreshProgress = page == Page.COMPLETE ? addCompletionSummary(day) : null;
        Ui.gap(body, 20);
        String section = page == Page.EDIT ? "選擇要修改的行程"
                : page == Page.DELETE ? "選擇要刪除的行程" : "當天行程";
        LinearLayout heading = Ui.row(this);
        heading.addView(Ui.text(this, section + "  ·  " + rows.size() + " 筆", 18, Ui.INK, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        if (page == Page.EDIT) {
            TextView add = Ui.button(this, "新增一筆", Ui.WHITE, Ui.GREEN, 14);
            add.setOnClickListener(v -> showItemForm(null, null));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, Ui.dp(this, 44));
            size.leftMargin = Ui.dp(this, 8);
            heading.addView(add, size);
        } else if (!rows.isEmpty() && (page == Page.QUERY || page == Page.COMPLETE)) {
            TextView export = Ui.button(this, "匯出文字", Ui.GREEN, Ui.SOFT, 14);
            export.setOnClickListener(v -> showExport());
            heading.addView(export, new LinearLayout.LayoutParams(-2, Ui.dp(this, 44)));
        }
        body.addView(heading);
        Ui.gap(body, 8);
        if (rows.isEmpty()) {
            LinearLayout empty = Ui.column(this);
            empty.setBackground(Ui.shape(this, Ui.WHITE, 16, Ui.LINE));
            Ui.pad(empty, 16, 16, 16, 16);
            empty.addView(Ui.text(this, "這一天還沒有行程", 17, Ui.MUTED, false));
            if (page != Page.EDIT) {
                TextView add = Ui.button(this, "新增這天的行程", Ui.GREEN, Ui.SOFT, 14);
                add.setOnClickListener(v -> switchTo(Page.ADD));
                Ui.gap(empty, 8);
                empty.addView(add, new LinearLayout.LayoutParams(-2, Ui.dp(this, 44)));
            }
            body.addView(empty);
        }
        for (PlanStore.Row row : rows) renderRow(row, refreshProgress);

        if (page == Page.QUERY && missingReminderAccess()) {
            Ui.gap(body, 18);
            TextView setup = Ui.button(this, "設定提醒權限", Ui.GREEN, Ui.SOFT, 15);
            setup.setOnClickListener(v -> switchTo(Page.SETTINGS));
            body.addView(setup, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private void addArrow(LinearLayout controls, boolean left, String description, Runnable move) {
        View arrow = Ui.navigationArrow(this, left);
        arrow.setContentDescription(description);
        arrow.setOnClickListener(v -> move.run());
        controls.addView(arrow, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
    }

    private void renderRow(PlanStore.Row row, Runnable refreshProgress) {
        body.addView(planCard(row, refreshProgress), new LinearLayout.LayoutParams(-1, -2));
        Ui.gap(body, 8);
    }

    private LinearLayout planCard(PlanStore.Row row, Runnable refreshProgress) {
        LinearLayout card = Ui.row(this);
        card.setBackground(Ui.shape(this, Ui.WHITE, 17, Ui.LINE));
        Ui.pad(card, 15, 11, 12, 11);
        if (page == Page.STATS) {
            CheckBox mark = new CheckBox(this);
            mark.setChecked(row.completed);
            mark.setButtonTintList(ColorStateList.valueOf(row.completed ? Ui.GREEN : Ui.MUTED));
            mark.setClickable(false);
            mark.setFocusable(false);
            mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            card.addView(mark, new LinearLayout.LayoutParams(Ui.dp(this, 38), -2));
            card.setContentDescription(row.item.title + "，" + (row.completed ? "已完成" : "尚未完成")
                    + "，" + row.item.range());
            card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        }
        LinearLayout details = Ui.column(this);
        if (page == Page.STATS) details.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (refreshProgress != null) {
            card.setClipChildren(false);
            card.setClipToPadding(false);
            details.setClipChildren(false);
            CheckBox completed = new CheckBox(this);
            completed.setText(row.item.title);
            completed.setTextColor(Ui.INK);
            completed.setTextSize(19);
            completed.setMinHeight(Ui.dp(this, 48));
            completed.setButtonTintList(ColorStateList.valueOf(Ui.GREEN));
            LinearLayout titleRow = Ui.row(this);
            titleRow.setGravity(Gravity.TOP);
            titleRow.setClipChildren(false);
            titleRow.addView(completed, new LinearLayout.LayoutParams(0, -2, 1));
            CompletionBadge badge = completionBadge();
            titleRow.addView(badge, new LinearLayout.LayoutParams(-2, -2));
            details.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));
            details.addView(Ui.text(this, row.item.range(), 14, Ui.GREEN, true));
            TextView status = Ui.text(this, "", 14, Ui.MUTED, false);
            details.addView(status);
            Ui.gap(details, 4);
            TextView record = Ui.button(this, "登記實際時間", Ui.GREEN, Ui.SOFT, 14);
            details.addView(record, new LinearLayout.LayoutParams(-2, Ui.dp(this, 44)));
            Consumer<PlanStore.Row> update = current -> {
                if (current == null) return;
                completed.setChecked(current.completed);
                if (!current.completed) badge.stopMotion();
                badge.setVisibility(current.completed ? View.VISIBLE : View.GONE);
                status.setText(current.actual.label());
                record.setText(current.actual.start == null && current.actual.end == null ? "登記實際時間" : "修改實際時間");
                record.setContentDescription(record.getText() + "：" + row.item.title);
            };
            update.accept(row);
            completed.setOnClickListener(v -> {
                boolean completing = completed.isChecked();
                try {
                    store.setCompleted(row.id, completing);
                } catch (IllegalArgumentException e) {
                    toast(e.getMessage());
                }
                PlanStore.Row saved = store.getRow(row.id);
                update.accept(saved);
                if (completing && saved != null && saved.completed) badge.play(root);
                refreshProgress.run();
            });
            record.setOnClickListener(v -> showCompletionForm(row.id, () -> {
                update.accept(store.getRow(row.id));
                refreshProgress.run();
            }));
        } else {
            details.addView(Ui.text(this, row.item.range(), 14, Ui.GREEN, true));
            details.addView(Ui.text(this, row.item.title, 19, Ui.INK, true));
            if ((row.completed || row.actual.start != null) && (page == Page.QUERY || page == Page.STATS)) {
                details.addView(Ui.text(this, row.actual.label(), 14, Ui.MUTED, false));
            }
        }
        card.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        if (page == Page.EDIT || page == Page.DELETE) {
            boolean edit = page == Page.EDIT;
            TextView action = Ui.button(this, edit ? "修改" : "刪除",
                    edit ? Ui.GREEN : Ui.RED, edit ? Ui.SOFT : 0xFFF9EAE6, 14);
            action.setContentDescription((edit ? "修改 " : "刪除 ") + row.item.title);
            action.setOnClickListener(v -> {
                if (edit) showItemForm(row, card);
                else deleteRow(row, card);
            });
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, Ui.dp(this, 48));
            size.leftMargin = Ui.dp(this, 8);
            card.addView(action, size);
        }
        return card;
    }

    private CompletionBadge completionBadge() {
        String name = badgeName();
        return new CompletionBadge(this, name.isEmpty() ? "你好棒！" : name + " 好棒！");
    }

    private void showCompletionForm(long id, Runnable onSaved) {
        PlanStore.Row row = store.getRow(id);
        if (row == null) return;
        LocalDateTime actualStart = row.actual.start;
        LocalDateTime actualEnd = row.actual.end;
        LocalDate startDay = actualStart != null ? actualStart.toLocalDate()
                : actualEnd != null ? actualEnd.toLocalDate() : row.item.startDay();
        LocalDate endDay = actualEnd != null ? actualEnd.toLocalDate() : startDay;
        LinearLayout form = Ui.column(this);
        Ui.pad(form, 22, 10, 22, 7);
        int dateType = InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE;
        int timeType = InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME;
        form.addView(Ui.text(this, row.item.title, 18, Ui.INK, true));
        Ui.gap(form, 10);
        EditText startDate = field("YYYY-MM-DD", dateType, startDay.toString());
        EditText startTime = field("HH:mm", timeType, clockLabel(actualStart));
        addDateTimeFields(form, "實際開始", startDate, startTime);
        EditText endDate = field("YYYY-MM-DD", dateType, endDay.toString());
        EditText endTime = field("HH:mm", timeType, clockLabel(actualEnd));
        addDateTimeFields(form, "實際結束", endDate, endTime);
        form.addView(Ui.text(this, "可只填開始，或只記結束。填了結束時間就會打勾。跨午夜時可以分別指定兩個日期。",
                14, Ui.MUTED, false));
        Ui.gap(form, 8);
        TextView error = Ui.text(this, "", 14, Ui.RED, false);
        error.setVisibility(View.GONE);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        form.addView(error);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("登記實際時間").setView(scroll)
                .setNegativeButton("取消", null).setPositiveButton("儲存", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                LocalDateTime start = PlanText.completionTime(startDate.getText().toString(), startTime.getText().toString(), false);
                LocalDateTime end = PlanText.completionTime(endDate.getText().toString(), endTime.getText().toString(), true);
                store.setActual(id, new PlanActual(start, end, false));
                dialog.dismiss();
                onSaved.run();
            } catch (IllegalArgumentException e) {
                error.setText(e.getMessage());
                error.setVisibility(View.VISIBLE);
            }
        }));
        dialog.show();
    }

    private void addDateTimeFields(LinearLayout form, String label, EditText date, EditText time) {
        form.addView(Ui.text(this, label, 16, Ui.GREEN, true));
        date.setContentDescription(label + "日期");
        time.setContentDescription(label + "時間");
        LinearLayout row = Ui.row(this);
        LinearLayout dateColumn = Ui.column(this);
        addField(dateColumn, "日期", date);
        LinearLayout.LayoutParams dateSize = new LinearLayout.LayoutParams(0, -2, 3);
        dateSize.rightMargin = Ui.dp(this, 8);
        row.addView(dateColumn, dateSize);
        LinearLayout timeColumn = Ui.column(this);
        addField(timeColumn, "時間（選填）", time);
        row.addView(timeColumn, new LinearLayout.LayoutParams(0, -2, 2));
        form.addView(row);
    }

    private static String clockLabel(LocalDateTime time) {
        return time == null ? "" : PlanText.formatTime(time.getHour() * 60 + time.getMinute());
    }

    private void showExport() {
        StringBuilder text = new StringBuilder(day.toString());
        for (PlanStore.Row row : store.list(day)) {
            text.append('\n').append(row.item.exportRange()).append(' ').append(row.item.title)
                    .append("｜").append(row.actual.exportLabel());
        }
        String report = text.toString();
        TextView preview = Ui.text(this, report, 16, Ui.INK, false);
        preview.setTextIsSelectable(true);
        Ui.pad(preview, 20, 8, 20, 8);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(preview);
        LinearLayout content = Ui.column(this);
        content.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        LinearLayout actions = Ui.row(this);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        Ui.pad(actions, 16, 8, 16, 12);
        int size = Ui.dp(this, 48);
        ImageButton close = Ui.iconButton(this, Ui.closeIcon(this), Ui.CREAM);
        close.setContentDescription("關閉");
        close.setTooltipText("關閉");
        actions.addView(close, new LinearLayout.LayoutParams(size, size));
        ImageButton copy = Ui.iconButton(this, Ui.copyIcon(this), Ui.SOFT);
        copy.setContentDescription("複製全文");
        copy.setTooltipText("複製全文");
        LinearLayout.LayoutParams copySize = new LinearLayout.LayoutParams(size, size);
        copySize.setMarginStart(Ui.dp(this, 10));
        actions.addView(copy, copySize);
        content.addView(actions, new LinearLayout.LayoutParams(-1, -2));

        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("匯出當天行程").setView(content).create();
        close.setOnClickListener(v -> dialog.dismiss());
        copy.setOnClickListener(v -> {
            ClipboardManager clipboard = getSystemService(ClipboardManager.class);
            clipboard.setPrimaryClip(ClipData.newPlainText("行程與完成時間", report));
            copy.setImageDrawable(Ui.checkIcon(this));
            copy.setContentDescription("已複製，按下可重新複製全文");
            toast("已複製");
        });
        dialog.show();
    }

    private Runnable addCompletionSummary(LocalDate selectedDay) {
        boolean today = selectedDay.equals(LocalDate.now());
        PlanProgress previous = store.progress(selectedDay.minusDays(1));
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.shape(this, Ui.GREEN, 22, 0));
        Ui.pad(card, 16, 13, 16, 15);
        LinearLayout heading = Ui.row(this);
        heading.addView(Ui.text(this, today ? "今日分數" : "當日分數", 16, Ui.LIME, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        TextView score = Ui.text(this, "", 29, Ui.WHITE, true);
        score.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        heading.addView(score);
        card.addView(heading);
        TextView counts = Ui.text(this, "", 16, Ui.WHITE, false);
        TextView comparison = Ui.text(this, "", 14, Ui.LIME, false);
        card.addView(counts);
        card.addView(comparison);
        Ui.gap(body, 12);
        body.addView(card);

        Runnable refresh = () -> {
            PlanProgress selected = store.progress(selectedDay);
            score.setText(selected.scoreLabel());
            counts.setText("總共 " + selected.total + " 項  ·  已完成 " + selected.completed + " 項");
            comparison.setText(selected.changeFrom(previous, today));
        };
        refresh.run();
        return refresh;
    }

    private void renderStatistics() {
        LocalDate today = LocalDate.now();
        ScorePeriod period = statisticsPeriod;
        LocalDate first = period.first(statisticsDay);
        LocalDate last = period.last(statisticsDay, first);
        addStatisticsControls(period.rangeLabel(first, last));

        if (period == ScorePeriod.DAY) {
            if (statisticsDay.isAfter(today)) {
                Ui.gap(body, 12);
                body.addView(statistic("當日分數", "—"));
            } else {
                addCompletionSummary(statisticsDay);
            }
            List<PlanStore.Row> rows = store.list(statisticsDay);
            Ui.gap(body, 18);
            body.addView(Ui.text(this, "當天行程  ·  " + rows.size() + " 筆", 18, Ui.INK, true));
            Ui.gap(body, 8);
            if (rows.isEmpty()) body.addView(Ui.text(this, "這一天還沒有行程", 16, Ui.MUTED, false));
            for (PlanStore.Row row : rows) renderRow(row, null);
            return;
        }

        ScoreReport report = new ScoreReport(store, period, statisticsDay, today);
        String periodTitle = report.todayIndex >= 0 && period != ScorePeriod.DECADE
                ? "本" + period.title : period.title;

        LinearLayout summaries = Ui.row(this);
        if (report.todayIndex >= 0) {
            LinearLayout.LayoutParams todaySize = new LinearLayout.LayoutParams(0, -1, 1);
            todaySize.rightMargin = Ui.dp(this, 9);
            summaries.addView(statistic("今日分數", store.progress(today).scoreLabel()), todaySize);
        }
        summaries.addView(statistic(periodTitle + "平均", PlanProgress.scoreLabel(report.average)),
                new LinearLayout.LayoutParams(0, -1, 1));
        Ui.gap(body, 12);
        body.addView(summaries, new LinearLayout.LayoutParams(-1, -2));
        Ui.gap(body, 12);

        LinearLayout chart = Ui.column(this);
        chart.setBackground(Ui.shape(this, Ui.WHITE, 20, Ui.LINE));
        Ui.pad(chart, 14, 12, 14, 10);
        LinearLayout chartHeader = Ui.row(this);
        chartHeader.addView(Ui.text(this, periodTitle + "分數走勢", 18, Ui.INK, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        String unit = period == ScorePeriod.YEAR ? "一個月" : period == ScorePeriod.DECADE ? "一年" : "一天";
        chartHeader.addView(Ui.text(this, "每格" + unit, 13, Ui.MUTED, false));
        chart.addView(chartHeader);
        chart.addView(new ScoreTrendChart(this, report),
                new LinearLayout.LayoutParams(-1, Ui.dp(this, 220)));
        body.addView(chart);
        Ui.gap(body, 18);

        body.addView(Ui.text(this, period.pointLabel + "分數", 18, Ui.INK, true));
        Ui.gap(body, 6);
        for (int i = 0; i < report.scores.size(); i++) {
            boolean current = i == report.todayIndex;
            LinearLayout line = Ui.row(this);
            line.setBackground(Ui.shape(this, current ? Ui.SOFT : Ui.WHITE, 12, 0));
            Ui.pad(line, 12, 8, 12, 8);
            String label = period.detailLabel(report.pointDate(i));
            line.addView(Ui.text(this, label, 15, Ui.INK, current),
                    new LinearLayout.LayoutParams(0, -2, 1));
            line.addView(Ui.text(this, PlanProgress.scoreLabel(report.scores.get(i)), 16, Ui.GREEN, true));
            body.addView(line);
            Ui.gap(body, 4);
        }
        body.addView(Ui.text(this, "平均分計入截至今天有行程的日期。", 13, Ui.MUTED, false));
    }

    private void addStatisticsControls(String range) {
        LinearLayout options = Ui.row(this);
        for (ScorePeriod period : ScorePeriod.values()) {
            boolean active = period == statisticsPeriod;
            TextView tab = Ui.button(this, period.tab, active ? Ui.WHITE : Ui.GREEN,
                    active ? Ui.GREEN : Ui.SOFT, 15);
            Ui.pad(tab, 3, 6, 3, 6);
            tab.setSelected(active);
            tab.setOnClickListener(v -> {
                statisticsPeriod = period;
                render();
            });
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1);
            size.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
            options.addView(tab, size);
        }
        body.addView(options);
        Ui.gap(body, 10);

        LinearLayout date = Ui.row(this);
        addArrow(date, true, "前一個統計期間",
                () -> setStatisticsDay(statisticsDay.minus(1, statisticsPeriod.navigation)));
        TextView selected = Ui.button(this, range, Ui.INK, Ui.WHITE, 16);
        selected.setContentDescription(range + "，選擇統計日期");
        selected.setOnClickListener(v -> chooseDate(statisticsDay, this::setStatisticsDay));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -2, 1);
        size.setMargins(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
        date.addView(selected, size);
        addArrow(date, false, "後一個統計期間",
                () -> setStatisticsDay(statisticsDay.plus(1, statisticsPeriod.navigation)));
        body.addView(date);
        if (!statisticsDay.equals(LocalDate.now())) {
            TextView reset = Ui.button(this, "回今天", Ui.GREEN, Ui.CREAM, 14);
            reset.setOnClickListener(v -> setStatisticsDay(LocalDate.now()));
            LinearLayout.LayoutParams resetSize = new LinearLayout.LayoutParams(-2, Ui.dp(this, 44));
            resetSize.gravity = Gravity.CENTER_HORIZONTAL;
            body.addView(reset, resetSize);
        }
    }

    private void setStatisticsDay(LocalDate date) {
        if (date.getYear() < 1 || date.getYear() > 9999) return;
        statisticsDay = date;
        render();
    }

    private View statistic(String label, String value) {
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.shape(this, Ui.SOFT, 17, 0));
        Ui.pad(card, 13, 9, 13, 11);
        card.addView(Ui.text(this, label, 15, Ui.GREEN, true));
        card.addView(Ui.text(this, value, 25, Ui.INK, true));
        return card;
    }

    private void renderHelp() {
        body.addView(Ui.text(this, "操作說明", 27, Ui.INK, true));
        Ui.gap(body, 10);
        addHelpSection("新增行程",
                "點「新增」後，可以用「複製範例」和「貼上」帶入格式，再修改自己的日期和事項。",
                "第一行輸入日期，接著依時間順序每行寫一筆。可寫「09:00-10:00 開會」，也可只寫「14:30 買菜」。",
                "可在事項後寫「09:05-10:10完成」，或寫「｜完成 09:05–10:10」來明確標記實際時段。冒號或分號、全形或半形都可以。",
                "例如「23:30-00:00 喝牛奶」後接「03:30 睡覺」，兩筆會在同一頁，睡覺會在隔天 03:30 提醒。",
                "也可以輸入「隔天 03:30 睡覺」，或在要分開的行程前另寫日期。");
        addHelpSection("查詢日期",
                "點「查詢」查看當天行程。用 ← 和 → 切換前後一天，點「選擇日期」可直接跳到指定日期，點「回今天」返回。");
        addHelpSection("修改或刪除",
                "點「修改」，選日期和行程，修改後點「儲存」。同一頁的「新增一筆」可補加行程。",
                "新增一筆時預填 09:00 到 10:00。可修改，或清空結束時間，只留單一時間。行程是隔天才開始時可勾選「隔天開始」。",
                "點「刪除」，選日期和行程，再確認刪除。確認後會看到卡片動畫。");
        addHelpSection("完成時間與文字匯出",
                "打勾會記下目前的結束時間。若是時段任務，上面一筆的結束時間會帶入實際開始；第一筆或上一筆尚無結束時間時可手動補填。",
                "點「登記實際時間」或「修改實際時間」可分別編輯開始與結束。取消勾選會清除結束時間和自動帶入的開始，手動填寫的開始會保留。",
                "打勾時會在卡片右上角顯示徽章。到「設定」的「完成徽章」，可以選樣式、動畫和姓名，也可以試播。",
                "在「查詢」或「完成」選日期，點「匯出文字」再點複製圖示。出現勾號和「已複製」後，就能貼到其他 App 或貼回「新增」。",
                "分數是已完成數除以當日總數，再乘以 100。例如 4 項完成 3 項是 75 分。前一天有分數時也會顯示差距。");
        addHelpSection("查看統計",
                "「日」會列出分數及當天所有行程，勾號代表已完成。要更改勾選時，請到「完成」。",
                "「週」和「月」的圖表每格一天，「年」每格一個月，「十年」每格一年。用箭頭切換期間，或點日期跳到指定期間。",
                "平均分計入截至今天有行程的日期。");
        addHelpSection("設定提醒",
                "點右上方「設定」，允許通知。如果要在鎖屏或使用其他 App 時跳出大字提醒，開啟對應權限。「鬧鐘和提醒」出現時也請開啟。",
                "行程開始、1 分鐘後及 2 分鐘後各提醒一次。點「關閉這次提醒」可收起這一次，後續仍會照常提醒。",
                "提醒聲和震動可各自開關。提醒聲使用手機的鬧鐘音量，可以選擇音色再按「試聽」。");
    }

    private void addHelpSection(String title, String... paragraphs) {
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.shape(this, Ui.WHITE, 17, Ui.LINE));
        Ui.pad(card, 14, 12, 14, 14);
        card.addView(Ui.text(this, title, 18, Ui.GREEN, true));
        for (String paragraph : paragraphs) {
            Ui.gap(card, 5);
            TextView copy = Ui.text(this, paragraph, 15, Ui.INK, false);
            copy.setLineSpacing(Ui.dp(this, 2), 1);
            card.addView(copy);
        }
        body.addView(card);
        Ui.gap(body, 8);
    }

    private void setDay(LocalDate next) {
        if (next.getYear() < 1 || next.getYear() > 9999) return;
        day = next;
        render();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (cardMotion != null) return true;
        boolean browsing = page == Page.QUERY || page == Page.EDIT || page == Page.DELETE || page == Page.COMPLETE;
        int bodyTop = 0;
        if (browsing && body != null) {
            int[] location = new int[2];
            body.getLocationOnScreen(location);
            bodyTop = location[1];
        }
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = event.getRawX();
            downY = event.getRawY();
        } else if (browsing && event.getActionMasked() == MotionEvent.ACTION_UP
                && downY > bodyTop && downX >= Ui.dp(this, 20)
                && downX <= root.getWidth() - Ui.dp(this, 20)) {
            float dx = event.getRawX() - downX;
            float dy = event.getRawY() - downY;
            if (Math.abs(dx) > Ui.dp(this, 76) && Math.abs(dx) > Math.abs(dy) * 1.6f) {
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                setDay(day.plusDays(dx < 0 ? 1 : -1));
                return true;
            }
        }
        return super.dispatchTouchEvent(event);
    }

    private void renderAdd() {
        body.addView(Ui.text(this, "新增行程", 26, Ui.INK, true));
        body.addView(Ui.text(this, "第一行放日期，下面依時間順序寫行程。可寫單一時間或時段。", 15, Ui.MUTED, false));
        Ui.gap(body, 12);

        LinearLayout format = Ui.column(this);
        format.setBackground(Ui.shape(this, Ui.SOFT, 16, 0));
        Ui.pad(format, 14, 6, 14, 10);
        LinearLayout formatHeader = Ui.row(this);
        formatHeader.addView(Ui.text(this, "輸入範例", 14, Ui.GREEN, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        String example = addDay + "\n09:00-10:00 開會 09:05-10:10完成\n14:30 買菜";
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        TextView copy = Ui.button(this, "複製範例", Ui.GREEN, Ui.CREAM, 14);
        copy.setOnClickListener(v -> {
            clipboard.setPrimaryClip(ClipData.newPlainText("行程範例", example));
            if (Build.VERSION.SDK_INT < 33) toast("已複製範例");
        });
        formatHeader.addView(copy, new LinearLayout.LayoutParams(-2, Ui.dp(this, 44)));
        format.addView(formatHeader);
        TextView exampleText = Ui.text(this, example, 16, Ui.INK, false);
        exampleText.setTextIsSelectable(true);
        format.addView(exampleText, new LinearLayout.LayoutParams(-1, -2));
        body.addView(format);
        Ui.gap(body, 8);
        LinearLayout editorTools = Ui.row(this);
        TextView pick = Ui.button(this, "選擇並填入日期", Ui.GREEN, Ui.CREAM, 14);
        pick.setOnClickListener(v -> chooseDate(addDay, chosen -> {
            addDay = chosen;
            String value = draft.getText().toString();
            int newline = value.indexOf('\n');
            String first = newline < 0 ? value : value.substring(0, newline);
            try {
                PlanText.parseDate(first);
                draftText = chosen + "\n" + (newline < 0 ? "" : value.substring(newline + 1));
            } catch (IllegalArgumentException e) {
                draftText = chosen + "\n" + value;
            }
            render();
        }));
        editorTools.addView(pick, new LinearLayout.LayoutParams(-2, Ui.dp(this, 44)));
        TextView paste = Ui.button(this, "貼上", Ui.GREEN, Ui.SOFT, 14);
        paste.setOnClickListener(v -> {
            if (!clipboard.hasPrimaryClip()) {
                toast("剪貼簿沒有可貼上的內容");
                return;
            }
            draft.requestFocus();
            draft.onTextContextMenuItem(android.R.id.pasteAsPlainText);
        });
        LinearLayout.LayoutParams pasteSize = new LinearLayout.LayoutParams(-2, Ui.dp(this, 44));
        pasteSize.leftMargin = Ui.dp(this, 8);
        editorTools.addView(paste, pasteSize);
        body.addView(editorTools);
        draft = field("在這裡輸入行程", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, draftText);
        draft.setGravity(Gravity.TOP | Gravity.START);
        draft.setMinLines(6);
        body.addView(draft, new LinearLayout.LayoutParams(-1, -2));

        TextView error = Ui.text(this, "", 14, Ui.RED, false);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        error.setVisibility(View.GONE);
        body.addView(error);
        Ui.gap(body, 13);
        TextView save = Ui.button(this, "儲存行程", Ui.WHITE, Ui.GREEN, 16);
        save.setOnClickListener(v -> {
            List<PlanText.Item> plans;
            try {
                plans = PlanText.parse(draft.getText().toString());
            } catch (IllegalArgumentException e) {
                error.setText(e.getMessage());
                error.setVisibility(View.VISIBLE);
                error.announceForAccessibility(e.getMessage());
                return;
            }
            store.add(plans, System.currentTimeMillis());
            Reminders.schedule(this);
            day = plans.get(0).day;
            draftText = "";
            openPage(Page.QUERY);
            long completed = plans.stream().filter(item -> item.actual != null && item.actual.completed).count();
            toast("已儲存 " + plans.size() + " 筆行程" + (completed == 0 ? "" : "，其中 " + completed + " 筆已完成"));
        });
        body.addView(save, new LinearLayout.LayoutParams(-1, Ui.dp(this, 52)));
    }

    private void showItemForm(PlanStore.Row row, View card) {
        boolean adding = row == null;
        LinearLayout form = Ui.column(this);
        Ui.pad(form, 22, 10, 22, 7);
        EditText date = field("YYYY-MM-DD", InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE,
                (adding ? day : row.item.day).toString());
        addField(form, "日期", date);
        EditText start = field("時:分", InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME,
                adding ? "09:00" : PlanText.formatTime(row.item.start));
        EditText end = field("可留空", InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME,
                adding ? "10:00" : row.item.hasEnd() ? PlanText.formatTime(row.item.end) : "");
        LinearLayout times = Ui.row(this);
        LinearLayout left = Ui.column(this);
        addField(left, "開始時間", start);
        LinearLayout right = Ui.column(this);
        addField(right, "結束時間（選填）", end);
        LinearLayout.LayoutParams leftSize = new LinearLayout.LayoutParams(0, -2, 1);
        leftSize.rightMargin = Ui.dp(this, 8);
        times.addView(left, leftSize);
        times.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        form.addView(times);
        CheckBox startsNextDay = new CheckBox(this);
        startsNextDay.setText("隔天開始（仍顯示在這一天）");
        startsNextDay.setChecked(!adding && row.item.startsNextDay);
        startsNextDay.setMinHeight(Ui.dp(this, 44));
        form.addView(startsNextDay);
        Ui.gap(form, 8);
        EditText title = field("要做的事", InputType.TYPE_CLASS_TEXT, adding ? "" : row.item.title);
        title.setImeOptions(EditorInfo.IME_ACTION_DONE);
        addField(form, "事項", title);
        TextView error = Ui.text(this, "", 14, Ui.RED, false);
        error.setVisibility(View.GONE);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        form.addView(error);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(adding ? "新增一筆行程" : "修改一筆行程").setView(scroll)
                .setNegativeButton("取消", null).setPositiveButton("儲存", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            PlanText.Item updated;
            try {
                updated = PlanText.item(PlanText.parseDate(date.getText().toString()),
                        start.getText().toString(), end.getText().toString(), title.getText().toString(),
                        startsNextDay.isChecked());
            } catch (IllegalArgumentException e) {
                error.setText(e.getMessage());
                error.setVisibility(View.VISIBLE);
                return;
            }
            long now = System.currentTimeMillis();
            if (adding) {
                store.add(Collections.singletonList(updated), now);
            } else {
                store.edit(row.id, updated, now);
                if (!row.item.sameStart(updated)) {
                    Reminders.clearNotification(this, row.id);
                }
                Reminders.refreshScreens(this);
            }
            Reminders.schedule(this);
            dialog.dismiss();
            if (adding) {
                setDay(updated.day);
                toast("已新增行程");
            } else {
                PlanStore.Row saved = store.getRow(row.id);
                if (saved != null) animateCard(card, planCard(saved, null), () -> setDay(updated.day));
                else setDay(updated.day);
                toast("已修改行程");
            }
        }));
        title.setOnEditorActionListener((view, actionId, event) -> {
            boolean enter = event != null && (event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    || event.getKeyCode() == KeyEvent.KEYCODE_NUMPAD_ENTER);
            if (actionId != EditorInfo.IME_ACTION_DONE && !enter) return false;
            if ((event == null || event.getAction() == KeyEvent.ACTION_UP) && dialog.isShowing()) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            }
            return true;
        });
        dialog.show();
    }

    private void deleteRow(PlanStore.Row row, View card) {
        new AlertDialog.Builder(this).setTitle("刪除這筆行程？")
                .setMessage(row.item.day + "\n" + row.item.range() + "\n" + row.item.title)
                .setNegativeButton("取消", null)
                .setPositiveButton("刪除", (d, w) -> {
                    store.delete(row.id);
                    Reminders.clearNotification(this, row.id);
                    Reminders.refreshScreens(this);
                    Reminders.schedule(this);
                    d.dismiss();
                    animateCard(card, null, this::render);
                    toast("已刪除行程");
                }).show();
    }

    private void animateCard(View card, View replacement, Runnable after) {
        PlanCardMotion motion = PlanCardMotion.create(root, card, replacement, () -> {
            cardMotion = null;
            after.run();
        });
        if (motion == null) {
            after.run();
        } else {
            cardMotion = motion;
            motion.start();
        }
    }

    private void chooseDate(LocalDate initial, Consumer<LocalDate> onChosen) {
        EditText entry = field("YYYY-MM-DD", InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE,
                initial.toString());
        LinearLayout form = Ui.column(this);
        Ui.pad(form, 22, 9, 22, 7);
        addField(form, "輸入日期（年-月-日）", entry);
        form.setFocusableInTouchMode(true);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("選擇日期").setView(form)
                .setNegativeButton("取消", null).setNeutralButton("開啟日曆", null)
                .setPositiveButton("確定", null).create();
        dialog.setOnShowListener(d -> {
            form.requestFocus();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                try {
                    LocalDate selected = PlanText.parseDate(entry.getText().toString());
                    keyboardOff(entry);
                    dialog.dismiss();
                    onChosen.accept(selected);
                } catch (IllegalArgumentException e) {
                    entry.setError(e.getMessage());
                }
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                keyboardOff(entry);
                LocalDate anchor = initial.getYear() >= 1900 && initial.getYear() <= 2100 ? initial : LocalDate.now();
                new DatePickerDialog(this, (view, y, m, date) -> {
                    dialog.dismiss();
                    onChosen.accept(LocalDate.of(y, m + 1, date));
                }, anchor.getYear(), anchor.getMonthValue() - 1, anchor.getDayOfMonth()).show();
            });
        });
        dialog.show();
    }

    private void renderSettings() {
        body.addView(Ui.text(this, "提醒設定", 27, Ui.INK, true));
        Ui.gap(body, 10);
        LinearLayout prefs = Ui.column(this);
        prefs.setBackground(Ui.shape(this, Ui.WHITE, 18, Ui.LINE));
        Ui.pad(prefs, 15, 10, 15, 12);
        Switch sound = new Switch(this);
        sound.setText("播放提醒聲");
        sound.setTextSize(17);
        sound.setTextColor(Ui.INK);
        sound.setMinHeight(Ui.dp(this, 48));
        sound.setChecked(Reminders.soundEnabled(this));
        sound.setOnCheckedChangeListener((button, on) -> {
            Reminders.setSoundEnabled(this, on);
            Reminders.refreshScreens(this);
        });
        prefs.addView(sound);
        prefs.addView(Ui.text(this, "使用手機的鬧鐘音量。在這個畫面按音量鍵可以調整。", 14, Ui.MUTED, false));
        Ui.gap(prefs, 6);
        TextView chooseSound = Ui.button(this, "音色：" + Reminders.tone(this).label, Ui.GREEN, Ui.SOFT, 14);
        chooseSound.setOnClickListener(v -> {
            Reminders.Tone[] choices = Reminders.Tone.values();
            String[] labels = new String[choices.length];
            for (int i = 0; i < choices.length; i++) labels[i] = choices[i].label;
            new AlertDialog.Builder(this).setTitle("選擇提醒聲")
                    .setSingleChoiceItems(labels, Reminders.tone(this).ordinal(), (dialog, index) -> {
                        Reminders.setTone(this, choices[index]);
                        chooseSound.setText("音色：" + choices[index].label);
                        dialog.dismiss();
                    }).setNegativeButton("取消", null).show();
        });
        prefs.addView(chooseSound, new LinearLayout.LayoutParams(-1, Ui.dp(this, 44)));
        Ui.gap(prefs, 6);
        TextView preview = Ui.button(this, "試聽", Ui.GREEN, Ui.SOFT, 14);
        preview.setOnClickListener(v -> {
            AudioManager audio = getSystemService(AudioManager.class);
            if (audio.getStreamVolume(AudioManager.STREAM_ALARM) == 0) {
                toast("鬧鐘音量目前是 0，請調高後再試聽");
            } else if (!ReminderService.start(this, true)) {
                toast("暫時無法試聽提醒聲");
            }
        });
        prefs.addView(preview, new LinearLayout.LayoutParams(-2, Ui.dp(this, 44)));
        Ui.gap(prefs, 8);
        Switch vibration = new Switch(this);
        vibration.setText("提醒時震動");
        vibration.setTextSize(17);
        vibration.setTextColor(Ui.INK);
        vibration.setMinHeight(Ui.dp(this, 48));
        vibration.setChecked(Reminders.vibrationEnabled(this));
        vibration.setOnCheckedChangeListener((button, on) -> Reminders.setVibrationEnabled(this, on));
        prefs.addView(vibration);
        TextView tryVibration = Ui.button(this, "試震動", Ui.GREEN, Ui.SOFT, 14);
        tryVibration.setOnClickListener(v -> {
            if (!Reminders.vibrate(this)) toast("暫時無法震動，請確認裝置是否支援");
        });
        prefs.addView(tryVibration, new LinearLayout.LayoutParams(-2, Ui.dp(this, 44)));
        body.addView(prefs);
        Ui.gap(body, 18);

        renderBadgeSettings();
        Ui.gap(body, 18);

        body.addView(Ui.text(this, "Android 權限", 18, Ui.INK, true));
        Ui.gap(body, 8);
        permission("通知", "允許顯示提醒通知。", notificationsOn(), () -> {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    && !getPreferences(MODE_PRIVATE).getBoolean("asked", false)) {
                getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply();
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            } else {
                launchSetting(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            }
        });
        if (Build.VERSION.SDK_INT >= 31 && (Build.VERSION.SDK_INT < 33 || !Reminders.canScheduleExactly(this))) {
            permission("鬧鐘和提醒", "開始時提醒，之後每隔 1 分鐘再提醒一次，共 3 次。",
                    Reminders.canScheduleExactly(this),
                    () -> launchSetting(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri())));
        }
        if (Build.VERSION.SDK_INT >= 34) {
            permission("鎖屏全螢幕", "鎖定或螢幕關閉時，允許全螢幕提醒。",
                    Reminders.canUseLockScreen(this),
                    () -> launchSetting(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri())));
        }
        permission("顯示在其他應用程式上層", "使用其他 App 時，允許跳出大字提醒。",
                Settings.canDrawOverlays(this),
                () -> launchSetting(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri())));
    }

    private void renderBadgeSettings() {
        LinearLayout panel = Ui.column(this);
        panel.setBackground(Ui.shape(this, Ui.WHITE, 18, Ui.LINE));
        Ui.pad(panel, 15, 10, 15, 12);
        panel.addView(Ui.text(this, "完成徽章", 18, Ui.INK, true));
        FrameLayout preview = new FrameLayout(this);
        preview.setMinimumHeight(Ui.dp(this, 126));
        panel.addView(preview, new LinearLayout.LayoutParams(-1, -2));

        TextView style = Ui.button(this, "", Ui.GREEN, Ui.SOFT, 14);
        TextView animation = Ui.button(this, "", Ui.GREEN, Ui.SOFT, 14);
        Runnable refresh = () -> {
            style.setText("徽章樣式：" + CompletionBadge.selectedStyle(this).label);
            animation.setText("徽章動畫：" + CompletionBadge.selectedAnimation(this).label);
            preview.removeAllViews();
            preview.addView(completionBadge(), new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        };
        refresh.run();

        style.setOnClickListener(v -> {
            CompletionBadge.Style[] choices = CompletionBadge.Style.values();
            String[] labels = new String[choices.length];
            for (int i = 0; i < choices.length; i++) labels[i] = choices[i].label;
            new AlertDialog.Builder(this).setTitle("選擇徽章樣式")
                    .setSingleChoiceItems(labels, CompletionBadge.selectedStyle(this).ordinal(), (dialog, index) -> {
                        CompletionBadge.saveStyle(this, choices[index]);
                        refresh.run();
                        dialog.dismiss();
                    }).setNegativeButton("取消", null).show();
        });
        animation.setOnClickListener(v -> {
            CompletionBadge.Animation[] choices = CompletionBadge.Animation.values();
            String[] labels = new String[choices.length];
            for (int i = 0; i < choices.length; i++) labels[i] = choices[i].label;
            new AlertDialog.Builder(this).setTitle("選擇徽章動畫")
                    .setSingleChoiceItems(labels, CompletionBadge.selectedAnimation(this).ordinal(), (dialog, index) -> {
                        CompletionBadge.saveAnimation(this, choices[index]);
                        refresh.run();
                        dialog.dismiss();
                    }).setNegativeButton("取消", null).show();
        });
        panel.addView(style, new LinearLayout.LayoutParams(-1, Ui.dp(this, 44)));
        Ui.gap(panel, 7);
        panel.addView(animation, new LinearLayout.LayoutParams(-1, Ui.dp(this, 44)));
        Ui.gap(panel, 7);

        LinearLayout actions = Ui.row(this);
        TextView editName = Ui.button(this, "設定徽章姓名", Ui.GREEN, Ui.CREAM, 14);
        editName.setOnClickListener(v -> editBadgeName(refresh));
        actions.addView(editName, new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1));
        TextView tryAnimation = Ui.button(this, "試播動畫", Ui.GREEN, Ui.SOFT, 14);
        tryAnimation.setOnClickListener(v -> {
            preview.requestRectangleOnScreen(new Rect(0, 0, preview.getWidth(), preview.getHeight()), true);
            ((CompletionBadge) preview.getChildAt(0)).play(root);
        });
        LinearLayout.LayoutParams previewSize = new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1);
        previewSize.setMarginStart(Ui.dp(this, 8));
        actions.addView(tryAnimation, previewSize);
        panel.addView(actions);
        body.addView(panel);
    }

    private String badgeName() {
        return getSharedPreferences("settings", MODE_PRIVATE).getString("badge_name", "");
    }

    private void editBadgeName(Runnable afterSave) {
        LinearLayout form = Ui.column(this);
        Ui.pad(form, 22, 10, 22, 7);
        EditText name = field("留空時顯示「你好棒！」", InputType.TYPE_CLASS_TEXT, badgeName());
        name.setSingleLine(true);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(20)});
        addField(form, "姓名", name);
        new AlertDialog.Builder(this).setTitle("設定徽章姓名").setView(form)
                .setNegativeButton("取消", null).setPositiveButton("儲存", (d, w) -> {
                    getSharedPreferences("settings", MODE_PRIVATE).edit()
                            .putString("badge_name", PlanText.trimSpacing(name.getText().toString())).apply();
                    afterSave.run();
                }).show();
    }

    private void permission(String title, String description, boolean on, Runnable action) {
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.shape(this, Ui.WHITE, 16, Ui.LINE));
        Ui.pad(card, 15, 10, 15, 10);
        card.addView(Ui.text(this, title, 17, Ui.INK, true));
        card.addView(Ui.text(this, description, 14, Ui.MUTED, false));
        Ui.gap(card, 6);
        TextView button = Ui.button(this, on ? "已允許 · 管理" : "啟用", Ui.GREEN, Ui.SOFT, 14);
        button.setContentDescription((on ? "管理" : "啟用") + title);
        button.setOnClickListener(v -> action.run());
        card.addView(button, new LinearLayout.LayoutParams(-2, Ui.dp(this, 44)));
        body.addView(card);
        Ui.gap(body, 8);
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == 1 && page == Page.SETTINGS) render();
    }

    private boolean notificationsOn() {
        return getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    private boolean missingReminderAccess() {
        return !notificationsOn() || !Reminders.canScheduleExactly(this)
                || !Reminders.canUseLockScreen(this) || !Settings.canDrawOverlays(this);
    }

    private Uri packageUri() {
        return Uri.parse("package:" + getPackageName());
    }

    private void launchSetting(Intent intent) {
        try {
            startActivity(intent);
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            toast("這台裝置沒有提供這個設定畫面。");
        }
    }

    private EditText field(String hint, int type, String value) {
        EditText field = new EditText(this);
        if ((type & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_DATETIME) {
            field.setInputType(InputType.TYPE_CLASS_TEXT);
            field.setRawInputType(type);
        } else {
            field.setInputType(type);
        }
        field.setTextSize(17);
        field.setTextColor(Ui.INK);
        field.setHintTextColor(Ui.MUTED);
        field.setBackground(Ui.shape(this, Ui.WHITE, 12, Ui.LINE));
        Ui.pad(field, 12, 10, 12, 10);
        field.setMinHeight(Ui.dp(this, 48));
        field.setHint(hint);
        field.setText(value);
        return field;
    }

    private void addField(LinearLayout parent, String label, EditText field) {
        TextView text = Ui.text(this, label, 14, Ui.MUTED, true);
        field.setId(View.generateViewId());
        text.setLabelFor(field.getId());
        parent.addView(text);
        parent.addView(field, new LinearLayout.LayoutParams(-1, -2));
        Ui.gap(parent, 8);
    }

    private void keyboardOff(View view) {
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
