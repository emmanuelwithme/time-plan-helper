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
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.graphics.drawable.ShapeDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.TextStyle;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    private enum Page { AGENDA, ADD, STATS, HELP, SETTINGS }

    private enum AgendaFilter {
        ALL("全部"), PENDING("待辦"), DONE("已完成");

        final String label;

        AgendaFilter(String label) { this.label = label; }

        boolean includes(PlanStore.Row row) {
            return this == ALL || row.completed == (this == DONE);
        }
    }

    static boolean visible;
    private Page page = Page.AGENDA;
    private boolean navigationExpanded;
    private boolean touchAboveNavigation;
    private float touchDownX;
    private float touchDownY;
    private int touchSlop;
    private AgendaFilter agendaFilter = AgendaFilter.ALL;
    private LocalDate day = LocalDate.now();
    private LocalDate addDay = day;
    private LocalDate statisticsDay = day;
    private ScorePeriod statisticsPeriod = ScorePeriod.WEEK;
    private PlanStore store;
    private FrameLayout animationStage;
    private LinearLayout root;
    private LinearLayout body;
    private LinearLayout navigation;
    private EditText draft;
    private PlanCardMotion cardMotion;
    private Runnable pendingEditRefresh;
    private String draftText = "";
    private ScrollView screenScroll;
    private SwipePlanRow openSwipe;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        store = PlanStore.get(this);
        SharedPreferences saved = getSharedPreferences("agenda_draft", MODE_PRIVATE);
        draftText = saved.getString("text", "");
        addDay = LocalDate.parse(saved.getString("date", day.toString()));
        if (state != null) {
            try {
                page = Page.valueOf(state.getString("page", "AGENDA"));
            } catch (IllegalArgumentException ignored) {
                page = Page.AGENDA;
            }
            agendaFilter = AgendaFilter.valueOf(state.getString("agendaFilter", AgendaFilter.ALL.name()));
            navigationExpanded = state.getBoolean("navigationExpanded");
            day = LocalDate.parse(state.getString("day", day.toString()));
            addDay = LocalDate.parse(state.getString("addDay", day.toString()));
            statisticsDay = LocalDate.parse(state.getString("statisticsDay", statisticsDay.toString()));
            statisticsPeriod = ScorePeriod.valueOf(state.getString("statisticsPeriod", statisticsPeriod.name()));
            draftText = state.getString("draft", draftText);
        }
        if (state == null) selectNotificationDate(getIntent());
        Reminders.channels(this);
        render();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (selectNotificationDate(intent)) {
            captureDraft();
            openPage(Page.AGENDA);
        }
    }

    private boolean selectNotificationDate(Intent intent) {
        String date = intent == null ? null : intent.getStringExtra(CurrentTaskNotifications.OPEN_DAY);
        if (date == null) return false;
        try {
            day = PlanText.parseDate(date);
            page = Page.AGENDA;
            agendaFilter = AgendaFilter.ALL;
            return true;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    @Override public void onStart() {
        super.onStart();
        visible = true;
    }

    @Override public void onResume() {
        super.onResume();
        CountdownNotifications.refresh(this);
        Reminders.schedule(this);
        if (pendingEditRefresh == null && cardMotion == null
                && (page == Page.SETTINGS || page == Page.AGENDA || page == Page.STATS)) renderKeepingScroll();
    }

    @Override public void onStop() {
        visible = false;
        captureDraft();
        if (pendingEditRefresh != null) pendingEditRefresh.run();
        if (cardMotion != null) cardMotion.finish();
        super.onStop();
    }

    @Override public void onSaveInstanceState(Bundle out) {
        captureDraft();
        out.putString("page", page.name());
        out.putString("agendaFilter", agendaFilter.name());
        out.putBoolean("navigationExpanded", navigationExpanded);
        out.putString("day", day.toString());
        out.putString("addDay", addDay.toString());
        out.putString("statisticsDay", statisticsDay.toString());
        out.putString("statisticsPeriod", statisticsPeriod.name());
        super.onSaveInstanceState(out);
    }

    @Override public void onBackPressed() {
        if (pendingEditRefresh != null) {
            pendingEditRefresh.run();
            return;
        }
        if (cardMotion != null) {
            cardMotion.finish();
            return;
        }
        if (openSwipe != null && openSwipe.isRevealed()) closeSwipe(true);
        else if (page == Page.AGENDA) super.onBackPressed();
        else switchTo(page == Page.HELP ? Page.SETTINGS : Page.AGENDA);
    }

    private void captureDraft() {
        if (draft == null) return;
        draftText = draft.getText().toString();
        saveDraft();
    }

    private void saveDraft() {
        getSharedPreferences("agenda_draft", MODE_PRIVATE).edit()
                .putString("text", draftText).putString("date", addDay.toString()).apply();
    }

    private void switchTo(Page next) {
        if (next == page || cardMotion != null || pendingEditRefresh != null) return;
        captureDraft();
        openPage(next);
    }

    private void openPage(Page next) {
        if (draft != null) keyboardOff(draft);
        if (next == Page.ADD && draftText.isEmpty()) addDay = day;
        page = next;
        render();
    }

    private void render() {
        draft = null;
        openSwipe = null;
        navigation = null;
        setVolumeControlStream(page == Page.SETTINGS ? AudioManager.STREAM_ALARM
                : AudioManager.USE_DEFAULT_STREAM_TYPE);
        root = Ui.column(this);
        root.setBackgroundColor(Ui.CREAM);
        root.setFocusableInTouchMode(true);
        View topInset = new View(this);
        topInset.setBackgroundColor(Ui.GREEN);
        root.addView(topInset, new LinearLayout.LayoutParams(-1, 0));

        LinearLayout header = Ui.row(this);
        header.setBackgroundColor(Ui.WHITE);
        Ui.pad(header, 16, 2, 16, 2);
        if (page == Page.ADD || page == Page.HELP) {
            ImageButton back = Ui.navigationArrow(this, true);
            back.setContentDescription("返回");
            back.setOnClickListener(v -> switchTo(page == Page.HELP ? Page.SETTINGS : Page.AGENDA));
            header.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 40)));
            TextView title = Ui.text(this, page == Page.ADD ? "貼上行程" : "操作說明", 18, Ui.INK, true);
            Ui.pad(title, 12, 0, 0, 0);
            header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        } else {
            String name = getApplicationInfo().loadLabel(getPackageManager()).toString();
            String title = page == Page.AGENDA ? name : page == Page.STATS ? "統計" : "設定";
            TextView heading = Ui.text(this, title, 18, Ui.INK, true);
            heading.setMinHeight(Ui.dp(this, 34));
            heading.setGravity(Gravity.CENTER_VERTICAL);
            header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
            if (page == Page.SETTINGS) {
                TextView help = Ui.button(this, "說明", Ui.GREEN, Ui.SOFT, 13);
                help.setOnClickListener(v -> switchTo(Page.HELP));
                header.addView(help, new LinearLayout.LayoutParams(-2, Ui.dp(this, 40)));
            }
        }
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));
        divider(root);

        screenScroll = new ScrollView(this);
        screenScroll.setFillViewport(true);
        screenScroll.setClipToPadding(false);
        body = Ui.column(this);
        Ui.pad(body, 16, 10, 16, page == Page.AGENDA ? 80 : 18);
        screenScroll.addView(body, new ScrollView.LayoutParams(contentWidth(), -2, Gravity.CENTER_HORIZONTAL));
        FrameLayout viewport = new FrameLayout(this);
        viewport.addView(screenScroll, new FrameLayout.LayoutParams(-1, -1));
        if (page == Page.AGENDA) addAgendaButton(viewport);
        root.addView(viewport, new LinearLayout.LayoutParams(-1, 0, 1));

        if (page == Page.ADD) {
            renderAdd();
        } else if (page == Page.HELP) {
            renderHelp();
        } else {
            if (page == Page.STATS) renderStatistics();
            else if (page == Page.SETTINGS) renderSettings();
            else renderAgenda();
            renderNavigation();
        }

        View bottomInset = new View(this);
        bottomInset.setBackgroundColor(Ui.WHITE);
        root.addView(bottomInset, new LinearLayout.LayoutParams(-1, 0));
        Ui.inset(this, root, topInset, bottomInset);
        animationStage = new FrameLayout(this);
        animationStage.addView(root, new FrameLayout.LayoutParams(-1, -1));
        setContentView(animationStage);
    }

    private void renderKeepingScroll() {
        int offset = screenScroll == null ? 0 : screenScroll.getScrollY();
        render();
        ScrollView next = screenScroll;
        if (offset > 0) next.post(() -> next.scrollTo(0, offset));
    }

    private void divider(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(Ui.LINE);
        parent.addView(line, new LinearLayout.LayoutParams(-1, Ui.dp(this, 1)));
    }

    private int contentWidth() {
        return getResources().getConfiguration().screenWidthDp > 720 ? Ui.dp(this, 680) : -1;
    }

    private void renderNavigation() {
        divider(root);
        navigation = Ui.row(this);
        Ui.pad(navigation, 8, 0, 8, 0);
        FrameLayout container = new FrameLayout(this);
        container.setBackgroundColor(Ui.WHITE);
        int width = getResources().getConfiguration().screenWidthDp > 360 ? Ui.dp(this, 360) : -1;
        container.addView(navigation, new FrameLayout.LayoutParams(width, -2, Gravity.CENTER_HORIZONTAL));
        root.addView(container, new LinearLayout.LayoutParams(-1, -2));
        updateNavigation();
    }

    private void updateNavigation() {
        if (navigation == null) return;
        navigation.removeAllViews();
        navigationTab("行程", Page.AGENDA, Ui.agendaIcon(this));
        navigationTab("統計", Page.STATS, Ui.statisticsIcon(this));
        navigationTab("設定", Page.SETTINGS, Ui.settingsIcon(this));
    }

    private void navigationTab(String label, Page destination, ShapeDrawable icon) {
        boolean active = page == destination;
        boolean expanded = active && navigationExpanded;
        int iconSize = Ui.dp(this, 20);
        icon.setIntrinsicWidth(iconSize);
        icon.setIntrinsicHeight(iconSize);
        View tab;
        if (expanded) {
            TextView labeled = Ui.button(this, label, Ui.GREEN, Ui.SOFT, 12);
            labeled.setCompoundDrawablesWithIntrinsicBounds(null, icon, null, null);
            labeled.setCompoundDrawablePadding(Ui.dp(this, 1));
            labeled.setIncludeFontPadding(false);
            labeled.setMinHeight(Ui.dp(this, 46));
            Ui.pad(labeled, 4, 3, 4, 3);
            tab = labeled;
        } else {
            tab = Ui.iconButton(this, icon, active ? Ui.SOFT : Ui.WHITE);
            tab.setTooltipText(label);
        }
        tab.setContentDescription(label);
        tab.setSelected(active);
        tab.setOnClickListener(v -> {
            boolean wasExpanded = navigationExpanded;
            navigationExpanded = true;
            if (page != destination) switchTo(destination);
            else if (!wasExpanded) updateNavigation();
        });
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, expanded ? -2 : Ui.dp(this, 36), 1);
        size.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
        navigation.addView(tab, size);
    }

    private void renderAgenda() {
        List<PlanStore.Row> rows = store.list(day);
        LinearLayout datePanel = Ui.column(this);
        datePanel.setBackground(Ui.shape(this, Ui.GREEN, 22, 0));
        Ui.pad(datePanel, 12, 10, 12, 11);
        LinearLayout dateControls = Ui.row(this);
        addArrow(dateControls, true, "前一天", () -> setDay(day.minusDays(1)));
        TextView date = Ui.button(this, day.getMonthValue() + " 月 " + day.getDayOfMonth() + " 日",
                Ui.WHITE, Ui.GREEN, 23);
        date.setContentDescription(day + "，選擇日期");
        date.setOnClickListener(v -> chooseDate(day, this::setDay));
        dateControls.addView(date, new LinearLayout.LayoutParams(0, -2, 1));
        addArrow(dateControls, false, "後一天", () -> setDay(day.plusDays(1)));
        datePanel.addView(dateControls);
        String weekday = day.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.TAIWAN);
        TextView dateInfo = Ui.text(this, day.getYear() + " 年 · " + weekday, 13, Ui.LIME, false);
        dateInfo.setGravity(Gravity.CENTER);
        datePanel.addView(dateInfo, new LinearLayout.LayoutParams(-1, -2));
        if (!day.equals(LocalDate.now())) {
            TextView today = Ui.button(this, "回今天", Ui.LIME, Ui.DEEP, 13);
            today.setOnClickListener(v -> setDay(LocalDate.now()));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, Ui.dp(this, 44));
            size.gravity = Gravity.CENTER_HORIZONTAL;
            size.topMargin = Ui.dp(this, 6);
            datePanel.addView(today, size);
        }
        Ui.gap(datePanel, 8);
        Runnable progress = agendaProgress(datePanel);
        body.addView(datePanel);
        Ui.gap(body, 12);

        if (!rows.isEmpty()) {
            LinearLayout filters = Ui.row(this);
            for (AgendaFilter choice : AgendaFilter.values()) {
                boolean selected = agendaFilter == choice;
                TextView button = Ui.button(this, choice.label, selected ? Ui.WHITE : Ui.GREEN,
                        selected ? Ui.GREEN : Ui.SOFT, 14);
                button.setSelected(selected);
                button.setOnClickListener(v -> {
                    if (agendaFilter != choice) {
                        agendaFilter = choice;
                        render();
                    }
                });
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1);
                size.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
                filters.addView(button, size);
            }
            body.addView(filters);
            Ui.gap(body, 9);
        }

        boolean visible = false;
        for (PlanStore.Row row : rows) {
            if (!agendaFilter.includes(row)) continue;
            addAgendaRow(row, progress);
            visible = true;
        }
        if (!visible) {
            String message = rows.isEmpty() ? "這一天還沒有行程"
                    : agendaFilter == AgendaFilter.PENDING ? "這一天沒有待辦" : "這一天還沒有完成項目";
            LinearLayout empty = Ui.column(this);
            empty.setBackground(Ui.shape(this, Ui.WHITE, 18, Ui.LINE));
            Ui.pad(empty, 16, 18, 16, 18);
            empty.addView(Ui.text(this, message, 17, Ui.INK, true));
            if (rows.isEmpty()) empty.addView(Ui.text(this, "可新增一筆或貼上整段計畫。", 14, Ui.MUTED, false));
            body.addView(empty);
        }

        if (missingReminderAccess()) {
            Ui.gap(body, 10);
            TextView configure = Ui.button(this, "設定提醒權限", Ui.GREEN, Ui.SOFT, 14);
            configure.setOnClickListener(v -> switchTo(Page.SETTINGS));
            body.addView(configure, new LinearLayout.LayoutParams(-2, Ui.dp(this, 44)));
        }
        if (!rows.isEmpty()) {
            Ui.gap(body, 12);
            TextView export = Ui.button(this, "匯出文字", Ui.GREEN, Ui.SOFT, 14);
            export.setOnClickListener(v -> {
                closeSwipe(false);
                showExport();
            });
            body.addView(export, new LinearLayout.LayoutParams(-1, Ui.dp(this, 48)));
        }
    }

    private void addAgendaButton(FrameLayout viewport) {
        FrameLayout aligned = new FrameLayout(this);
        viewport.addView(aligned, new FrameLayout.LayoutParams(contentWidth(), -1, Gravity.CENTER_HORIZONTAL));
        ImageButton add = Ui.iconButton(this, Ui.addIcon(this), Ui.GREEN);
        add.setContentDescription("新增行程");
        add.setTooltipText("新增行程");
        add.setElevation(Ui.dp(this, 4));
        add.setOnClickListener(v -> showAddOptions());
        int dimension = Ui.dp(this, 56);
        FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(dimension, dimension, Gravity.BOTTOM | Gravity.END);
        size.setMarginEnd(Ui.dp(this, 16));
        size.bottomMargin = Ui.dp(this, 12);
        aligned.addView(add, size);
    }

    private Runnable agendaProgress(LinearLayout panel) {
        LinearLayout status = Ui.row(this);
        TextView count = Ui.text(this, "", 14, Ui.LIME, true);
        status.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        TextView score = Ui.text(this, "", 15, Ui.WHITE, true);
        status.addView(score);
        panel.addView(status);
        ProgressBar progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(0xFFCDEB86));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF3B6D60));
        progress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        panel.addView(progress, new LinearLayout.LayoutParams(-1, Ui.dp(this, 8)));
        LocalDate selected = day;
        PlanProgress prior = store.progress(selected.minusDays(1));
        TextView comparison = Ui.text(this, "", 13, Ui.LIME, false);
        Ui.pad(comparison, 0, 6, 0, 0);
        panel.addView(comparison);
        Runnable refresh = () -> {
            PlanProgress state = store.progress(selected);
            count.setText("已完成 " + state.completed + " / " + state.total);
            score.setText(state.scoreLabel());
            progress.setMax(Math.max(1, state.total));
            progress.setProgress(state.completed);
            if (prior.hasTasks() && state.hasTasks()) {
                comparison.setText(state.changeFrom(prior, selected.equals(LocalDate.now())));
                comparison.setVisibility(View.VISIBLE);
            } else {
                comparison.setVisibility(View.GONE);
            }
        };
        refresh.run();
        return refresh;
    }

    private void showAddOptions() {
        closeSwipe(false);
        LinearLayout options = Ui.column(this);
        Ui.pad(options, 18, 8, 18, 16);
        TextView bulk = Ui.button(this, "貼上整段文字", Ui.WHITE, Ui.GREEN, 16);
        TextView single = Ui.button(this, "新增一筆", Ui.GREEN, Ui.SOFT, 16);
        options.addView(bulk, new LinearLayout.LayoutParams(-1, Ui.dp(this, 52)));
        Ui.gap(options, 8);
        options.addView(single, new LinearLayout.LayoutParams(-1, Ui.dp(this, 52)));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("新增行程").setView(options)
                .setNegativeButton("取消", null).create();
        bulk.setOnClickListener(v -> {
            dialog.dismiss();
            switchTo(Page.ADD);
        });
        single.setOnClickListener(v -> {
            dialog.dismiss();
            showItemForm(null, null);
        });
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().setGravity(Gravity.BOTTOM);
    }

    private void closeSwipe(boolean animate) {
        if (openSwipe == null) return;
        openSwipe.close(animate);
        openSwipe = null;
    }

    private void opened(SwipePlanRow row) {
        if (openSwipe != row) closeSwipe(true);
        openSwipe = row;
    }

    private void addArrow(LinearLayout controls, boolean left, String description, Runnable move) {
        View arrow = Ui.navigationArrow(this, left);
        arrow.setContentDescription(description);
        arrow.setOnClickListener(v -> move.run());
        controls.addView(arrow, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
    }

    private void addAgendaRow(PlanStore.Row row, Runnable progress) {
        LinearLayout card = agendaCard();
        card.setTag(row.id);
        LinearLayout top = Ui.row(this);
        CheckBox check = new CheckBox(this);
        check.setButtonTintList(ColorStateList.valueOf(Ui.GREEN));
        check.setGravity(Gravity.CENTER);
        top.addView(check, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        LinearLayout labels = Ui.column(this);
        labels.addView(Ui.text(this, row.item.title, 17, Ui.INK, true));
        String time = row.item.range();
        labels.addView(Ui.text(this, time, 13, Ui.GREEN, true));
        top.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton more = Ui.iconButton(this, Ui.moreIcon(this), Ui.CREAM);
        more.setContentDescription("更多操作：" + row.item.title);
        more.setTooltipText("行程操作");
        top.addView(more, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        card.addView(top);

        LinearLayout footer = Ui.row(this);
        footer.setClipChildren(false);
        TextView actual = Ui.text(this, "", 13, Ui.MUTED, false);
        Ui.pad(actual, 5, 0, 5, 0);
        footer.addView(actual, new LinearLayout.LayoutParams(0, -2, 1));
        CompletionBadge badge = completionBadge();
        footer.addView(badge, new LinearLayout.LayoutParams(-2, -2));
        card.addView(footer);

        LinearLayout tray = Ui.row(this);
        int actionWidth = Ui.dp(this, 66);
        TextView edit = Ui.button(this, "編輯", Ui.GREEN, Ui.SOFT, 13);
        edit.setContentDescription("滑動編輯：" + row.item.title);
        tray.addView(edit, new LinearLayout.LayoutParams(actionWidth, -1));
        TextView delete = Ui.button(this, "刪除", Ui.RED, 0xFFF7E3DD, 13);
        delete.setContentDescription("滑動刪除：" + row.item.title);
        tray.addView(delete, new LinearLayout.LayoutParams(actionWidth, -1));
        SwipePlanRow swipe = new SwipePlanRow(this, card, tray, more, actionWidth * 2, this::opened);
        LinearLayout.LayoutParams itemSize = new LinearLayout.LayoutParams(-1, -2);
        itemSize.bottomMargin = Ui.dp(this, 7);
        body.addView(swipe, itemSize);

        Consumer<PlanStore.Row> showState = current -> {
            if (current == null) return;
            check.setChecked(current.completed);
            check.setContentDescription((current.completed ? "取消完成：" : "標記完成：") + current.item.title);
            if (!current.completed) badge.stopMotion();
            badge.setVisibility(current.completed ? View.VISIBLE : View.GONE);
            footer.setVisibility(current.completed || current.actual.start != null ? View.VISIBLE : View.GONE);
            actual.setText(current.actual.label());
        };
        Consumer<Boolean> update = celebrate -> {
            PlanStore.Row saved = store.getRow(row.id);
            showState.accept(saved);
            progress.run();
            if (saved == null) return;
            if (saved.completed) Reminders.clearNotification(this, saved.id);
            Reminders.schedule(this);
            Reminders.refreshScreens(this);
            if (celebrate && saved.completed) badge.play(root);
            if (!agendaFilter.includes(saved)) {
                Runnable remove = () -> {
                    PlanStore.Row current = store.getRow(row.id);
                    if (swipe.isAttachedToWindow() && current != null && !agendaFilter.includes(current)) {
                        renderKeepingScroll();
                    }
                };
                if (celebrate && saved.completed) swipe.postDelayed(remove, 1050);
                else remove.run();
            }
        };
        showState.accept(row);
        check.setOnClickListener(v -> {
            closeSwipe(false);
            boolean requested = check.isChecked();
            try {
                store.setCompleted(row.id, requested);
            } catch (IllegalArgumentException e) {
                toast(e.getMessage());
            }
            update.accept(requested);
        });

        Runnable change = () -> {
            closeSwipe(false);
            PlanStore.Row latest = store.getRow(row.id);
            if (latest != null) showItemForm(latest, card);
        };
        Runnable remove = () -> {
            closeSwipe(false);
            PlanStore.Row latest = store.getRow(row.id);
            if (latest != null) deleteRow(latest, card);
        };
        edit.setOnClickListener(v -> change.run());
        delete.setOnClickListener(v -> remove.run());
        more.setOnClickListener(v -> {
            closeSwipe(false);
            PopupMenu menu = new PopupMenu(this, more);
            menu.getMenu().add(0, 1, 0, "編輯行程");
            menu.getMenu().add(0, 2, 1, "實際時間");
            menu.getMenu().add(0, 3, 2, "刪除行程");
            PlanStore.Row current = store.getRow(row.id);
            if (current != null && !current.completed && current.item.hasPlannedStart()) {
                menu.getMenu().add(0, 4, 3, "顯示任務倒數");
            }
            menu.setOnMenuItemClickListener(option -> {
                if (option.getItemId() == 1) change.run();
                else if (option.getItemId() == 2) showCompletionForm(row.id, () -> update.accept(false));
                else if (option.getItemId() == 3) remove.run();
                else toast(Reminders.showTaskCountdown(this, store.getRow(row.id))
                        ? "已顯示任務倒數，請下拉通知列查看"
                        : "請確認任務尚未完成，並開啟優先倒數通知");
                return true;
            });
            menu.show();
        });
    }

    private LinearLayout agendaCard() {
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.shape(this, Ui.WHITE, 18, Ui.LINE));
        card.setClipChildren(false);
        card.setClipToPadding(false);
        Ui.pad(card, 7, 7, 8, 7);
        return card;
    }

    private LinearLayout snapshotCard(PlanStore.Row row) {
        LinearLayout card = agendaCard();
        Ui.pad(card, 20, 12, 12, 12);
        card.addView(Ui.text(this, row.item.title, 17, Ui.INK, true));
        card.addView(Ui.text(this, row.item.range(), 13, Ui.GREEN, true));
        if (row.completed || row.actual.start != null) card.addView(Ui.text(this, row.actual.label(), 13, Ui.MUTED, false));
        return card;
    }

    private void renderStatisticsRow(PlanStore.Row row) {
        LinearLayout card = Ui.row(this);
        card.setBackground(Ui.shape(this, Ui.WHITE, 17, Ui.LINE));
        Ui.pad(card, 10, 8, 10, 8);
        CheckBox mark = new CheckBox(this);
        mark.setChecked(row.completed);
        mark.setButtonTintList(ColorStateList.valueOf(row.completed ? Ui.GREEN : Ui.MUTED));
        mark.setClickable(false);
        mark.setFocusable(false);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(mark, new LinearLayout.LayoutParams(Ui.dp(this, 38), -2));
        card.setContentDescription(row.item.title + "，" + (row.completed ? "已完成" : "尚未完成") + "，" + row.item.range());
        card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        LinearLayout labels = Ui.column(this);
        labels.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        labels.addView(Ui.text(this, row.item.range(), 14, Ui.GREEN, true));
        labels.addView(Ui.text(this, row.item.title, 16, Ui.INK, true));
        if (row.completed || row.actual.start != null) labels.addView(Ui.text(this, row.actual.label(), 13, Ui.MUTED, false));
        card.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(card);
        Ui.gap(body, 6);
    }

    private CompletionBadge completionBadge() {
        String name = badgeName();
        return new CompletionBadge(this, name.isEmpty() ? "你好棒！" : name + "好棒！");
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
            for (PlanStore.Row row : rows) renderStatisticsRow(row);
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
        addHelpSection("選日期與新增",
                "在「行程」用左右箭頭切換日期，也可以點日期跳到指定的一天。點「回今天」返回今天。",
                "點右下角的 ＋，選「貼上整段文字」或「新增一筆」。新增一筆時可留空結束時間。隔天凌晨的行程可勾選「隔天開始」，會留在原本那天的清單。");
        addHelpSection("貼上整段文字",
                "一行寫一筆，可用「09:00-10:00 開會」或「14:30 買菜」。日期可用上方選好的日期，也可以在文字中另起一行寫日期。可複製範例來改，再預覽日期和筆數。",
                "依時間順序輸入時，「23:30-00:00 喝牛奶」後接「03:30 睡覺」，會在同一天的頁面顯示，並在正確的凌晨提醒。也可寫「隔天 03:30 睡覺」。",
                "事項後可寫「09:05-10:10完成」記錄實際時間，或寫「09:05-」先記開始。冒號、分號、全形及半形都可以。",
                "臨時做的事可另寫「未排定 淘寶下單｜完成 19:45-22:30」，也可寫「19:45-22:30完成淘寶下單」。未排定的事項只留紀錄，不會排提醒。");
        addHelpSection("管理與完成行程",
                "在卡片上向左滑，點「編輯」或「刪除」。也可以點卡片右邊的 ⋯。刪除前會跳出確認視窗。",
                "勾選行程會記下現在的完成時間。有時段的行程也會帶入同一頁上一筆的實際結束時間，如果有記錄。",
                "在 ⋯ 裡選「實際時間」，可分別修改開始和結束。取消勾選會清除實際結束及自動帶入的開始，並保留手動填寫的開始。",
                "用「全部」、「待辦」、「已完成」篩選。可在「設定」的「完成徽章」選擇姓名、徽章樣式和動畫。");
        addHelpSection("匯出與統計",
                "選好日期後滑到行程清單最下方，點「匯出文字」，再點複製圖示。跨午夜的時間會寫成「23:30-00:00」。",
                "分數是完成數除以當日總數再乘以 100。統計的「日」會列出當日行程與勾選狀態，也會在有分數時比較前一天。",
                "週圖和月圖每格一天，年圖每格一月，十年圖每格一年。可用箭頭切換期間，也可點日期跳到指定期間。各期間的平均分只計入截至今天有行程的日期。");
        addHelpSection("提醒設定",
                "到「設定」開啟通知及需要的提醒權限。鎖屏全螢幕提醒和顯示在其他 App 上方也可從這裡設定。",
                "全螢幕會顯示要做的事與剩餘時間。時間到後會顯示已超時多久。只有一個時間的行程從預定時間起計算。",
                "開始時、1 分鐘後及 2 分鐘後各提醒一次。關閉當次提醒後，後續提醒會按原時間出現。",
                "聲音與震動可分別開關，聲音使用手機的鬧鐘音量。可選音色後試聽，也可試震動。");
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
        if (cardMotion != null || pendingEditRefresh != null) return true;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            touchAboveNavigation = false;
            if (navigationExpanded && navigation != null) {
                int[] location = new int[2];
                navigation.getLocationOnScreen(location);
                touchDownX = event.getRawX();
                touchDownY = event.getRawY();
                touchAboveNavigation = touchDownY < location[1];
            }
        } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
            touchAboveNavigation = false;
        }
        boolean dragged = action == MotionEvent.ACTION_MOVE && (
                Math.abs(event.getRawX() - touchDownX) > touchSlop
                        || Math.abs(event.getRawY() - touchDownY) > touchSlop);
        boolean collapse = touchAboveNavigation && (action == MotionEvent.ACTION_UP || dragged);
        boolean handled = super.dispatchTouchEvent(event);
        if (collapse) {
            // Keep the gesture with its original target while resizing only the navigation.
            touchAboveNavigation = false;
            navigationExpanded = false;
            updateNavigation();
        }
        return handled;
    }

    private void renderAdd() {
        LinearLayout editorTools = Ui.row(this);
        TextView date = Ui.button(this, addDay.toString(), Ui.GREEN, Ui.SOFT, 14);
        date.setContentDescription("選擇預設日期，" + addDay);
        date.setOnClickListener(v -> chooseDate(addDay, chosen -> {
            addDay = chosen;
            captureDraft();
            renderKeepingScroll();
        }));
        editorTools.addView(date, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1));
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        TextView paste = Ui.button(this, "貼上", Ui.GREEN, Ui.SOFT, 14);
        paste.setOnClickListener(v -> {
            if (!clipboard.hasPrimaryClip()) {
                toast("剪貼簿沒有可貼上的內容");
                return;
            }
            draft.requestFocus();
            draft.onTextContextMenuItem(android.R.id.pasteAsPlainText);
        });
        LinearLayout.LayoutParams pasteSize = new LinearLayout.LayoutParams(-2, Ui.dp(this, 48));
        pasteSize.setMarginStart(Ui.dp(this, 8));
        editorTools.addView(paste, pasteSize);
        body.addView(editorTools);
        Ui.gap(body, 6);
        body.addView(Ui.text(this, "一行一筆。有寫日期的行程會使用文字中的日期。", 14, Ui.MUTED, false));
        Ui.gap(body, 9);

        draft = field("在這裡輸入行程", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, draftText);
        draft.setGravity(Gravity.TOP | Gravity.START);
        draft.setMinLines(6);
        // Let the page scroll the entire draft so the text field and page don't compete for the same drag.
        body.addView(draft, new LinearLayout.LayoutParams(-1, -2));
        EditText editor = draft;
        screenScroll.setSmoothScrollingEnabled(false);
        screenScroll.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            // When the keyboard takes up space, keep the active line in the remaining viewport.
            if (bottom - top < oldBottom - oldTop && editor.hasFocus()) {
                Rect selection = new Rect();
                editor.getFocusedRect(selection);
                editor.requestRectangleOnScreen(selection, true);
            }
        });
        Ui.gap(body, 16);

        LinearLayout format = Ui.column(this);
        format.setBackground(Ui.shape(this, Ui.SOFT, 16, 0));
        Ui.pad(format, 14, 6, 14, 12);
        LinearLayout formatHeader = Ui.row(this);
        formatHeader.addView(Ui.text(this, "輸入範例", 14, Ui.GREEN, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        String example = addDay + "\n09:00-10:00 開會 09:05-10:10完成\n14:30 買菜\n未排定 整理文件｜完成 16:20-16:40";
        TextView copy = Ui.button(this, "複製範例", Ui.GREEN, Ui.CREAM, 14);
        copy.setOnClickListener(v -> {
            clipboard.setPrimaryClip(ClipData.newPlainText("行程範例", example));
            if (Build.VERSION.SDK_INT < 33) toast("已複製範例");
        });
        formatHeader.addView(copy, new LinearLayout.LayoutParams(-2, Ui.dp(this, 44)));
        format.addView(formatHeader);
        TextView exampleText = Ui.text(this, example, 16, Ui.INK, false);
        exampleText.setTextIsSelectable(true);
        format.addView(exampleText);
        body.addView(format);

        divider(root);
        LinearLayout footer = Ui.column(this);
        Ui.pad(footer, 16, 6, 16, 6);
        TextView error = Ui.text(this, "", 14, Ui.RED, false);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        error.setVisibility(View.GONE);
        footer.addView(error);
        LinearLayout commands = Ui.row(this);
        TextView preview = Ui.button(this, "預覽", Ui.GREEN, Ui.SOFT, 15);
        TextView save = Ui.button(this, "儲存行程", Ui.WHITE, Ui.GREEN, 16);
        preview.setOnClickListener(v -> confirmDraft(error, true));
        save.setOnClickListener(v -> confirmDraft(error, false));
        LinearLayout.LayoutParams previewSize = new LinearLayout.LayoutParams(-2, Ui.dp(this, 48));
        previewSize.setMarginEnd(Ui.dp(this, 8));
        commands.addView(preview, previewSize);
        commands.addView(save, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1));
        footer.addView(commands);
        FrameLayout footerBar = new FrameLayout(this);
        footerBar.setBackgroundColor(Ui.CREAM);
        footerBar.addView(footer, new FrameLayout.LayoutParams(contentWidth(), -2, Gravity.CENTER_HORIZONTAL));
        root.addView(footerBar, new LinearLayout.LayoutParams(-1, -2));
    }

    private void confirmDraft(TextView error, boolean preview) {
        List<PlanText.Item> plans;
        try {
            plans = PlanText.parse(draft.getText().toString(), addDay);
        } catch (IllegalArgumentException e) {
            error.setText(e.getMessage());
            error.setVisibility(View.VISIBLE);
            return;
        }
        error.setVisibility(View.GONE);
        long completed = plans.stream().filter(item -> item.actual != null && item.actual.completed).count();
        if (preview) {
            Map<LocalDate, Integer> totals = new LinkedHashMap<>();
            for (PlanText.Item item : plans) totals.merge(item.day, 1, Integer::sum);
            StringBuilder message = new StringBuilder("共 ").append(plans.size()).append(" 筆行程");
            if (completed > 0) message.append("，其中 ").append(completed).append(" 筆已完成");
            long unscheduled = plans.stream().filter(item -> !item.hasPlannedStart()).count();
            if (unscheduled > 0) message.append("\n未排定 ").append(unscheduled).append(" 筆");
            totals.forEach((date, count) -> message.append('\n').append(date).append("　").append(count).append(" 筆"));
            new AlertDialog.Builder(this).setTitle("匯入預覽").setMessage(message)
                    .setPositiveButton("返回編輯", null).show();
            return;
        }
        store.add(plans, System.currentTimeMillis());
        Reminders.schedule(this);
        day = plans.get(0).day;
        draftText = "";
        saveDraft();
        agendaFilter = AgendaFilter.ALL;
        openPage(Page.AGENDA);
        toast("已儲存 " + plans.size() + " 筆行程" + (completed == 0 ? "" : "，其中 " + completed + " 筆已完成"));
    }

    private void showItemForm(PlanStore.Row row, View card) {
        boolean adding = row == null;
        LinearLayout form = Ui.column(this);
        Ui.pad(form, 22, 10, 22, 7);
        EditText date = field("YYYY-MM-DD", InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE,
                (adding ? day : row.item.day).toString());
        addField(form, "日期", date);
        EditText start = field("可留空", InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME,
                adding ? "09:00" : row.item.hasPlannedStart() ? PlanText.formatTime(row.item.start) : "");
        EditText end = field("可留空", InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME,
                adding ? "10:00" : row.item.hasEnd() ? PlanText.formatTime(row.item.end) : "");
        LinearLayout times = Ui.row(this);
        LinearLayout left = Ui.column(this);
        addField(left, "開始時間（選填）", start);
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
                } else {
                    Reminders.updateTaskCountdown(this, row.id);
                }
                Reminders.refreshScreens(this);
            }
            Reminders.schedule(this);
            if (adding) {
                dialog.dismiss();
                agendaFilter = AgendaFilter.ALL;
                setDay(updated.day);
                toast("已新增行程");
            } else {
                PlanStore.Row saved = store.getRow(row.id);
                Runnable refresh = () -> {
                    if (day.equals(updated.day)) renderKeepingScroll();
                    else setDay(updated.day);
                    toast("已修改行程");
                };
                keyboardOff(dialog.getCurrentFocus() != null ? dialog.getCurrentFocus() : title);
                dialog.dismiss();
                if (saved == null) refresh.run();
                else playEditWhenVisible(row, saved, card, refresh);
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
                    animateCard(card, null, this::renderKeepingScroll);
                    toast("已刪除行程");
                }).show();
    }

    private void animateCard(View card, View replacement, Runnable after) {
        animateCard(card, null, replacement, after);
    }

    private void animateCard(View card, View previous, View replacement, Runnable after) {
        PlanCardMotion motion = PlanCardMotion.create(animationStage, card, previous, replacement, () -> {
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

    private void playEditWhenVisible(PlanStore.Row original, PlanStore.Row saved, View editingCard, Runnable after) {
        FrameLayout stage = animationStage;
        if (!visible || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
            after.run();
            return;
        }
        Runnable refresh = () -> {
            pendingEditRefresh = null;
            after.run();
        };
        pendingEditRefresh = refresh;
        long deadline = SystemClock.uptimeMillis() + 800;
        stage.postOnAnimation(new Runnable() {
            @Override public void run() {
                if (pendingEditRefresh != refresh) return;
                // The dialog is gone, but Android can still be restoring the agenda's window and viewport.
                WindowInsets insets = stage.getRootWindowInsets();
                boolean keyboardShowing = Build.VERSION.SDK_INT >= 30 && insets != null
                        && insets.isVisible(WindowInsets.Type.ime());
                if (!stage.hasWindowFocus() || keyboardShowing || screenScroll.isLayoutRequested()) {
                    if (SystemClock.uptimeMillis() < deadline) {
                        stage.postDelayed(this, 24);
                        return;
                    }
                    if (!stage.hasWindowFocus()) {
                        refresh.run();
                        return;
                    }
                }
                View card = body.findViewWithTag(original.id);
                if (card == null) {
                    refresh.run();
                    return;
                }
                Rect bounds = new Rect(0, 0, card.getWidth(), card.getHeight());
                Rect shown = new Rect();
                if (!card.getLocalVisibleRect(shown) || !shown.contains(bounds)) {
                    card.requestRectangleOnScreen(bounds, true);
                }
                pendingEditRefresh = null;
                View previous = card == editingCard ? null : snapshotCard(original);
                animateCard(card, previous, snapshotCard(saved), after);
            }
        });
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
        Ui.gap(prefs, 8);
        Switch currentCountdown = new Switch(this);
        currentCountdown.setText("自動顯示進行中倒數");
        currentCountdown.setTextSize(17);
        currentCountdown.setTextColor(Ui.INK);
        currentCountdown.setMinHeight(Ui.dp(this, 48));
        currentCountdown.setChecked(CurrentTaskNotifications.isEnabled(this));
        currentCountdown.setOnCheckedChangeListener((button, enabled) ->
                CurrentTaskNotifications.setEnabled(this, enabled));
        prefs.addView(currentCountdown);
        Switch coloredNotifications = new Switch(this);
        coloredNotifications.setText("彩色通知背景");
        coloredNotifications.setTextSize(17);
        coloredNotifications.setTextColor(Ui.INK);
        coloredNotifications.setMinHeight(Ui.dp(this, 48));
        coloredNotifications.setChecked(CountdownNotifications.colored(this));
        coloredNotifications.setOnCheckedChangeListener((button, enabled) ->
                CountdownNotifications.setColored(this, enabled));
        prefs.addView(coloredNotifications);

        body.addView(prefs);
        Ui.gap(body, 18);

        renderBadgeSettings();
        Ui.gap(body, 18);

        body.addView(Ui.text(this, "Android 權限", 18, Ui.INK, true));
        Ui.gap(body, 8);
        permission("通知", "允許倒數出現在下拉通知列與鎖定畫面。", notificationsOn(), () -> {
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
        reminderChannelSettings("優先倒數通知", Reminders.QUIET);
        if (Build.VERSION.SDK_INT >= 36) {
            permission("即時更新", "允許 Android 在鎖屏與通知列突出顯示任務倒數。",
                    getSystemService(NotificationManager.class).canPostPromotedNotifications(),
                    () -> launchSetting(new Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));
        }
        if (Reminders.soundEnabled(this) && !Reminders.isHighPriority(this, Reminders.tone(this).id)) {
            reminderChannelSettings("有聲提醒通知", Reminders.tone(this).id);
        }
        TextView testCountdown = Ui.button(this, "測試倒數通知", Ui.GREEN, Ui.SOFT, 14);
        testCountdown.setOnClickListener(v -> toast(Reminders.previewCountdown(this)
                ? "請下拉通知列查看，也可以鎖定手機查看"
                : "請先開啟通知和「優先倒數通知」"));
        body.addView(testCountdown, new LinearLayout.LayoutParams(-2, Ui.dp(this, 44)));
        Ui.gap(body, 8);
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
        if (code == 1) {
            CurrentTaskNotifications.sync(this, -1);
            if (page == Page.SETTINGS) render();
        }
    }

    private boolean notificationsOn() {
        return getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    private void reminderChannelSettings(String title, String channel) {
        permission(title, "在系統通知設定允許提醒、彈出通知與鎖屏顯示。",
                Reminders.isHighPriority(this, channel),
                () -> launchSetting(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                        .putExtra(Settings.EXTRA_CHANNEL_ID, channel)));
    }

    private boolean missingReminderAccess() {
        return !notificationsOn() || !Reminders.canScheduleExactly(this)
                || !Reminders.isHighPriority(this, Reminders.QUIET)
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
