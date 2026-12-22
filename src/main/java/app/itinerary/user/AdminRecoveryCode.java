package app.itinerary.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** 管理員雙重驗證的一次性復原碼,只存雜湊;用過就標記時間,不能再用。 */
@Entity
@Table(name = "admin_recovery_code")
public class AdminRecoveryCode {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "code_hash", nullable = false)
    private String codeHash;

    @Column(name = "used_at")
    private Instant usedAt;

    protected AdminRecoveryCode() {
    }

    public AdminRecoveryCode(Long userId, String codeHash) {
        this.userId = userId;
        this.codeHash = codeHash;
    }

    public String getCodeHash() { return codeHash; }
    public void markUsed(Instant when) { this.usedAt = when; }
}
