package tw.dayplan.reminder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PlanText {
    static final int NO_START = -1;
    static final int NO_END = -1;
    private static final String UNSCHEDULED = "未排定";
    private static final int MIDNIGHT = 24 * 60;
    private static final DateTimeFormatter DATE = DateTimeFormatter
            .ofPattern("uuuu-M-d", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter COMPLETION = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.ROOT);
    private static final String DIGITS = "[0-9]{1,2}";
    private static final String UNITS = "[點点時时]";
    static final String DATE_SYNTAX = "[0-9]{4}\\s*(?:[-/.–—]\\s*" + DIGITS
            + "\\s*[-/.–—]\\s*" + DIGITS + "|年\\s*" + DIGITS + "\\s*月\\s*" + DIGITS + "\\s*日)";
    static final String CLOCK = DIGITS + "\\s*(?:[:;]\\s*" + DIGITS + "(?![0-9]|\\s*[:;]\\s*[0-9])|"
            + UNITS + "(?:\\s*" + DIGITS + "\\s*分(?!鐘|钟))?)";
    static final String RANGE = "[-~〜到至–—−‑→]";
    static final String NEXT_DAY = "(?:隔天|次日|翌日)";
    private static final Pattern DATE_LINE = Pattern.compile(DATE_SYNTAX);
    private static final Pattern TIME = Pattern.compile("(" + DIGITS + ")\\s*(?:[:;]\\s*(" + DIGITS + ")|"
            + UNITS + "(?:\\s*(" + DIGITS + ")\\s*分)?)");
    private static final Pattern START = Pattern.compile(
            "\\s*(?:[-*•・]\\s+|[0-9]{1,3}[.)、]\\s+)?(" + NEXT_DAY + "\\s*)?(" + CLOCK + ")");
    private static final Pattern END = Pattern.compile("\\s*" + RANGE + "\\s*(再隔天|" + NEXT_DAY + ")?\\s*(" + CLOCK + ")");
    private static final Pattern INCOMPLETE_RANGE = Pattern.compile("\\s*" + RANGE + "\\s*(?:" + NEXT_DAY
            + "\\s*)?(?:" + DIGITS + "\\s*[:;點点時时]|[0-9]+\\s*$|$)");

    static final class Item {
        final LocalDate day;
        final int start;
        final int end;
        final String title;
        final boolean startsNextDay;
        final PlanActual actual;

        Item(LocalDate day, int start, int end, String title) {
            this(day, start, end, title, false);
        }

        Item(LocalDate day, int start, int end, String title, boolean startsNextDay) {
            this(day, start, end, title, startsNextDay, null);
        }

        Item(LocalDate day, int start, int end, String title, boolean startsNextDay, PlanActual actual) {
            this.day = day;
            this.start = start;
            this.end = end;
            this.title = title;
            this.startsNextDay = startsNextDay;
            this.actual = actual;
        }

        LocalDate startDay() {
            return startsNextDay ? day.plusDays(1) : day;
        }

        boolean sameStart(Item other) {
            return start == other.start && startDay().equals(other.startDay());
        }

        long startMillis(ZoneId zone) {
            return startDay().atStartOfDay().plusMinutes(start).atZone(zone).toInstant().toEpochMilli();
        }

        long endMillis(ZoneId zone) {
            if (!hasEnd()) return startMillis(zone);
            int minutes = end < start ? end + MIDNIGHT : end;
            LocalDateTime endTime = startDay().atStartOfDay().plusMinutes(minutes);
            return endTime.atZone(zone).toInstant().toEpochMilli();
        }

        boolean hasEnd() {
            return end != NO_END;
        }

        boolean hasPlannedStart() {
            return start != NO_START;
        }

        boolean endsNextDay() {
            return hasEnd() && (end < start || end == MIDNIGHT);
        }

        String range() {
            if (!hasPlannedStart()) return UNSCHEDULED;
            String from = (startsNextDay ? "隔天 " : "") + formatTime(start);
            if (!hasEnd()) return from;
            String endDay = end < start ? (startsNextDay ? "再隔天 " : "隔天 ") : "";
            return from + " – " + endDay + formatTime(end);
        }

        String exportRange() {
            if (!hasPlannedStart()) return UNSCHEDULED;
            String from = formatTime(start);
            return hasEnd() ? from + "-" + formatTime(end) : from;
        }
    }

    static List<Item> parse(String input) {
        return parse(input, null);
    }

    static List<Item> parse(String input, LocalDate defaultDay) {
        String[] lines = input.split("\\R", -1);
        List<Item> items = new ArrayList<>();
        LocalDate day = defaultDay;
        Item previous = null;
        int header = 0;
        boolean needsItem = false;
        for (int i = 0; i < lines.length; i++) {
            String original = lines[i];
            String line = normalizeSyntax(original);
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            try {
                if (DATE_LINE.matcher(trimmed).matches()) {
                    if (needsItem) throw lineError(header, "這個日期下面還沒有行程。");
                    day = parseDate(trimmed);
                    previous = null;
                    header = i + 1;
                    needsItem = true;
                    continue;
                }

                if (day == null) throw new IllegalArgumentException("請先輸入日期，例如 2026-12-01。");
                if (trimmed.startsWith(UNSCHEDULED + " ")) {
                    int first = line.indexOf(trimmed) + UNSCHEDULED.length();
                    PlanActual.Annotation record = PlanActual.parseSuffix(original.substring(first), day, 0);
                    items.add(unscheduled(day, record.title, record.actual));
                    needsItem = false;
                    continue;
                }
                PlanActual.Annotation record = PlanActual.recordFirst(original, day, 0);
                if (record != null) {
                    items.add(unscheduled(day, record.title, record.actual));
                    needsItem = false;
                    continue;
                }
                Matcher entry = START.matcher(line);
                if (!entry.lookingAt()) {
                    record = PlanActual.parseSuffix(original, day, 0);
                    if (record.actual == null) {
                        throw new IllegalArgumentException("請用「09:00 做什麼事」或「未排定 事項｜完成 09:00」的格式。");
                    }
                    items.add(unscheduled(day, record.title, record.actual));
                    needsItem = false;
                    continue;
                }
                boolean explicitNextDay = entry.group(1) != null;
                int start = parseTime(entry.group(2), false);
                int titleStart = entry.end();
                int end = NO_END;
                Matcher range = END.matcher(line).region(titleStart, line.length());
                String endDay = null;
                if (range.lookingAt()) {
                    end = parseTime(range.group(2), true);
                    endDay = range.group(1);
                    if (endDay != null && end >= start) {
                        throw new IllegalArgumentException("標示隔天的結束時間須早於開始時間，例如 23:00-隔天 01:00。");
                    }
                    titleStart = range.end();
                } else if (INCOMPLETE_RANGE.matcher(line).region(titleStart, line.length()).lookingAt()) {
                    throw new IllegalArgumentException("時段分隔符號後請填有效的結束時間。");
                }
                checkRange(start, end);
                boolean startsNextDay = explicitNextDay || (previous != null && previous.startsNextDay);
                // Keep the plan under its date header and use the actual date for the alarm.
                if (!explicitNextDay && previous != null && start < previous.start
                        && (previous.endsNextDay() || rollsPastMidnight(previous.start, start))) {
                    if (previous.startsNextDay) {
                        throw new IllegalArgumentException("請另寫日期開始下一組跨午夜的行程。");
                    }
                    startsNextDay = true;
                }
                if ("再隔天".equals(endDay) && !startsNextDay) {
                    throw new IllegalArgumentException("「再隔天」適用於從隔天開始且又跨午夜的時段。");
                }
                while (titleStart < line.length() && line.charAt(titleStart) == ' ') titleStart++;
                if (titleStart < line.length() && ",、".indexOf(line.charAt(titleStart)) >= 0) titleStart++;
                String title = original.substring(titleStart);
                LocalDate scheduledDay = startsNextDay ? day.plusDays(1) : day;
                int following = PlanActual.followingRecord(title);
                PlanActual.Annotation annotation = following < 0 ? null :
                        PlanActual.parseSuffix(title.substring(0, following), scheduledDay, start);
                PlanActual.Annotation extra = null;
                if (annotation != null && annotation.actual != null && annotation.actual.end != null) {
                    LocalDateTime last = annotation.actual.end;
                    extra = PlanActual.recordFirst(title.substring(following), last.toLocalDate(),
                            last.getHour() * 60 + last.getMinute());
                }
                if (extra == null) annotation = PlanActual.parseSuffix(title, scheduledDay, start);
                Item current = new Item(day, start, end, requireTitle(annotation.title), startsNextDay, annotation.actual);
                items.add(current);
                if (extra != null) items.add(unscheduled(day, extra.title, extra.actual));
                previous = current;
                needsItem = false;
            } catch (LineError e) {
                throw e;
            } catch (IllegalArgumentException e) {
                throw lineError(i + 1, e.getMessage());
            }
        }
        if (needsItem) throw lineError(header, "這個日期下面還沒有行程。");
        if (items.isEmpty()) {
            throw new IllegalArgumentException(defaultDay == null
                    ? "請輸入日期和至少一筆行程。" : "請輸入至少一筆行程。");
        }
        return items;
    }

    static LocalDate parseDate(String input) {
        String normalized = normalizeSyntax(input).trim();
        if (DATE_LINE.matcher(normalized).matches()) {
            try {
                String date = normalized.replaceAll("\\s+", "").replaceAll("[/.年月–—]", "-").replace("日", "");
                LocalDate day = LocalDate.parse(date, DATE);
                if (day.getYear() >= 1) return day;
            } catch (java.time.DateTimeException ignored) {
                // Return a date error in the app's language.
            }
        }
        throw new IllegalArgumentException("請輸入有效日期，例如 2026-12-01。");
    }

    static Item item(LocalDate day, String from, String to, String title) {
        return item(day, from, to, title, false);
    }

    static Item item(LocalDate day, String from, String to, String title, boolean startsNextDay) {
        int start = trimSpacing(from).isEmpty() ? NO_START : parseTime(from, false);
        int end = to == null || trimSpacing(to).isEmpty() ? NO_END : parseTime(to, true);
        if (start == NO_START) {
            if (end != NO_END) throw new IllegalArgumentException("只填計畫結束時間時，也請填計畫開始時間。");
            return unscheduled(day, title, null);
        }
        checkRange(start, end);
        return new Item(day, start, end, requireTitle(title), startsNextDay);
    }

    private static Item unscheduled(LocalDate day, String title, PlanActual actual) {
        return new Item(day, NO_START, NO_END, requireTitle(title), false, actual);
    }

    private static void checkRange(int start, int end) {
        if (start == end) throw new IllegalArgumentException("開始和結束時間需要不同。");
    }

    private static String requireTitle(String title) {
        String cleanTitle = trimSpacing(title);
        if (cleanTitle.isEmpty()) throw new IllegalArgumentException("請填寫要做的事。");
        return cleanTitle;
    }

    static String formatTime(int minutes) {
        return String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60);
    }

    static LocalDateTime completionTime(String day, String time, boolean end) {
        return normalizeSyntax(time).trim().isEmpty() ? null : parseDate(day).atStartOfDay().plusMinutes(parseTime(time, end));
    }

    static boolean rollsPastMidnight(int from, int to) {
        return from >= 18 * 60 && to < 6 * 60;
    }

    static String formatCompletion(LocalDateTime timestamp) {
        return COMPLETION.format(timestamp);
    }

    static int parseTime(String input, boolean end) {
        Matcher m = TIME.matcher(normalizeSyntax(input).trim());
        if (m.matches()) {
            int hour = Integer.parseInt(m.group(1));
            String digits = m.group(2) == null ? m.group(3) : m.group(2);
            int minute = digits == null ? 0 : Integer.parseInt(digits);
            if ((hour < 24 && minute < 60) || (end && hour == 24 && minute == 0)) {
                return hour * 60 + minute;
            }
        }
        throw new IllegalArgumentException(end
                ? "結束時間請填 00:00 到 24:00。"
                : "開始時間請填 00:00 到 23:59。");
    }

    static String normalizeSyntax(String line) {
        StringBuilder normalized = new StringBuilder(line.length());
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c >= '\uFF01' && c <= '\uFF5E') normalized.append((char) (c - 0xFEE0));
            else if (c == '∶' || c == '﹕') normalized.append(':');
            else if (c == '﹔') normalized.append(';');
            else if (c == '﹣') normalized.append('-');
            else normalized.append(isSpacing(c) ? ' ' : c);
        }
        return normalized.toString();
    }

    private static boolean isSpacing(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\uFEFF' || c == '\u200B';
    }

    static String trimSpacing(String text) {
        int first = 0;
        int end = text.length();
        while (first < end && isSpacing(text.charAt(first))) first++;
        while (end > first && isSpacing(text.charAt(end - 1))) end--;
        return text.substring(first, end);
    }

    private static LineError lineError(int line, String message) {
        return new LineError("第 " + line + " 行：" + message);
    }

    private static final class LineError extends IllegalArgumentException {
        LineError(String message) {
            super(message);
        }
    }
}
