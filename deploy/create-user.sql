-- 建立第一個管理員(網站沒有註冊功能;之後的帳號由管理員在網站的「帳號管理」頁新增)。
-- 1. 把下面三個值換掉:Email、密碼雜湊、顯示名稱。
--    密碼雜湊的產生方式見 DEPLOY.md「新增帳號」;只用 Google 登入的人,密碼雜湊填 NULL(不加引號)。
--    role 可以是 'ADMIN'(管理員)、'CREATOR'(建立者,可建立預約頁)、'MEMBER'(一般使用者,只能預約)。
-- 2. 執行:docker compose exec -T db sh -c 'mysql --default-character-set=utf8mb4 -uitinerary -p"$MYSQL_PASSWORD" itinerary' < deploy/create-user.sql
-- 個人行事曆不用手動建立,第一次登入時會自動建立。
INSERT INTO app_user (email, password_hash, display_name, email_verified, role, created_at)
VALUES ('you@example.com', '$2y$10$換成產生出來的雜湊', '你的名字', TRUE, 'ADMIN', UTC_TIMESTAMP(6));
