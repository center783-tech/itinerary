package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.mysql.MySQLContainer;

/**
 * V5 把舊的「長時段 + 統一時長」資料改成「一個個預約點」。這裡先照舊格式(V4)放資料,
 * 再跑遷移,確認既有預約頁的預約者看到的時段完全沒變。
 */
class BookingPointsMigrationTest {

    private static final String H2_URL = "jdbc:h2:mem:booking_points_migration;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";

    private static void run(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    private static long insertAndGetId(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.executeUpdate(sql, Statement.RETURN_GENERATED_KEYS);
            try (ResultSet keys = s.getGeneratedKeys()) {
                keys.next();
                return keys.getLong(1);
            }
        }
    }

    private static List<String> windows(Connection c, long pageId) throws SQLException {
        List<String> rows = new ArrayList<>();
        try (Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT day_of_week, start_time, end_time FROM booking_window WHERE page_id = "
                     + pageId + " ORDER BY day_of_week, start_time")) {
            while (rs.next()) {
                rows.add(rs.getInt(1) + " " + rs.getTime(2).toLocalTime() + "-" + rs.getTime(3).toLocalTime());
            }
        }
        return rows;
    }

    @Test
    void migratesOnH2() throws Exception {
        checkMigration(H2_URL, "sa", "");
    }

    /** 同一份檢查在真正的 MySQL 上再跑一次:資料遷移用到的 SQL 在 MySQL 與 H2 之間不一定相同。沒有 Docker 就略過。 */
    @Test
    void migratesOnRealMySql() throws Exception {
        Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "需要 Docker");
        try (MySQLContainer mysql = new MySQLContainer("mysql:8.4")) {
            mysql.start();
            checkMigration(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        }
    }

    private void checkMigration(String url, String user, String password) throws Exception {
        // 先只遷移到 V4,照舊格式放資料,再遷移到最新。
        Flyway.configure().dataSource(url, user, password)
                .target(MigrationVersion.fromVersion("4")).load().migrate();
        long page60;
        long page30;
        try (Connection c = DriverManager.getConnection(url, user, password)) {
            long owner = insertAndGetId(c, "INSERT INTO app_user (email, display_name, created_at) VALUES ('m@x.com', 'm', CURRENT_TIMESTAMP)");
            long calendar = insertAndGetId(c, "INSERT INTO calendar (name, color, owner_id, created_at) VALUES ('c', '#000000', " + owner + ", CURRENT_TIMESTAMP)");
            long event = insertAndGetId(c, "INSERT INTO calendar_event (calendar_id, title, start_at, end_at, time_zone, created_by, created_at) "
                    + "VALUES (" + calendar + ", 'e', '2030-06-18 01:00:00', '2030-06-18 03:00:00', 'Asia/Taipei', " + owner + ", CURRENT_TIMESTAMP)");

            page60 = insertAndGetId(c, "INSERT INTO booking_page (owner_id, calendar_id, slug, title, duration_minutes, notice_hours, days_ahead, created_at) "
                    + "VALUES (" + owner + ", " + calendar + ", 'slug60', 'p', 60, 0, 30, CURRENT_TIMESTAMP)");
            page30 = insertAndGetId(c, "INSERT INTO booking_page (owner_id, calendar_id, slug, title, duration_minutes, notice_hours, days_ahead, created_at) "
                    + "VALUES (" + owner + ", " + calendar + ", 'slug30', 'q', 30, 0, 30, CURRENT_TIMESTAMP)");

            run(c, "INSERT INTO booking_window VALUES (" + page60 + ", 1, '09:00:00', '12:00:00')"); // 3 個 60 分鐘
            run(c, "INSERT INTO booking_window VALUES (" + page60 + ", 2, '13:00:00', '14:30:00')"); // 1 個,零頭 30 分鐘丟掉
            run(c, "INSERT INTO booking_window VALUES (" + page60 + ", 4, '09:00:00', '09:30:00')"); // 不足 60 分鐘,本來就沒有時段
            run(c, "INSERT INTO booking_window VALUES (" + page30 + ", 3, '10:00:00', '11:00:00')"); // 2 個 30 分鐘

            // 舊版的連續預約:兩個小時(2 個時段)與一個小時(1 個時段)。
            run(c, "INSERT INTO booking (page_id, event_id, start_at, end_at, booker_name, booker_email, cancel_token, created_at) "
                    + "VALUES (" + page60 + ", " + event + ", '2030-06-18 01:00:00', '2030-06-18 03:00:00', 'a', 'a@x.com', 'token-two-hours', CURRENT_TIMESTAMP)");
            run(c, "INSERT INTO booking (page_id, event_id, start_at, end_at, booker_name, booker_email, cancel_token, created_at) "
                    + "VALUES (" + page60 + ", " + event + ", '2030-06-18 05:00:00', '2030-06-18 06:00:00', 'b', 'b@x.com', 'token-one-hour', CURRENT_TIMESTAMP)");
        }

        // 不指定目標版本就是跑到最新(包含 V5)。
        Flyway.configure().dataSource(url, user, password).load().migrate();

        try (Connection c = DriverManager.getConnection(url, user, password)) {
            assertThat(windows(c, page60)).containsExactly("1 09:00-10:00", "1 10:00-11:00", "1 11:00-12:00", "2 13:00-14:00");
            assertThat(windows(c, page30)).containsExactly("3 10:00-10:30", "3 10:30-11:00");

            try (Statement s = c.createStatement();
                 ResultSet rs = s.executeQuery("SELECT cancel_token, slot_count FROM booking ORDER BY id")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).isEqualTo("token-two-hours");
                assertThat(rs.getInt(2)).isEqualTo(2);
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(2)).isEqualTo(1);
            }
            // 每次時長這一欄已經移除。
            assertThatThrownBy(() -> {
                try (Statement s = c.createStatement()) {
                    s.executeQuery("SELECT duration_minutes FROM booking_page");
                }
            }).isInstanceOf(SQLException.class);
        }
    }
}
