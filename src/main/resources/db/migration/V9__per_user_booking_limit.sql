-- 預約改成要登入才能預約,並限制每個帳號在同一個預約頁最多有幾筆尚未結束的預約(預設 1)。
ALTER TABLE booking_page ADD COLUMN per_user_limit INT NOT NULL DEFAULT 1;

-- 預約者的帳號。舊的匿名預約沒有帳號,留空;帳號被刪除時預約保留、只清掉這個欄位。
ALTER TABLE booking ADD COLUMN booker_user_id BIGINT;
ALTER TABLE booking ADD CONSTRAINT fk_booking_booker FOREIGN KEY (booker_user_id) REFERENCES app_user (id) ON DELETE SET NULL;
CREATE INDEX idx_booking_booker ON booking (page_id, booker_user_id);
