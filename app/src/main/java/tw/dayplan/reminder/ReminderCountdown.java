package tw.dayplan.reminder;

import java.util.Locale;

final class ReminderCountdown {
    enum Phase {
        REMAINING("剩餘時間", 0xFF7EF6D3, 0xFF176C5C, 0xFF102B34),
        ENDING_SOON("即將到時", 0xFFFFC367, 0xFF974B15, 0xFF3A231B),
        DUE("時間到", 0xFFFF849E, 0xFFA92B49, 0xFF3E1830),
        LATE("已超時", 0xFFFF849E, 0xFFA92B49, 0xFF3E1830);

        final String label;
        final int accent;
        final int backdropTop;
        final int backdropBottom;

        Phase(String label, int accent, int backdropTop, int backdropBottom) {
            this.label = label;
            this.accent = accent;
            this.backdropTop = backdropTop;
            this.backdropBottom = backdropBottom;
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
