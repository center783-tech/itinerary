package app.itinerary.user;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AdminRecoveryCodeRepository extends JpaRepository<AdminRecoveryCode, Long> {

    List<AdminRecoveryCode> findByUserIdAndUsedAtIsNull(Long userId);

    long countByUserIdAndUsedAtIsNull(Long userId);

    void deleteByUserId(Long userId);
}
