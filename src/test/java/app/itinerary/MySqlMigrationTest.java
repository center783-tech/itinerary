package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;

import app.itinerary.user.AppUser;
import app.itinerary.user.UserService;
import app.itinerary.calendar.CalendarService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** Runs the Flyway migrations against a real MySQL. Skipped when Docker is not available. */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class MySqlMigrationTest {

    @Container
    @ServiceConnection
    static MySQLContainer mysql = new MySQLContainer("mysql:8.4");

    @Autowired UserService userService;
    @Autowired CalendarService calendarService;

    @Test
    void registersUserOnRealMySql() {
        AppUser user = userService.register("mysql@example.com", "secret-pass", "中文名稱");

        assertThat(calendarService.calendarList(user.getId()))
                .singleElement()
                .satisfies(m -> assertThat(m.getCalendar().getName()).isEqualTo("中文名稱"));
    }
}
