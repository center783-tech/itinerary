package app.itinerary;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** 把真正會連到 Google/Mozilla/Apple 的傳送器換成記錄用的(它本身就是 PushSender,所以依型別注入也會拿到它)。 */
@TestConfiguration
public class PushTestConfig {

    @Bean
    @Primary
    RecordingPushSender recordingPushSender() {
        return new RecordingPushSender();
    }
}
