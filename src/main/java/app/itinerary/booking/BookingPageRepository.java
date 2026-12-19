package app.itinerary.booking;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface BookingPageRepository extends JpaRepository<BookingPage, Long> {

    // 畫面上要顯示主人名稱與行事曆名稱,而 session 在 controller 之前就關了,所以一次連同載入。
    @Query("select p from BookingPage p join fetch p.owner join fetch p.calendar where p.slug = :slug")
    Optional<BookingPage> findBySlugWithOwner(String slug);

    /**
     * 預約時用:把這個預約頁的資料列鎖起來,同一個預約頁的預約就會一個一個排隊處理。
     * 連續多個時段的預約彼此可能「開始時間不同卻互相重疊」,資料庫的 (page_id, start_at) 唯一鍵
     * 擋不住這種情況,所以要靠這把鎖,讓後到的人一定看得到先到的人已經寫入的預約。
     * 只鎖預約頁本身,不 join 其他表(join 會連帶鎖住使用者與行事曆的資料列)。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from BookingPage p where p.slug = :slug")
    Optional<BookingPage> findBySlugForUpdate(String slug);

    @Query("select p from BookingPage p join fetch p.owner join fetch p.calendar where p.id = :id")
    Optional<BookingPage> findWithOwner(Long id);

    @Query("select p from BookingPage p join fetch p.owner join fetch p.calendar where p.owner.id = :ownerId order by p.id")
    List<BookingPage> findByOwner(Long ownerId);

    /** 別人建立、但這個人能管理的預約頁:被加為共用編輯者,或預約頁開放所有帳號編輯。 */
    @Query("select p from BookingPage p join fetch p.owner join fetch p.calendar"
            + " where p.owner.id <> :userId and (p.allUsersEdit = true"
            + " or exists (select 1 from BookingPageEditor e where e.page = p and e.user.id = :userId)) order by p.id")
    List<BookingPage> findSharedWith(Long userId);

    boolean existsBySlug(String slug);
}
