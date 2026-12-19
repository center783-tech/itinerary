package app.itinerary.push;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PushSubscriptionRepository extends JpaRepository<PushSubscription, Long> {

    @Query("select s from PushSubscription s where s.user.id = :userId order by s.id")
    List<PushSubscription> findByUserId(Long userId);

    Optional<PushSubscription> findByEndpointHash(String endpointHash);

    long countByUserId(Long userId);

    /** 至少有一個推播訂閱的使用者,提醒排程只需要處理這些人。 */
    @Query("select distinct s.user.id from PushSubscription s")
    List<Long> findSubscribedUserIds();
}
