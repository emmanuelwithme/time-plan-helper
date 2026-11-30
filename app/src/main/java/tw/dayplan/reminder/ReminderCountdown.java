package tw.dayplan.reminder;

import java.util.Locale;

final class ReminderCountdown {
    enum Phase {
        REMAINING("剩餘時間", 0xFF7EF6D3),
        ENDING_SOON("即將到時", 0xFFFFC367),
        DUE("時間到", 0xFFFF849E),
        LATE("已超時", 0xFFFF849E);

        final String label;
        final int accent;

        Phase(String label, int accent) {
            this.label = label;
            this.accent = accent;
        }
    }

    static Phase phase(long remainingMillis) {
        if (remainingMillis >= 5 * 60_000L) return Phase.REMAINING;
        if (remainingMillis > 0) return Phase.ENDING_SOON;
        return remainingMillis > -1_000L ? Phase.DUE : Phase.LATE;
    }

    static String format(long remainingMillis) {
        // Round up while counting down so the display reaches zero at the deadline.
        long seconds = remainingMillis > 0 ? (remainingMillis + 999L) / 1_000L
                : -remainingMillis / 1_000L;
        long hours = seconds / 3_600;
        long minutes = seconds / 60 % 60;
        long remainder = seconds % 60;
        return hours == 0 ? String.format(Locale.ROOT, "%02d:%02d", minutes, remainder)
                : String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, remainder);
    }
}
