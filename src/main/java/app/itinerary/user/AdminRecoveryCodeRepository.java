package app.itinerary.user;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AdminRecoveryCodeRepository extends JpaRepository<AdminRecoveryCode, Long> {

    List<AdminRecoveryCode> findByUserIdAndUsedAtIsNull(Long userId);

    long countByUserIdAndUsedAtIsNull(Long userId);

    void deleteByUserId(Long userId);

    /** 把這組復原碼標成已使用,只有還沒用過才會成功(回傳改到的列數:1 成功、0 已被用掉)。 */
    @Modifying
    @Query("update AdminRecoveryCode c set c.usedAt = :when where c.id = :id and c.userId = :userId and c.usedAt is null")
    int markUsedIfUnused(@Param("id") Long id, @Param("userId") Long userId, @Param("when") Instant when);
}
