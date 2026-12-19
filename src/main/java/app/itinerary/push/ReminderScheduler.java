package app.itinerary.push;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每分鐘檢查一次要不要發提醒。測試時用 itinerary.reminders.enabled=false 關掉,避免背景執行緒干擾。 */
@Component
@ConditionalOnProperty(name = "itinerary.reminders.enabled", havingValue = "true", matchIfMissing = true)
class ReminderScheduler {

    private static final Logger log = LoggerFactory.getLogger(ReminderScheduler.class);

    private final ReminderService reminders;

    ReminderScheduler(ReminderService reminders) {
        this.reminders = reminders;
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 60_000)
    void run() {
        try {
            reminders.tick();
        } catch (RuntimeException e) {
            // 一輪失敗不能讓排程停掉,下一分鐘再試。
            log.warn("提醒排程失敗", e);
        }
    }
}