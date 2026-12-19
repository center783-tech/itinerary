package app.itinerary.booking;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface BookingPageEditorRepository extends JpaRepository<BookingPageEditor, Long> {

    @Query("select e from BookingPageEditor e join fetch e.user where e.page.id = :pageId order by e.id")
    List<BookingPageEditor> findByPageWithUser(Long pageId);

    @Query("select count(e) > 0 from BookingPageEditor e where e.page.id = :pageId and e.user.id = :userId")
    boolean isEditor(Long pageId, Long userId);

    @Query("select e from BookingPageEditor e where e.page.id = :pageId and e.user.id = :userId")
    Optional<BookingPageEditor> find(Long pageId, Long userId);
}
