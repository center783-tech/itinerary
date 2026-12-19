package app.itinerary.push;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface SentReminderRepository extends JpaRepository<SentReminder, Long> {

    boolean existsByUserIdAndEventIdAndOccurrenceStart(Long userId, Long eventId, Instant occurrenceStart);

    /** 場次已經過去很久的紀錄不會再用到,定期清掉,表才不會一直長大。 */
    @Transactional
    @Modifying
    @Query("delete from SentReminder s where s.occurrenceStart < :before")
    int deleteOlderThan(Instant before);
}