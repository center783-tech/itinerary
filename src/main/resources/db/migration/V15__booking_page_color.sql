-- 首頁左邊每個預約頁可以各自選顏色(每個帳號各自設定,不影響別人)。
-- 沒有資料列 = 用預設的紫色。預約頁或帳號刪除時一併刪除。
CREATE TABLE booking_page_color (
    id      BIGINT AUTO_INCREMENT PRIMARY KEY,
    page_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    color   VARCHAR(7) NOT NULL,
    CONSTRAINT uk_booking_page_color UNIQUE (page_id, user_id),
    CONSTRAINT fk_booking_page_color_page FOREIGN KEY (page_id) REFERENCES booking_page (id) ON DELETE CASCADE,
    CONSTRAINT fk_booking_page_color_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE INDEX idx_booking_page_color_user ON booking_page_color (user_id);
