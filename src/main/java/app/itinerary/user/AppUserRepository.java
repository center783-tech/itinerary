package app.itinerary.user;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    Optional<AppUser> findByEmailIgnoreCase(String email);

    Optional<AppUser> findByGoogleSubject(String googleSubject);

    boolean existsByEmailIgnoreCase(String email);

    Optional<AppUser> findByIcsToken(String icsToken);

    List<AppUser> findAllByOrderByIdAsc();

    /**
     * 帳號管理的搜尋:名稱或 Email 含有 {@code pattern}(呼叫端已轉小寫、已用 ! 跳脫 % _ !),不分大小寫。
     * 跳脫字元用 ! 而不是反斜線:MySQL 的字串常值會把反斜線當跳脫,寫在查詢裡容易出錯。
     */
    @Query("select u from AppUser u where lower(u.email) like :pattern escape '!' "
            + "or lower(u.displayName) like :pattern escape '!'")
    Page<AppUser> search(@Param("pattern") String pattern, Pageable pageable);

    /**
     * 鎖住這一列直到交易結束(SELECT ... FOR UPDATE)。雙重驗證要「讀上一次用過的時間步、驗證、寫回」,
     * 沒鎖的話兩個同時送出的請求都會讀到舊值,同一組一次性碼就能通過兩次。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from AppUser u where u.id = :id")
    Optional<AppUser> findByIdForUpdate(@Param("id") Long id);

    /** 只讀密碼雜湊這一欄,不把使用者實體載入(之後還要用 findByIdForUpdate 鎖住並讀最新的資料)。 */
    @Query("select u.passwordHash from AppUser u where u.id = :id")
    Optional<String> passwordHashOf(@Param("id") Long id);
}
