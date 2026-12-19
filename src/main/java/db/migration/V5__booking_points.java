package db.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Time;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * 預約頁不再有統一的「每次預約幾分鐘」,每個「開始–結束」本身就是一個預約點,所以:
 * <ol>
 *   <li>booking 加上 slot_count(一筆預約占了幾個預約點),舊資料用舊的時長反推;</li>
 *   <li>把舊的長時段依原本的時長切成一個個預約點,預約者看到的時段完全不變;</li>
 *   <li>移除 booking_page.duration_minutes。</li>
 * </ol>
 * 用 Java 而不是純 SQL,是因為「切時段」的 SQL 在 MySQL 與測試用的 H2 之間寫法不同。
 */
public class V5__booking_points extends BaseJavaMigration {

    private record Window(long pageId, int dayOfWeek, LocalTime start, LocalTime end) {
    }

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();

        Map<Long, Integer> durations = new HashMap<>();
        try (Statement s = connection.createStatement();
             ResultSet rs = s.executeQuery("SELECT id, duration_minutes FROM booking_page")) {
            while (rs.next()) {
                durations.put(rs.getLong(1), rs.getInt(2));
            }
        }

        try (Statement s = connection.createStatement()) {
            s.execute("ALTER TABLE booking ADD COLUMN slot_count INT NOT NULL DEFAULT 1");
        }
        backfillSlotCounts(connection, durations);
        splitWindows(connection, durations);

        try (Statement s = connection.createStatement()) {
            s.execute("ALTER TABLE booking_page DROP COLUMN duration_minutes");
        }
    }

    /** 一筆預約的長度 ÷ 它的預約頁的時長 = 占了幾個時段(至少 1)。 */
    private static void backfillSlotCounts(Connection connection, Map<Long, Integer> durations) throws Exception {
        try (Statement s = connection.createStatement();
             ResultSet rs = s.executeQuery("SELECT id, page_id, start_at, end_at FROM booking");
             PreparedStatement update = connection.prepareStatement("UPDATE booking SET slot_count = ? WHERE id = ?")) {
            while (rs.next()) {
                int duration = durations.getOrDefault(rs.getLong(2), 0);
                long minutes = (rs.getTimestamp(4).getTime() - rs.getTimestamp(3).getTime()) / 60_000;
                int count = duration > 0 ? (int) Math.max(1, minutes / duration) : 1;
                if (count > 1) {
                    update.setInt(1, count);
                    update.setLong(2, rs.getLong(1));
                    update.addBatch();
                }
            }
            update.executeBatch();
        }
    }

    /** 每個舊時段從開頭起每隔 duration 分鐘切一個預約點,最後不足一個的零頭丟掉(舊版本本來就不會開放)。 */
    private static void splitWindows(Connection connection, Map<Long, Integer> durations) throws Exception {
        List<Window> windows = new ArrayList<>();
        try (Statement s = connection.createStatement();
             ResultSet rs = s.executeQuery("SELECT page_id, day_of_week, start_time, end_time FROM booking_window")) {
            while (rs.next()) {
                windows.add(new Window(rs.getLong(1), rs.getInt(2), rs.getTime(3).toLocalTime(), rs.getTime(4).toLocalTime()));
            }
        }
        try (Statement s = connection.createStatement()) {
            s.execute("DELETE FROM booking_window");
        }
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO booking_window (page_id, day_of_week, start_time, end_time) VALUES (?, ?, ?, ?)")) {
            for (Window w : windows) {
                int duration = durations.getOrDefault(w.pageId(), 0);
                int startMinute = w.start().toSecondOfDay() / 60;
                int endMinute = w.end().toSecondOfDay() / 60;
                if (duration <= 0 || endMinute - startMinute < duration) {
                    continue; // 舊版本本來就切不出任何時段,不留著
                }
                for (int m = startMinute; m + duration <= endMinute; m += duration) {
                    insert.setLong(1, w.pageId());
                    insert.setInt(2, w.dayOfWeek());
                    insert.setTime(3, Time.valueOf(LocalTime.of(m / 60, m % 60)));
                    insert.setTime(4, Time.valueOf(LocalTime.of((m + duration) / 60 % 24, (m + duration) % 60)));
                    insert.addBatch();
                }
            }
            insert.executeBatch();
        }
    }
}
