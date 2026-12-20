package app.itinerary.booking;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BookingPageColorRepository extends JpaRepository<BookingPageColor, Long> {

    List<BookingPageColor> findByUserId(Long userId);

    Optional<BookingPageColor> findByPageIdAndUserId(Long pageId, Long userId);
}
