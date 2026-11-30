package tw.dayplan.reminder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PlanActual {
    private static final String MARK = "(?:實際完成|完成時間|完成於|已完成|完成了?|已做完|做完了?)";
    private static final String PUNCTUATION = "[、,;。.!！]*";
    private static final String RELATIVE_DAY = "(?:當天|前一天|" + PlanText.NEXT_DAY + "|[0-9]{1,7}\\s*天[前後])";
    private static final String STAMP = "(?:(?:" + PlanText.DATE_SYNTAX
            + ")(?:\\s+|T\\s*)|" + RELATIVE_DAY + "\\s*)?" + PlanText.CLOCK;
    private static final String SPAN = "(?<from>" + STAMP + ")(?:\\s*" + PlanText.RANGE
            + "\\s*(?<to>" + STAMP + "))?";
    private static final String CLOCK_LIKE = "[0-9]{1,2}\\s*[:;]\\s*[0-9a-zA-Z]{0,4}";
    private static final Pattern SPAN_ONLY = Pattern.compile(SPAN);
    private static final Pattern MARK_LAST = Pattern.compile(SPAN + "\\s*" + MARK);
    private static final Pattern DIRECTIVE = Pattern.compile(
            "^(實際開始|" + MARK + ")(?=$|[0-9\\s:=(])\\s*[:=]?\\s*(.*)$");
    private static final Pattern BARE_PREFIX = Pattern.compile(MARK + "\\s*(?<punctuation>[:=])?\\s*"
            + SPAN + "\\s*(?<close>[)\\]])?\\s*" + PUNCTUATION + "$");
    private static final Pattern BARE_SUFFIX = Pattern.compile("(?<![0-9])" + SPAN + "\\s*" + MARK
            + "\\s*(?<close>[)\\]])?\\s*" + PUNCTUATION + "$");
    private static final Pattern BROKEN_RANGE_PREFIX = Pattern.compile("(?<![0-9])(?:" + PlanText.CLOCK + "|" + CLOCK_LIKE + ")"
            + "\\s*" + PlanText.RANGE + "\\s*$");
    private static final Pattern BROKEN_RANGE_SUFFIX = Pattern.compile("(?<![0-9])" + PlanText.CLOCK
            + "\\s*" + PlanText.RANGE + "\\s*" + CLOCK_LIKE + "\\s*" + MARK + "\\s*" + PUNCTUATION + "$");
    private static final Pattern TITLE_CONTEXT = Pattern.compile(
            "(?:預計|預定|預約|約在|要在|目標|最晚|務必|必須|截至|不晚於|最遲|在|到|於|從)\\s*$");
    private static final Pattern DATED = Pattern.compile("(" + PlanText.DATE_SYNTAX
            + ")(?:\\s+|T\\s*)(" + PlanText.CLOCK + ")");
    private static final Pattern RELATIVE = Pattern.compile("(" + RELATIVE_DAY + ")\\s*(" + PlanText.CLOCK + ")");
    private static final Pattern OFFSET = Pattern.compile("([0-9]{1,7})\\s*天([前後])");

    final LocalDateTime start;
    final LocalDateTime end;
    final boolean completed;

    PlanActual(LocalDateTime start, LocalDateTime end, boolean completed) {
        if (start != null && end != null && end.isBefore(start)) {
            throw new IllegalArgumentException("實際結束早於開始。若跨午夜，請指定隔天的日期。");
        }
        this.start = start;
        this.end = end;
        this.completed = completed || end != null;
    }

    String label() {
        return label(start == null ? null : PlanText.formatCompletion(start),
                end == null ? null : PlanText.formatCompletion(end));
    }

    String exportLabel(PlanText.Item item) {
        LocalDate base = item.startDay();
        String from = start == null ? null : exportTime(start, base, base, item.start);
        String to = end == null ? null : exportTime(end, base, start == null ? base : start.toLocalDate(),
                start == null ? item.start : minuteOfDay(start));
        return label(from, to);
    }

    private String label(String from, String to) {
        if (to != null) return "完成 " + (from == null ? "" : from + " 至 ") + to;
        if (from != null) return "實際開始 " + from;
        return completed ? "已完成（未登記時間）" : "未完成";
    }

    private static String exportTime(LocalDateTime stamp, LocalDate base, LocalDate fallback, int previousMinute) {
        String time = PlanText.formatTime(minuteOfDay(stamp));
        if (stamp.toLocalDate().equals(fallback) && !PlanText.rollsPastMidnight(previousMinute, minuteOfDay(stamp))) {
            return time;
        }
        long offset = ChronoUnit.DAYS.between(base, stamp.toLocalDate());
        if (offset == 0) return "當天 " + time;
        if (offset == 1) return "隔天 " + time;
        if (offset == -1) return "前一天 " + time;
        return Math.abs(offset) + (offset > 0 ? " 天後 " : " 天前 ") + time;
    }

    private static int minuteOfDay(LocalDateTime stamp) {
        return stamp.getHour() * 60 + stamp.getMinute();
    }

    static final class Annotation {
        final String title;
        final PlanActual actual;

        Annotation(String title, PlanActual actual) {
            this.title = title;
            this.actual = actual;
        }
    }

    static Annotation parseSuffix(String raw, LocalDate base, int plannedStart) {
        String line = PlanText.normalizeSyntax(raw);
        int pipe = line.lastIndexOf('|');
        if (pipe >= 0) {
            PlanActual actual = parseDelimited(line.substring(pipe + 1).trim(), base, plannedStart);
            if (actual != null) return new Annotation(raw.substring(0, pipe), actual);
        }

        Matcher suffix = BARE_SUFFIX.matcher(line);
        if (suffix.find()) {
            return parseBare(raw, line, suffix, base, plannedStart, false);
        }
        Matcher prefix = BARE_PREFIX.matcher(line);
        if (prefix.find()) {
            return parseBare(raw, line, prefix, base, plannedStart, true);
        }
        if (BROKEN_RANGE_SUFFIX.matcher(line).find()) {
            throw new IllegalArgumentException("請檢查「完成」前面的實際結束時間。");
        }
        return new Annotation(raw, null);
    }

    private static PlanActual parseDelimited(String field, LocalDate base, int plannedStart) {
        field = field.replaceFirst(PUNCTUATION + "$", "").trim();
        if (field.equals("未完成")) return new PlanActual(null, null, false);
        if (field.equals("已完成(未登記時間)") || field.equals("已完成") || field.equals("完成")) {
            return new PlanActual(null, null, true);
        }
        Matcher directive = DIRECTIVE.matcher(field);
        if (directive.matches()) {
            String times = directive.group(2);
            if ("實際開始".equals(directive.group(1))) {
                Stamp start = Stamp.parse(times, base, false);
                return new PlanActual(start.on(base, plannedStart), null, false);
            }
            Matcher span = SPAN_ONLY.matcher(times);
            if (!span.matches()) throw new IllegalArgumentException("「完成」後請填實際時間，例如 18:10–18:40。");
            return readSpan(span, base, plannedStart);
        }
        Matcher trailing = MARK_LAST.matcher(field);
        return trailing.matches() ? readSpan(trailing, base, plannedStart) : null;
    }

    private static Annotation parseBare(String raw, String line, Matcher marker, LocalDate base,
                                        int plannedStart, boolean leadingMarker) {
        int offset = marker.start();
        String before = line.substring(0, offset);
        String prefix = before.trim();
        String close = marker.group("close");
        if (close != null) {
            String open = close.equals(")") ? "(" : "[";
            if (!prefix.endsWith(open)) return new Annotation(raw, null);
            offset = before.lastIndexOf(open);
        } else {
            if (prefix.isEmpty() || TITLE_CONTEXT.matcher(prefix).find()) return new Annotation(raw, null);
            char boundary = before.charAt(before.length() - 1);
            boolean separated = boundary == ' ' || ",、;".indexOf(boundary) >= 0;
            boolean hasRange = marker.group("to") != null;
            if (leadingMarker && !separated && marker.group("punctuation") == null) return new Annotation(raw, null);
            if (!leadingMarker && !hasRange && BROKEN_RANGE_PREFIX.matcher(prefix).find()) {
                throw new IllegalArgumentException("請檢查「完成」前面的實際開始時間。");
            }
            // A single time attached to ordinary title text can be a deadline or other title content.
            if (!leadingMarker && !separated && !hasRange) return new Annotation(raw, null);
            if (prefix.endsWith(",") || prefix.endsWith("、") || prefix.endsWith(";")) {
                offset = before.lastIndexOf(prefix.charAt(prefix.length() - 1));
            }
        }
        return new Annotation(raw.substring(0, offset), readSpan(marker, base, plannedStart));
    }

    private static PlanActual readSpan(Matcher span, LocalDate base, int plannedStart) {
        String last = span.group("to");
        if (last == null) {
            Stamp done = Stamp.parse(span.group("from"), base, true);
            return new PlanActual(null, done.on(base, plannedStart), true);
        }
        Stamp start = Stamp.parse(span.group("from"), base, false);
        LocalDateTime began = start.on(base, plannedStart);
        Stamp end = Stamp.parse(last, base, true);
        return new PlanActual(began, end.on(began.toLocalDate(), start.minutes), true);
    }

    private static final class Stamp {
        final LocalDate date;
        final int minutes;

        private Stamp(LocalDate date, int minutes) {
            this.date = date;
            this.minutes = minutes;
        }

        static Stamp parse(String token, LocalDate base, boolean end) {
            Matcher dated = DATED.matcher(token);
            if (dated.matches()) return new Stamp(PlanText.parseDate(dated.group(1)), PlanText.parseTime(dated.group(2), end));
            Matcher relative = RELATIVE.matcher(token);
            if (relative.matches()) {
                LocalDate day = base.plusDays(offset(relative.group(1)));
                if (day.getYear() < 1 || day.getYear() > 9999) {
                    throw new IllegalArgumentException("實際日期超出可儲存的範圍。");
                }
                return new Stamp(day, PlanText.parseTime(relative.group(2), end));
            }
            return new Stamp(null, PlanText.parseTime(token, end));
        }

        private static int offset(String label) {
            if ("當天".equals(label)) return 0;
            if ("前一天".equals(label)) return -1;
            Matcher number = OFFSET.matcher(label);
            if (!number.matches()) return 1;
            int days = Integer.parseInt(number.group(1));
            return "前".equals(number.group(2)) ? -days : days;
        }

        LocalDateTime on(LocalDate fallback, int referenceMinute) {
            LocalDate actualDay = date != null ? date : fallback;
            if (date == null && PlanText.rollsPastMidnight(referenceMinute, minutes)) actualDay = actualDay.plusDays(1);
            return actualDay.atStartOfDay().plusMinutes(minutes);
        }
    }
}
