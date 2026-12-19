-- 預約頁可以選「每週固定」或「指定日期」其中一種模式;兩種設定都保留,切換模式不會弄丟另一種。
ALTER TABLE booking_page ADD COLUMN schedule_mode VARCHAR(10) NOT NULL DEFAULT 'WEEKLY';

-- 指定日期模式:某一個日期的一個預約點(開始–結束)。
CREATE TABLE booking_date_window (
    page_id    BIGINT NOT NULL,
    on_date    DATE   NOT NULL,
    start_time TIME   NOT NULL,
    end_time   TIME   NOT NULL,
    CONSTRAINT fk_booking_date_window_page FOREIGN KEY (page_id) REFERENCES booking_page (id) ON DELETE CASCADE
);

CREATE INDEX idx_booking_date_window_page ON booking_date_window (page_id, on_date);
