package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;

import app.itinerary.security.Totp;
import app.itinerary.user.AppUserRepository;
import app.itinerary.user.TotpService;
import app.itinerary.user.UserRole;
import app.itinerary.user.UserService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** 同一組驗證碼或復原碼同時送出多次,只能有一次通過(一次性碼不能被並行重放)。 */
@SpringBootTest
@ActiveProfiles("test")
class TotpConcurrencyTest {

    private static final int THREADS = 8;
    private static final int ROUNDS = 15;

    @Autowired UserService accounts;
    @Autowired AppUserRepository users;
    @Autowired TotpService totp;

    private record Admin(Long id, String secret, List<String> recoveryCodes) {}

    private Admin newAdmin(String email) {
        TestAccounts.create(accounts, email, "管理員", UserRole.ADMIN);
        Long id = users.findByEmailIgnoreCase(email).orElseThrow().getId();
        String secret = Totp.newSecret();
        List<String> recovery = totp.enable(id, secret, Totp.code(secret, Totp.stepAt(Instant.now())));
        return new Admin(id, secret, recovery);
    }

    /** 所有執行緒同時送出同一個輸入,回傳通過的次數。 */
    private int submitTogether(Long userId, String input) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            CyclicBarrier start = new CyclicBarrier(THREADS);
            List<Future<TotpService.Result>> results = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return totp.verify(userId, input);
                }));
            }
            int accepted = 0;
            for (Future<TotpService.Result> result : results) {
                if (result.get() == TotpService.Result.OK) {
                    accepted++;
                }
            }
            return accepted;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aTotpCodeSubmittedAtTheSameTimeIsAcceptedOnce() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Admin admin = newAdmin("conc.totp" + round + "@example.com");
            // 啟用時用掉了目前這一步,下一步的碼還在容許的時間窗內,而且沒用過
            String code = Totp.code(admin.secret(), Totp.stepAt(Instant.now()) + 1);
            assertThat(submitTogether(admin.id(), code)).as("第 " + round + " 輪").isEqualTo(1);
        }
    }

    @Test
    void aRecoveryCodeSubmittedAtTheSameTimeIsAcceptedOnce() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Admin admin = newAdmin("conc.recovery" + round + "@example.com");
            assertThat(submitTogether(admin.id(), admin.recoveryCodes().get(0))).as("第 " + round + " 輪").isEqualTo(1);
        }
    }
}
