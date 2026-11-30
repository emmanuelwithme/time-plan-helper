package tw.dayplan.reminder;

import java.util.Collection;
import java.util.Locale;

final class PlanProgress {
    static final PlanProgress EMPTY = new PlanProgress(0, 0);

    final int total;
    final int completed;

    PlanProgress(int total, int completed) {
        this.total = total;
        this.completed = completed;
    }

    boolean hasTasks() {
        return total > 0;
    }

    double score() {
        return hasTasks() ? 100.0 * completed / total : Double.NaN;
    }

    String scoreLabel() {
        return scoreLabel(score());
    }

    static String scoreLabel(double score) {
        return Double.isNaN(score) ? "—" : format(score) + " 分";
    }

    String changeFrom(PlanProgress previous, boolean today) {
        if (!hasTasks() || !previous.hasTasks()) return "兩天都有行程時會顯示分數比較";
        String dayLabel = today ? "昨天" : "前一天";
        long difference = Math.round((score() - previous.score()) * 10);
        if (difference == 0) return "和" + dayLabel + "持平";
        String change = difference > 0 ? "進步 " : "少了 ";
        return "比" + dayLabel + change + format(Math.abs(difference) / 10.0) + " 個百分點";
    }

    static double average(Collection<PlanProgress> days) {
        double sum = 0;
        int count = 0;
        for (PlanProgress day : days) {
            if (day.hasTasks()) {
                sum += day.score();
                count++;
            }
        }
        return count == 0 ? Double.NaN : sum / count;
    }

    static String format(double value) {
        long tenths = Math.round(value * 10);
        if (tenths % 10 == 0) return Long.toString(tenths / 10);
        return String.format(Locale.TAIWAN, "%.1f", tenths / 10.0);
    }
}
