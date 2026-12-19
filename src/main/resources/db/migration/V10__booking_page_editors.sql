-- 預約頁的共用編輯者:建立者(booking_page.owner_id)可以加入其他帳號一起管理預約頁。
-- 預約頁或帳號被刪除時,共用編輯者的資料一起刪除。
CREATE TABLE booking_page_editor (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    page_id    BIGINT      NOT NULL,
    user_id    BIGINT      NOT NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_booking_page_editor UNIQUE (page_id, user_id),
    CONSTRAINT fk_booking_page_editor_page FOREIGN KEY (page_id) REFERENCES booking_page (id) ON DELETE CASCADE,
    CONSTRAINT fk_booking_page_editor_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE INDEX idx_booking_page_editor_user ON booking_page_editor (user_id);
