-- 新增一個帳號(網站沒有註冊功能,帳號一律由管理者用這段 SQL 建立)。
-- 1. 把下面三個值換掉:Email、密碼雜湊、顯示名稱。
--    密碼雜湊的產生方式見 DEPLOY.md「新增帳號」;只用 Google 登入的人,密碼雜湊填 NULL(不加引號)。
-- 2. 執行:docker compose exec -T db sh -c 'mysql -uitinerary -p"$MYSQL_PASSWORD" itinerary' < deploy/create-user.sql
-- 個人行事曆不用手動建立,對方第一次登入時會自動建立。
INSERT INTO app_user (email, password_hash, display_name, email_verified, created_at)
VALUES ('friend@example.com', '$2y$10$換成產生出來的雜湊', '朋友的名字', TRUE, UTC_TIMESTAMP(6));
