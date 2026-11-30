package tw.dayplan.reminder;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class ScoreReport {
    final ScorePeriod period;
    final LocalDate first;
    final LocalDate last;
    final List<Double> scores;
    final double average;
    final int todayIndex;

    ScoreReport(PlanStore store, ScorePeriod period, LocalDate anchor, LocalDate today) {
        this.period = period;
        first = period.first(anchor);
        last = period.last(anchor, first);
        LocalDate through = last.isBefore(today) ? last : today;
        Map<LocalDate, PlanProgress> days = store.dailyProgress(first, through);
        int count = index(last) + 1;
        List<List<PlanProgress>> groups = new ArrayList<>(count);
        for (int i = 0; i < count; i++) groups.add(new ArrayList<>());
        for (Map.Entry<LocalDate, PlanProgress> day : days.entrySet()) {
            groups.get(index(day.getKey())).add(day.getValue());
        }

        scores = new ArrayList<>(count);
        for (List<PlanProgress> group : groups) scores.add(PlanProgress.average(group));
        average = PlanProgress.average(days.values());
        todayIndex = !today.isBefore(first) && !today.isAfter(last) ? index(today) : -1;
    }

    LocalDate pointDate(int index) {
        return first.plus(index, period.unit);
    }

    private int index(LocalDate date) {
        return (int) period.unit.between(first, date);
    }
}
