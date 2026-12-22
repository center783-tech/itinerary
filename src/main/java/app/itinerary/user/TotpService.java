package app.itinerary.user;

import app.itinerary.security.Totp;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * 管理員的雙重驗證(TOTP + 一次性復原碼)。只有管理員能啟用;一般使用者不需要。
 * 連續輸錯 {@link #MAX_FAILURES} 次會鎖住該帳號的第二步驗證 {@link #LOCK},鎖定與次數存在資料庫,
 * 換 session 或換瀏覽器重試也不會重新計算。
 */
@Service
public class TotpService {

    public static final int MAX_FAILURES = 5;
    public static final Duration LOCK = Duration.ofMinutes(15);
    public static final int RECOVERY_CODES = 10;
    private static final int RECOVERY_LENGTH = 10;
    /** 沒有容易看錯的字(0/O、1/I)。 */
    private static final String RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    public enum Result { OK, WRONG, LOCKED }

    private final AppUserRepository users;
    private final AdminRecoveryCodeRepository recoveryCodes;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public TotpService(AppUserRepository users, AdminRecoveryCodeRepository recoveryCodes,
                       PasswordEncoder passwordEncoder, Clock clock) {
        this.users = users;
        this.recoveryCodes = recoveryCodes;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public boolean isEnabled(Long userId) {
        return users.findById(userId).map(AppUser::isTotpEnabled).orElse(false);
    }

    @Transactional(readOnly = true)
    public long recoveryCodesLeft(Long userId) {
        return recoveryCodes.countByUserIdAndUsedAtIsNull(userId);
    }

    /** 用管理員剛掃描的密鑰和第一組驗證碼確認設定正確後才啟用;回傳這一次顯示的復原碼。 */
    @Transactional
    public List<String> enable(Long adminId, String secret, String code) {
        AppUser user = requireAdmin(adminId);
        if (user.isTotpEnabled()) {
            throw new IllegalArgumentException("雙重驗證已經啟用");
        }
        long step = Totp.matchingStep(secret, code, clock.instant(), -1);
        if (step < 0) {
            throw new IllegalArgumentException("驗證碼不正確,請確認手機時間正確後再試一次");
        }
        user.enableTotp(secret, step);
        return newRecoveryCodes(user.getId());
    }

    /**
     * 換一組新的復原碼(舊的全部作廢):要同時輸入密碼和目前的驗證碼(或復原碼)。
     * 雙重驗證是強制的,所以沒有「關閉」功能;復原碼快用完時用這個補。
     */
    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public List<String> regenerateRecoveryCodes(Long adminId, String password, String code) {
        // 密碼與復原碼的 bcrypt 比對很慢,先在鎖外做完(見 verify)。密碼雜湊用只讀欄位的查詢拿,
        // 不先載入使用者實體,否則下面鎖住時拿到的會是這個交易裡快取的舊資料。
        String passwordHash = users.passwordHashOf(adminId).orElse(null);
        boolean passwordOk = passwordHash != null
                && passwordEncoder.matches(password == null ? "" : password, passwordHash);
        Long recoveryId = matchingRecoveryCode(adminId, code);

        // 這裡也會用掉一次性碼,同樣要鎖住那一列
        AppUser user = users.findByIdForUpdate(adminId)
                .filter(u -> u.isEnabled() && u.getRole() == UserRole.ADMIN)
                .orElseThrow(TotpService::notFound);
        if (!user.isTotpEnabled()) {
            throw new IllegalArgumentException("雙重驗證尚未啟用");
        }
        if (!passwordOk) {
            throw new IllegalArgumentException("密碼不正確");
        }
        Result result = check(user, code, recoveryId);
        if (result == Result.LOCKED) {
            throw new IllegalArgumentException("驗證失敗次數過多,請稍後再試");
        }
        if (result != Result.OK) {
            throw new IllegalArgumentException("驗證碼不正確");
        }
        return newRecoveryCodes(user.getId());
    }

    /** 另一位管理員替手機遺失、復原碼也用完的管理員重設(不能重設自己);對方下次進後台要重新設定。 */
    @Transactional
    public void reset(Long adminId, Long targetId) {
        requireAdmin(adminId);
        if (adminId.equals(targetId)) {
            throw new IllegalArgumentException("不能重設自己的雙重驗證");
        }
        AppUser target = users.findById(targetId).orElseThrow(TotpService::notFound);
        target.clearTotp();
        recoveryCodes.deleteByUserId(targetId);
    }

    /** 登入第二步:驗證 6 位數字或一組復原碼。 */
    @Transactional
    public Result verify(Long userId, String input) {
        // 復原碼的 bcrypt 比對(最多 10 組、每組幾十毫秒)在鎖外做,只找出是哪一組;
        // 鎖住的時間只做便宜的檢查與更新。不然同時送出的請求得排隊等前一個做完一長串 bcrypt,
        // 會讓管理員自己的登入跟著等到逾時。
        Long recoveryId = matchingRecoveryCode(userId, input);
        // 鎖住這一列:同一個帳號的驗證依序進行,一次性碼才不會被並行重放
        AppUser user = users.findByIdForUpdate(userId).orElse(null);
        if (user == null || !user.isEnabled() || user.getRole() != UserRole.ADMIN || !user.isTotpEnabled()) {
            return Result.WRONG;
        }
        return check(user, input, recoveryId);
    }

    /** 已鎖住 {@code user} 那一列時呼叫。{@code recoveryId} 是鎖外比對到的復原碼(沒有就是 null)。 */
    private Result check(AppUser user, String input, Long recoveryId) {
        Instant now = clock.instant();
        if (user.getTotpLockedUntil() != null && user.getTotpLockedUntil().isAfter(now)) {
            return Result.LOCKED;
        }
        long lastStep = user.getTotpLastStep() == null ? -1 : user.getTotpLastStep();
        long step = Totp.matchingStep(user.getTotpSecret(), input, now, lastStep);
        boolean ok;
        if (step >= 0) {
            user.setTotpLastStep(step);
            ok = true;
        } else {
            // 條件式更新:只有這組還沒被用過才會改到一列,並行送出同一組也只有一個成功
            ok = recoveryId != null && recoveryCodes.markUsedIfUnused(recoveryId, user.getId(), now) == 1;
        }
        if (ok) {
            user.resetTotpFailures();
            return Result.OK;
        }
        return user.recordTotpFailure(MAX_FAILURES, now.plus(LOCK)) ? Result.LOCKED : Result.WRONG;
    }

    /** 找出輸入的是哪一組尚未使用的復原碼(bcrypt 比對,慢,不要在鎖住時呼叫);不是復原碼就回 null。 */
    private Long matchingRecoveryCode(Long userId, String input) {
        String normalized = input == null ? "" : input.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        if (normalized.length() != RECOVERY_LENGTH) {
            return null;
        }
        for (AdminRecoveryCode code : recoveryCodes.findByUserIdAndUsedAtIsNull(userId)) {
            if (passwordEncoder.matches(normalized, code.getCodeHash())) {
                return code.getId();
            }
        }
        return null;
    }

    private List<String> newRecoveryCodes(Long userId) {
        recoveryCodes.deleteByUserId(userId);
        List<String> shown = new ArrayList<>();
        for (int i = 0; i < RECOVERY_CODES; i++) {
            StringBuilder raw = new StringBuilder();
            for (int j = 0; j < RECOVERY_LENGTH; j++) {
                raw.append(RECOVERY_ALPHABET.charAt(RANDOM.nextInt(RECOVERY_ALPHABET.length())));
            }
            recoveryCodes.save(new AdminRecoveryCode(userId, passwordEncoder.encode(raw.toString())));
            shown.add(raw.substring(0, 5) + "-" + raw.substring(5));
        }
        return shown;
    }

    private AppUser requireAdmin(Long adminId) {
        return users.findById(adminId)
                .filter(u -> u.isEnabled() && u.getRole() == UserRole.ADMIN)
                .orElseThrow(TotpService::notFound);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
