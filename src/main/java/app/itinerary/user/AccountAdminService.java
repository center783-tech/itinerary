package app.itinerary.user;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * 管理員後台(/admin/users)用的帳號管理。每個方法都先確認操作的人「現在」是管理員(查資料庫),
 * 不靠登入當下記住的層級,所以被降級的管理員下一個請求就失去權限。
 * 管理員不能改自己的層級、也不能停用自己,所以永遠至少會留下一位管理員。
 */
@Service
public class AccountAdminService {

    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    public static final int MIN_PASSWORD = 8;
    /** 帳號管理每頁幾筆。 */
    public static final int PAGE_SIZE = 20;
    /** 搜尋字串最多幾個字。 */
    public static final int MAX_QUERY = 100;

    private final AppUserRepository users;
    private final UserService userService;
    private final PasswordEncoder passwordEncoder;

    public AccountAdminService(AppUserRepository users, UserService userService, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.userService = userService;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional(readOnly = true)
    public boolean isAdmin(Long userId) {
        return users.findById(userId).filter(AppUser::isEnabled).map(u -> u.getRole() == UserRole.ADMIN).orElse(false);
    }

    @Transactional(readOnly = true)
    public Page<AppUser> page(Long adminId, String query, int page) {
        requireAdmin(adminId);
        String q = cleanQuery(query);
        Pageable wanted = PageRequest.of(Math.max(page, 1) - 1, PAGE_SIZE, Sort.by("id"));
        Page<AppUser> result = fetch(q, wanted);
        // 頁碼超過最後一頁(例如網址亂改、或剛停用了最後一頁唯一的帳號):改給最後一頁,不要顯示空白
        if (result.getContent().isEmpty() && result.getTotalPages() > 0 && wanted.getPageNumber() >= result.getTotalPages()) {
            result = fetch(q, wanted.withPage(result.getTotalPages() - 1));
        }
        return result;
    }

    /** 搜尋字串:去掉前後空白、最多 {@value #MAX_QUERY} 字;空白代表不搜尋。 */
    public static String cleanQuery(String query) {
        if (query == null) {
            return "";
        }
        String q = query.strip();
        return q.length() > MAX_QUERY ? q.substring(0, MAX_QUERY) : q;
    }

    private Page<AppUser> fetch(String q, Pageable pageable) {
        return q.isEmpty() ? users.findAll(pageable) : users.search(likePattern(q), pageable);
    }

    /** 「部分字串、不分大小寫」的 LIKE 條件。使用者輸入的 % _ 要照字面比對,所以用 ! 跳脫。 */
    static String likePattern(String q) {
        String escaped = q.toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return "%" + escaped + "%";
    }

    /** 新增帳號。密碼留空代表只用 Google 登入(Google 的 Email 要和這裡填的一樣)。 */
    @Transactional
    public AppUser create(Long adminId, String email, String displayName, String rawPassword, UserRole role) {
        requireAdmin(adminId);
        String normalized = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (!EMAIL.matcher(normalized).matches() || normalized.length() > 255) {
            throw new IllegalArgumentException("請輸入正確的 Email");
        }
        String name = displayName == null ? "" : displayName.trim();
        if (name.isEmpty() || name.length() > 100) {
            throw new IllegalArgumentException("名稱需為 1 到 100 個字");
        }
        String password = rawPassword == null || rawPassword.isEmpty() ? null : checkedPassword(rawPassword);
        if (role == null) {
            throw new IllegalArgumentException("請選擇層級");
        }
        if (role == UserRole.ADMIN) {
            throw new IllegalArgumentException("新增帳號時不能選管理員,請先新增再變更層級");
        }
        try {
            return userService.register(normalized, password, name, role);
        } catch (EmailAlreadyUsedException e) {
            throw new IllegalArgumentException("這個 Email 已經有帳號了");
        }
    }

    @Transactional
    public void changeRole(Long adminId, Long userId, UserRole role) {
        AppUser user = otherUser(adminId, userId, "不能變更自己的層級");
        if (role == null) {
            throw new IllegalArgumentException("請選擇層級");
        }
        if (role == UserRole.ADMIN && user.getRole() != UserRole.ADMIN) {
            throw new IllegalArgumentException("不能在後台設定管理員,管理員只能用 SQL 建立");
        }
        user.setRole(role);
    }

    @Transactional
    public void setEnabled(Long adminId, Long userId, boolean enabled) {
        otherUser(adminId, userId, "不能停用自己").setEnabled(enabled);
    }

    /**
     * 修改 Email(管理員的除外)。Email 就是密碼登入的帳號,也是 Google 登入第一次綁定時比對的依據;
     * 已經綁定 Google 的帳號靠 google_subject 登入,改 Email 不會讓它失效。
     */
    @Transactional
    public void changeEmail(Long adminId, Long userId, String rawEmail) {
        requireAdmin(adminId);
        AppUser user = users.findById(userId).orElseThrow(AccountAdminService::notFound);
        // 管理員的 Email 不能在後台改(含自己):改錯會讓唯一的管理員登不進去,要改只能用 SQL。
        if (user.getRole() == UserRole.ADMIN) {
            throw new IllegalArgumentException("管理員的 Email 不能修改");
        }
        String normalized = rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT);
        if (!EMAIL.matcher(normalized).matches() || normalized.length() > 255) {
            throw new IllegalArgumentException("請輸入正確的 Email");
        }
        if (normalized.equalsIgnoreCase(user.getEmail())) {
            return;
        }
        if (users.existsByEmailIgnoreCase(normalized)) {
            throw new IllegalArgumentException("這個 Email 已經有帳號了");
        }
        user.setEmail(normalized);
    }

    /** 重設密碼(也可以替自己重設)。 */
    @Transactional
    public void resetPassword(Long adminId, Long userId, String rawPassword) {
        requireAdmin(adminId);
        AppUser user = users.findById(userId).orElseThrow(AccountAdminService::notFound);
        user.setPasswordHash(passwordEncoder.encode(checkedPassword(rawPassword)));
    }

    private AppUser otherUser(Long adminId, Long userId, String selfMessage) {
        requireAdmin(adminId);
        if (adminId.equals(userId)) {
            throw new IllegalArgumentException(selfMessage);
        }
        return users.findById(userId).orElseThrow(AccountAdminService::notFound);
    }

    /** 新密碼的長度規則(管理員重設與使用者自己改共用)。 */
    static String checkedPassword(String raw) {
        if (raw == null || raw.length() < MIN_PASSWORD) {
            throw new IllegalArgumentException("密碼至少 " + MIN_PASSWORD + " 個字");
        }
        // BCrypt 只看前 72 個位元組,超過的部分會被忽略,乾脆擋下來。
        if (raw.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("密碼太長(最多 72 個位元組)");
        }
        return raw;
    }

    private void requireAdmin(Long adminId) {
        if (!isAdmin(adminId)) {
            throw notFound();
        }
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
