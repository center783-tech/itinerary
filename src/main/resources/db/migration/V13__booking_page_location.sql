-- 預約頁可以設定地點:預約成立時寫進行事曆活動的「地點」欄,也顯示給預約者。可留空。
ALTER TABLE booking_page ADD COLUMN location VARCHAR(200) NULL;
