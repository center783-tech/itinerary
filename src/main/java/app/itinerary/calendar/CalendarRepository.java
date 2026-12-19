package app.itinerary.calendar;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface CalendarRepository extends JpaRepository<Calendar, Long> {

    boolean existsByOwnerIdAndPersonalTrue(Long ownerId);

    /**
     * 直接用 SQL 刪除行事曆,成員、活動、邀請、預約頁交給資料庫的 ON DELETE CASCADE 清掉。
     * 不用 {@code delete(entity)} 的原因:同一個交易裡已經載入的成員物件還指著這個行事曆,
     * Hibernate 結算時會因為「參照到被刪除的物件」而失敗。
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Calendar c where c.id = :id")
    void deleteByCalendarId(Long id);
}
