package app.itinerary;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import java.time.Clock;
import java.time.ZoneId;

@SpringBootApplication
@EnableScheduling
public class ItineraryApplication {

    /** The one zone every date and time in the app is read and shown in. */
    @Bean
    ZoneId appZone() {
        return ZoneId.of("Asia/Taipei");
    }

    /** The one source of "now", so rules about the past can be tested with a fixed clock. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    public static void main(String[] args) {
        SpringApplication.run(ItineraryApplication.class, args);
    }
}
