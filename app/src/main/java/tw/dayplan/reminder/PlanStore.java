package tw.dayplan.reminder;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class PlanStore extends SQLiteOpenHelper {
    private static final String TABLE = "plans";
    private static PlanStore instance;

    static synchronized PlanStore get(Context context) {
        if (instance == null) instance = new PlanStore(context.getApplicationContext());
        return instance;
    }

    static final class Row {
        final long id;
        final long revision;
        final PlanText.Item item;
        final long next;
        final long last;
        final int attempts;
        final boolean attemptClosed;
        final boolean completed;
        final PlanActual actual;
        final boolean inferredStart;

        Row(Cursor c) {
            id = c.getLong(0);
            item = new PlanText.Item(LocalDate.parse(c.getString(1)),
                    c.getInt(2), c.getInt(3), c.getString(4), c.getInt(12) != 0);
            revision = c.getLong(5);
            next = c.getLong(6);
            last = c.getLong(7);
            attempts = c.getInt(8);
            attemptClosed = c.getInt(9) != 0;
            completed = c.getInt(10) != 0;
            actual = new PlanActual(timestamp(c, 13), timestamp(c, 11), completed);
            inferredStart = c.getInt(14) != 0;
        }

        private static LocalDateTime timestamp(Cursor cursor, int column) {
            return cursor.isNull(column) ? null : LocalDateTime.parse(cursor.getString(column));
        }
    }

    private PlanStore(Context context) {
        super(context, "dayplan.db", null, 6);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE plans (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "day TEXT NOT NULL, start INTEGER NOT NULL, end INTEGER NOT NULL, title TEXT NOT NULL, " +
                "revision INTEGER NOT NULL DEFAULT 1, next_alarm INTEGER NOT NULL DEFAULT 0, " +
                "last_alarm INTEGER NOT NULL DEFAULT 0, attempts INTEGER NOT NULL DEFAULT 0, " +
                "dismissed INTEGER NOT NULL DEFAULT 0, completed INTEGER NOT NULL DEFAULT 0, completed_at TEXT, " +
                "starts_next_day INTEGER NOT NULL DEFAULT 0, actual_start_at TEXT, " +
                "actual_start_inferred INTEGER NOT NULL DEFAULT 0)");
        indexForDay(db);
        db.execSQL("CREATE INDEX plans_by_alarm ON plans(next_alarm)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("UPDATE plans SET next_alarm=last_alarm+? WHERE attempts>0 AND dismissed=0 " +
                    "AND last_alarm>0 AND next_alarm>last_alarm+?",
                    new Object[]{Reminders.INTERVAL, Reminders.INTERVAL});
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE plans ADD COLUMN completed INTEGER NOT NULL DEFAULT 0");
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE plans ADD COLUMN completed_at TEXT");
            db.execSQL("ALTER TABLE plans ADD COLUMN starts_next_day INTEGER NOT NULL DEFAULT 0");
            db.execSQL("DROP INDEX IF EXISTS plans_by_day");
            indexForDay(db);
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE plans ADD COLUMN actual_start_at TEXT");
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE plans ADD COLUMN actual_start_inferred INTEGER NOT NULL DEFAULT 0");
        }
    }

    private static void indexForDay(SQLiteDatabase db) {
        db.execSQL("CREATE INDEX plans_by_day ON plans(day, starts_next_day, start, id)");
    }

    void add(List<PlanText.Item> items, long now) {
        SQLiteDatabase db = getWritableDatabase();
        ZoneId zone = ZoneId.systemDefault();
        db.beginTransaction();
        try {
            for (PlanText.Item item : items) {
                ContentValues values = fields(item);
                if (item.actual != null) writeActual(values, item.actual, false);
                resetReminder(values, item, now, zone);
                db.insertOrThrow(TABLE, null, values);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void edit(long id, PlanText.Item item, long now) {
        Row old = getRow(id);
        if (old == null) return;
        ContentValues values = fields(item);
        if (!old.item.sameStart(item)) {
            values.put("revision", old.revision + 1);
            resetReminder(values, item, now, ZoneId.systemDefault());
        }
        getWritableDatabase().update(TABLE, values, "id=?", args(id));
    }

    void delete(long id) {
        getWritableDatabase().delete(TABLE, "id=?", args(id));
    }

    Row getRow(long id) {
        List<Row> rows = query("id=?", args(id), null);
        return rows.isEmpty() ? null : rows.get(0);
    }

    List<Row> list(LocalDate day) {
        return query("day=?", new String[]{day.toString()}, "start < 0, starts_next_day, start, id");
    }

    void setCompleted(long id, boolean completed) {
        LocalDateTime end = completed ? LocalDateTime.now() : null;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransactionNonExclusive();
        try {
            Row row = getRow(id);
            if (row != null && row.completed != completed) {
                LocalDateTime start = row.inferredStart ? null : row.actual.start;
                boolean inferred = false;
                if (completed && row.item.hasEnd() && start == null) {
                    LocalDateTime previous = previousCompletion(db, row);
                    if (previous != null && !previous.isAfter(end)) {
                        start = previous;
                        inferred = true;
                    }
                }
                updateActual(db, id, new PlanActual(start, end, completed), inferred);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void setActual(long id, PlanActual actual) {
        updateActual(getWritableDatabase(), id, actual, false);
    }

    private static LocalDateTime previousCompletion(SQLiteDatabase db, Row row) {
        // Use the same ordering as the visible list, including events after midnight and tied start times.
        String[] before = {row.item.day.toString(), row.item.startsNextDay ? "1" : "0",
                Integer.toString(row.item.start), Long.toString(row.id)};
        try (Cursor cursor = db.rawQuery("SELECT completed_at FROM plans WHERE day=? AND start>=0 " +
                "AND (starts_next_day, start, id) < (?, ?, ?) " +
                "ORDER BY starts_next_day DESC, start DESC, id DESC LIMIT 1", before)) {
            return cursor.moveToFirst() ? Row.timestamp(cursor, 0) : null;
        }
    }

    private static void updateActual(SQLiteDatabase db, long id, PlanActual actual, boolean inferred) {
        ContentValues values = new ContentValues();
        writeActual(values, actual, inferred);
        db.update(TABLE, values, "id=?", args(id));
    }

    private static void writeActual(ContentValues values, PlanActual actual, boolean inferred) {
        values.put("completed", actual.completed ? 1 : 0);
        values.put("actual_start_at", storedTimestamp(actual.start));
        values.put("completed_at", storedTimestamp(actual.end));
        values.put("actual_start_inferred", inferred ? 1 : 0);
    }

    private static String storedTimestamp(LocalDateTime time) {
        return time == null ? null : time.withSecond(0).withNano(0).toString();
    }

    PlanProgress progress(LocalDate day) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*), COALESCE(SUM(completed), 0) FROM plans WHERE day=?",
                new String[]{day.toString()})) {
            return c.moveToFirst() ? new PlanProgress(c.getInt(0), c.getInt(1)) : PlanProgress.EMPTY;
        }
    }

    Map<LocalDate, PlanProgress> dailyProgress(LocalDate first, LocalDate last) {
        Map<LocalDate, PlanProgress> byDay = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT day, COUNT(*), SUM(completed) FROM plans WHERE day BETWEEN ? AND ? GROUP BY day",
                new String[]{first.toString(), last.toString()})) {
            while (c.moveToNext()) {
                byDay.put(LocalDate.parse(c.getString(0)), new PlanProgress(c.getInt(1), c.getInt(2)));
            }
        }
        return byDay;
    }

    List<Row> due(long now) {
        return query("completed=0 AND next_alarm > 0 AND next_alarm <= ?", args(now), "next_alarm, id");
    }

    Row currentTaskAt(long now, ZoneId zone) {
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        // A plan on the prior page can start the next day and itself run past midnight.
        List<Row> candidates = query("completed=0 AND start>=0 AND day BETWEEN ? AND ?",
                new String[]{today.minusDays(2).toString(), today.toString()}, "id");
        Row current = null;
        long currentStart = Long.MIN_VALUE;
        for (Row row : candidates) {
            long start = row.item.startMillis(zone);
            long end = row.item.hasEnd() ? row.item.endMillis(zone) : start + Reminders.INTERVAL;
            if (start > currentStart && start <= now && now < end) {
                current = row;
                currentStart = start;
            }
        }
        return current;
    }

    List<Row> recentReminders(long since) {
        return query("completed=0 AND dismissed=0 AND last_alarm >= ?", args(since), "last_alarm DESC, day, start, id");
    }

    long nextAlarm() {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT next_alarm FROM plans WHERE completed=0 AND next_alarm>0 ORDER BY next_alarm LIMIT 1", null)) {
            return c.moveToFirst() ? c.getLong(0) : 0L;
        }
    }

    long nextRetry() {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT next_alarm FROM plans WHERE completed=0 AND next_alarm>0 AND attempts>0 ORDER BY next_alarm LIMIT 1",
                null)) {
            return c.moveToFirst() ? c.getLong(0) : 0L;
        }
    }

    void rebaseFirstReminders() {
        ZoneId zone = ZoneId.systemDefault();
        for (Row row : query("next_alarm > 0 AND attempts=0", null, null)) {
            ContentValues values = new ContentValues();
            values.put("next_alarm", Math.max(1L, row.item.startMillis(zone)));
            getWritableDatabase().update(TABLE, values, "id=?", args(row.id));
        }
    }

    boolean recordAttempt(Row row, long now, long next) {
        ContentValues values = new ContentValues();
        values.put("attempts", row.attempts + 1);
        values.put("last_alarm", now);
        values.put("next_alarm", next);
        values.put("dismissed", 0);
        return getWritableDatabase().update(TABLE, values,
                "id=? AND revision=? AND next_alarm=? AND attempts=?",
                args(row.id, row.revision, row.next, row.attempts)) != 0;
    }

    void expire(Row row) {
        ContentValues values = new ContentValues();
        values.put("next_alarm", 0);
        getWritableDatabase().update(TABLE, values, "id=? AND revision=? AND next_alarm=?",
                args(row.id, row.revision, row.next));
    }

    boolean closeAttempt(long id, long revision, int attempt) {
        if (attempt < 1) return false;
        ContentValues values = new ContentValues();
        values.put("dismissed", 1);
        return getWritableDatabase().update(TABLE, values,
                "id=? AND revision=? AND attempts=? AND dismissed=0", args(id, revision, attempt)) != 0;
    }

    private List<Row> query(String where, String[] params, String order) {
        List<Row> rows = new ArrayList<>();
        String[] columns = {"id", "day", "start", "end", "title",
                "revision", "next_alarm", "last_alarm", "attempts", "dismissed", "completed", "completed_at",
                "starts_next_day", "actual_start_at", "actual_start_inferred"};
        try (Cursor c = getReadableDatabase().query(TABLE, columns, where, params, null, null, order)) {
            while (c.moveToNext()) rows.add(new Row(c));
        }
        return rows;
    }

    private static ContentValues fields(PlanText.Item item) {
        ContentValues values = new ContentValues();
        values.put("day", item.day.toString());
        values.put("start", item.start);
        values.put("end", item.end);
        values.put("title", item.title);
        values.put("starts_next_day", item.startsNextDay ? 1 : 0);
        return values;
    }

    private static void resetReminder(ContentValues values, PlanText.Item item, long now, ZoneId zone) {
        long trigger = item.hasPlannedStart() ? item.startMillis(zone) : 0L;
        long currentMinute = now - Math.floorMod(now, 60_000L);
        values.put("next_alarm", item.hasPlannedStart() && trigger >= currentMinute ? trigger : 0L);
        values.put("last_alarm", 0);
        values.put("attempts", 0);
        values.put("dismissed", 0);
    }

    private static String[] args(long... values) {
        String[] strings = new String[values.length];
        for (int i = 0; i < values.length; i++) strings[i] = Long.toString(values[i]);
        return strings;
    }
}
