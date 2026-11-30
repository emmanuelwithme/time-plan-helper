package tw.dayplan.reminder;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;

enum ScorePeriod {
    DAY("日", "當日", "每日", ChronoUnit.DAYS, ChronoUnit.DAYS),
    WEEK("週", "週", "每日", ChronoUnit.WEEKS, ChronoUnit.DAYS),
    MONTH("月", "月", "每日", ChronoUnit.MONTHS, ChronoUnit.DAYS),
    YEAR("年", "年", "每月", ChronoUnit.YEARS, ChronoUnit.MONTHS),
    DECADE("十年", "十年", "每年", ChronoUnit.DECADES, ChronoUnit.YEARS);

    private static final LocalDate LAST_DATE = LocalDate.of(9999, 12, 31);
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("M/d", Locale.TAIWAN);

    final String tab;
    final String title;
    final String pointLabel;
    final ChronoUnit navigation;
    final ChronoUnit unit;

    ScorePeriod(String tab, String title, String pointLabel, ChronoUnit navigation, ChronoUnit unit) {
        this.tab = tab;
        this.title = title;
        this.pointLabel = pointLabel;
        this.navigation = navigation;
        this.unit = unit;
    }

    LocalDate first(LocalDate anchor) {
        switch (this) {
            case WEEK: return anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MONTH: return anchor.withDayOfMonth(1);
            case YEAR: return anchor.withDayOfYear(1);
            case DECADE: return LocalDate.of(Math.max(1, anchor.getYear() / 10 * 10), 1, 1);
            default: return anchor;
        }
    }

    LocalDate last(LocalDate anchor, LocalDate first) {
        if (this == DECADE) return LocalDate.of(anchor.getYear() / 10 * 10 + 9, 12, 31);
        LocalDate end = first.plus(1, navigation).minusDays(1);
        return end.isAfter(LAST_DATE) ? LAST_DATE : end;
    }

    String rangeLabel(LocalDate first, LocalDate last) {
        switch (this) {
            case DAY: return first.toString();
            case WEEK: return first + " – " + last;
            case MONTH: return first.getYear() + " 年 " + first.getMonthValue() + " 月";
            case YEAR: return first.getYear() + " 年";
            default: return first.getYear() + "–" + last.getYear() + " 年";
        }
    }

    String axisLabel(LocalDate date) {
        switch (this) {
            case WEEK: return "一二三四五六日".substring(date.getDayOfWeek().getValue() - 1,
                    date.getDayOfWeek().getValue());
            case YEAR: return Integer.toString(date.getMonthValue());
            case DECADE: return Integer.toString(date.getYear());
            default: return Integer.toString(date.getDayOfMonth());
        }
    }

    String detailLabel(LocalDate date) {
        switch (this) {
            case YEAR: return date.getMonthValue() + " 月";
            case DECADE: return date.getYear() + " 年";
            default:
                String weekday = date.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.TAIWAN);
                return weekday + "  " + SHORT_DATE.format(date);
        }
    }
}
