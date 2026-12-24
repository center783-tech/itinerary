# 部署到自己的主機

這份說明讓你把 Itinerary 架在一台有網域的 Linux 主機上(VPS 或家裡的伺服器都可以),
自動取得 HTTPS 憑證。手機安裝(PWA)與推播通知**一定要 HTTPS**,所以正式使用請照這份做。

只想在自己電腦試用,不需要這份:照 [README](README.md) 的 `docker compose up -d --build` 即可。
主機上已經有 nginx 在管 80/443(和其他網站共用一台家用伺服器),看 [LAPTOP.md](LAPTOP.md)。

## 需要什麼

- 一台主機,裝好 Docker 與 Docker Compose(v2.24 以上)。記憶體 1 GB 以上。
- 一個網域,例如 `calendar.example.com`。
- 主機的 80 與 443 埠要能從網路連進來(防火牆、路由器的埠轉發都要開)。

## 步驟

**1. 把網域指到主機。** 在網域的 DNS 設定新增一筆 `A` 紀錄(有 IPv6 就再加 `AAAA`),指到主機的 IP。
等 DNS 生效(用 `ping calendar.example.com` 確認),否則下一步申請憑證會失敗。

**2. 取得程式碼並建立設定檔。**

```bash
git clone https://github.com/center783-tech/itinerary.git
cd itinerary
cp .env.example .env
```

**3. 編輯 `.env`。** 至少要改:

| 變數 | 說明 |
| --- | --- |
| `DB_PASSWORD`、`DB_ROOT_PASSWORD` | 資料庫密碼。**一定要換成自己的長亂數**,範例值不安全。 |
| `DOMAIN` | 你的網域,例如 `calendar.example.com`(不含 `https://`)。 |
| `PUSH_SUBJECT` | 推播服務出問題時的聯絡方式,例如 `mailto:you@example.com`。 |

> 資料庫密碼只在**第一次建立資料庫時**生效。之後再改 `.env` 不會改變已存在的資料庫的密碼。

**4. 啟動。**

```bash
docker compose -f docker-compose.yml -f compose.prod.yml up -d --build
```

第一次會建置映像並下載,需要幾分鐘。完成後照下面「新增帳號」建立第一個管理員,再用瀏覽器開 `https://你的網域` 登入。
憑證由 Caddy 自動申請與更新,你不用管。

查看狀態與紀錄:

```bash
docker compose -f docker-compose.yml -f compose.prod.yml ps
docker compose -f docker-compose.yml -f compose.prod.yml logs -f app
```

> 之後的指令都要帶 `-f docker-compose.yml -f compose.prod.yml`。可以設別名,
> 或在 `.env` 加一行 `COMPOSE_FILE=docker-compose.yml:compose.prod.yml`(Windows 用分號 `;`),之後就能直接打 `docker compose ...`。

## 新增帳號

網站沒有註冊功能。帳號由**管理員**在獨立的管理員後台(`/admin/login` 登入,`/admin/users` 管理)新增;只有第一個管理員要用 SQL 建立。管理員只能做帳號管理:用密碼登入、不能用 Google、沒有行事曆也不能建立預約頁,一般登入頁(`/login`)也登不進去。

帳號有三種層級:

| 層級 | 可以做什麼 |
| --- | --- |
| 管理員(`ADMIN`) | 只有帳號管理(新增帳號、改層級、重設密碼、停用/啟用);沒有行事曆與預約頁 |
| 建立者(`CREATOR`) | 建立預約頁 |
| 一般使用者(`MEMBER`) | 不能建立預約頁,只能預約;被加為某個預約頁的共用編輯者時可以管理那個預約頁 |

### 建立第一個管理員(只做一次)

**1. 產生密碼雜湊。** 資料庫只存雜湊,不存密碼本身。用 Docker 產生(把「你的密碼」換掉,至少 8 個字元):

```bash
docker run --rm httpd:2.4-alpine sh -c "htpasswd -nbBC 10 x '你的密碼' | cut -d: -f2"
```

會印出一串 `$2y$10$` 開頭的文字,整串複製起來。

**2. 新增帳號。** 打開 `deploy/create-user.sql`,換掉 Email、上一步的雜湊、顯示名稱,然後執行:

```bash
docker compose exec -T db sh -c 'mysql --default-character-set=utf8mb4 -uitinerary -p"$MYSQL_PASSWORD" itinerary' < deploy/create-user.sql
```

或進資料庫手動輸入:

```bash
docker compose exec db sh -c 'mysql --default-character-set=utf8mb4 -uitinerary -p"$MYSQL_PASSWORD" itinerary'
```

```sql
INSERT INTO app_user (email, password_hash, display_name, email_verified, role, created_at)
VALUES ('you@example.com', '$2y$10$...', '你的名字', TRUE, 'ADMIN', UTC_TIMESTAMP(6));
```

已經有帳號的話,直接升為管理員:

```sql
UPDATE app_user SET role = 'ADMIN' WHERE email = 'you@example.com';
```

用 `https://你的網域/admin/login` 登入管理員後台。升為管理員的既有帳號,原本的行事曆資料還在,但之後不能再用一般登入頁登入。

### 之後新增帳號

在「帳號管理」填 Email、名稱、密碼與層級。**只用 Google 登入的人**密碼留空,Email 填對方的 Google 帳號 Email;對方第一次按「使用 Google 帳號登入」時會自動綁定。沒有事先建立帳號的 Google 帳號一律無法登入。對方第一次登入時會自動建立個人行事曆。

重設密碼、改層級、停用帳號也在同一頁。停用的帳號不能登入,已登入的下一個動作就會被登出;資料不會刪除,可以再啟用。管理員不能改自己的層級、也不能停用自己,所以至少會留一位管理員。

萬一所有管理員都進不去,可以用 SQL 救回:`UPDATE app_user SET role = 'ADMIN', enabled = TRUE WHERE email = 'you@example.com';`

## 開啟 Google 登入(選用)

照 README 的「開啟 Google 登入」做,但「已授權的重新導向 URI」要填
`https://你的網域/login/oauth2/code/google`。填好 `.env` 後重新啟動 `app`:

```bash
docker compose -f docker-compose.yml -f compose.prod.yml up -d
```

## 手機安裝與推播通知

- **Android / 電腦 Chrome、Edge**:開網站,瀏覽器會提示「安裝」,或從選單選「安裝應用程式」。
- **iPhone / iPad**:用 Safari 開網站 → 分享 → 「加入主畫面」。推播需要 iOS 16.4 以上,
  而且**必須從主畫面的圖示開啟**才能收到通知。
- 登入後到「設定」頁的「活動提醒通知」,在每個裝置各按一次「在這個裝置開啟提醒」。
- 想把行程同步到手機內建的日曆,同一頁有 ICS 訂閱網址。

推播的金鑰(VAPID)第一次需要時自動產生並存在資料庫裡。**不要刪資料庫的 `app_setting` 表**,
否則所有人的推播訂閱都會失效,要重新開啟。

## 更新版本

```bash
git pull
docker compose -f docker-compose.yml -f compose.prod.yml up -d --build
```

資料庫結構的升級會在啟動時自動執行(Flyway)。**更新前建議先備份**(見下一節)。

## 備份與還原

資料都在資料庫(Docker volume `itinerary_db-data`)裡。

```bash
sh deploy/backup.sh                      # 備份到 backups/,保留最近 14 份
sh deploy/restore.sh backups/檔名.sql.gz  # 還原(會覆蓋現有資料,要輸入 yes 確認)
```

建議用 cron 每天備份,並且**把備份複製到另一台機器或雲端**,備份跟資料放在同一顆硬碟上不算備份:

```cron
0 3 * * * cd /srv/itinerary && sh deploy/backup.sh
```

`backups/` 已經在 `.gitignore` 裡,不會被誤傳上 GitHub。

## 疑難排解

| 狀況 | 檢查 |
| --- | --- |
| 打開網站是憑證錯誤或連不上 | `docker compose ... logs caddy`。通常是 DNS 還沒指過來,或 80/443 沒開。 |
| 容器一直重啟 | `docker compose ... logs app`。常見原因是 `.env` 沒設好、資料庫密碼和第一次建立時不同。 |
| 通知按鈕說「需要 HTTPS」 | 用 `http://` 或 IP 開的。請改用 `https://網域`。 |
| iPhone 收不到通知 | 要 iOS 16.4 以上,而且要從主畫面圖示開啟,不是從 Safari 分頁。 |
| 「不支援這個推播服務」 | 瀏覽器用了不在允許清單的推播服務。用 `PUSH_ALLOWED_HOSTS` 加上(見 `.env.example`)。 |
| 忘了管理密碼 | 目前沒有「忘記密碼」功能;可以進資料庫直接改雜湊,或之後補寄信重設功能。 |

## 環境變數一覽

| 變數 | 預設 | 說明 |
| --- | --- | --- |
| `DB_PASSWORD` / `DB_ROOT_PASSWORD` | (必填) | 資料庫密碼 |
| `DOMAIN` | (正式部署必填) | 網站網域 |
| `APP_PORT` | `8080` | 只在不用 `compose.prod.yml` 時,應用程式對外的埠 |
| `PUSH_SUBJECT` | `mailto:itinerary@localhost` | VAPID 聯絡方式 |
| `PUSH_ALLOWED_HOSTS` | Google / Mozilla / Apple / Microsoft | 允許的推播服務主機(逗號分隔,含子網域) |
| `ITINERARY_GOOGLE_LOGIN_ENABLED` | `false` | Google 登入總開關。預設關閉,憑證留著也不會啟用;要開回來設 `true` |
| `ITINERARY_ADMIN_REQUIRE_TWO_FACTOR` | `true` | 管理員強制雙重驗證。只有唯一的管理員手機遺失又沒有復原碼時,才暫時設 `false` 進去處理 |
| `SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_GOOGLE_*` | (空) | Google 登入的憑證,見 README |
