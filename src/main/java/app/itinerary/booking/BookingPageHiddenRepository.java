package app.itinerary.booking;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface BookingPageHiddenRepository extends JpaRepository<BookingPageHidden, Long> {

    @Query("select h.pageId from BookingPageHidden h where h.userId = :userId")
    List<Long> pageIdsHiddenBy(Long userId);

    Optional<BookingPageHidden> findByPageIdAndUserId(Long pageId, Long userId);
}
