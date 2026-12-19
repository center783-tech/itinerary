-- 首頁左邊每個預約頁一個勾選框:取消勾選的預約頁,它的預約活動就不疊加顯示在日曆上。
-- 只記「被取消勾選」的,沒有資料列 = 顯示(新的預約頁預設顯示)。預約頁或帳號刪除時一併刪除。
CREATE TABLE booking_page_hidden (
    id      BIGINT AUTO_INCREMENT PRIMARY KEY,
    page_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    CONSTRAINT uk_booking_page_hidden UNIQUE (page_id, user_id),
    CONSTRAINT fk_booking_page_hidden_page FOREIGN KEY (page_id) REFERENCES booking_page (id) ON DELETE CASCADE,
    CONSTRAINT fk_booking_page_hidden_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE INDEX idx_booking_page_hidden_user ON booking_page_hidden (user_id);
