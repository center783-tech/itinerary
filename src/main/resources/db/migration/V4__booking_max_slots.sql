-- 預約者一次最多可以連續預約幾個時段;既有的預約頁也一併開放到 4 個。
ALTER TABLE booking_page ADD COLUMN max_slots INT NOT NULL DEFAULT 4;
