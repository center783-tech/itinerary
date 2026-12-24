# 在家裡已經跑 carwash 的 Ubuntu 伺服器上,加架 Itinerary(測試用、可從外網連)

這份照順序複製貼上就能完成。情境固定為:

- 同一台 Ubuntu 伺服器已經在跑 carwash-system:主機 nginx + certbot 管 80/443,路由器已把 80/443 轉到這台,carwash 的網域用 DuckDNS。
- Itinerary 的網域用 **TP-Link 路由器的 DDNS**(`你的名稱.tplinkdns.com`)。
- Itinerary 加在旁邊,**用途是測試**,要能從外網用手機連。
- 全程**不動 carwash 的容器、資料庫與 nginx 站台**;每做完一個會碰到共用東西的步驟,就跑一次「carwash 檢查」。

其他情況(VPS、只有一台筆電、不用 nginx)看 [DEPLOY.md](DEPLOY.md)。

> 這份文件放在 GitHub 上。照做時,**密碼、Email、IP、真實網域只打在伺服器的終端機與 `.env`**,不要改回這份文件。

## 先看懂:兩個網站怎麼共用一台機器

```
手機 ─ 網路 ─> 路由器(80/443 已轉發)─> 伺服器的 nginx
                                          ├─ carwash 的網域   → 127.0.0.1:8080(carwash,不動)
                                          └─ itinerary 的網域 → 127.0.0.1:8090(新加)
```

| 項目 | carwash(已經在用) | Itinerary(這次加) |
| --- | --- | --- |
| 埠號 | `127.0.0.1:8080`、`127.0.0.1:8081` | `127.0.0.1:8090`,只給 nginx 連,**不開防火牆** |
| 80/443 | 主機 nginx | 同一個 nginx,多一個站台檔 `/etc/nginx/sites-available/itinerary` |
| 網域 | DuckDNS 子網域 | TP-Link DDNS 的 `你的名稱.tplinkdns.com`,由路由器自動更新 IP(Itinerary 只能放在網域根目錄,不能掛在 carwash 網址底下) |
| Docker 專案 | `carwash-home` | `itinerary`(資料夾名稱),容器、網路、volume 都分開 |
| 資料庫 | 自己的 MySQL | 自己的 MySQL,不開埠 |
| 部署方式 | GitHub self-hosted runner 自動部署 | **手動** `git pull`。Itinerary 是公開 repo,**不要**幫它裝 runner(別人送的程式可能在你的伺服器上執行) |
| 管理員後台 | — | **網路上打不開**(nginx 回 404),只從 SSH 通道登入 |
| 登入次數限制 | 前端 nginx 有限流 | 程式本身**沒有**,靠主機 nginx 範本限流(每個 IP 每分鐘最多 10 次登入) |

## 資料庫:用乾淨的,還是搬現有資料?

**建議用乾淨的資料庫。**理由:

- 這是測試站,而且會對外開放。舊電腦的資料裡有 40 個共用同一組密碼的測試帳號,放到網路上最容易被猜中。
- 管理員的雙重驗證金鑰在資料庫裡沒有加密,搬資料等於把它多複製一份到另一台機器。
- 乾淨的資料庫少掉「匯出、搬檔、匯入、清測試帳號」四個步驟,出錯了 `docker compose down -v` 就能重來。

乾淨資料庫要多做一件事:用 SQL 建第一個管理員(第 6A 步)。
真的需要舊資料(例如想看真實行程的效果)才走第 6B 步。兩個**只能選一個**。

## 需要的檔案

程式、這份文件與 nginx 站台範本 `deploy/nginx-host.conf.example` 都在 GitHub 的 `main` 分支,第 3 步 `git clone` 就全部拿到。伺服器上已經 clone 過的話,改用 `cd ~/itinerary && git pull`。

---

## 步驟

以下都是**用 SSH 連進伺服器後**在 Ubuntu 的終端機執行,除非特別寫「在 Windows」。

### 1. 先記下 carwash 目前正常的樣子(基準)

先設兩個變數,**整段只要設一次**(重新連 SSH 就要再設一次)。把值換成你的:

```bash
CARWASH_URL='https://你的carwash子網域.duckdns.org/carwash/'
IT_DOMAIN='你的名稱.tplinkdns.com'
```

定義「carwash 檢查」,之後每一步做完都跑一次:

```bash
carwash_check() {
  echo "== carwash 容器 =="; docker ps --filter name=carwash-home --format '{{.Names}}  {{.Status}}'
  echo "== carwash 網站 =="; curl -s -o /dev/null -w '%{http_code}\n' "$CARWASH_URL"
  echo "== nginx 設定 ==";  sudo nginx -t 2>&1 | tail -1
}
carwash_check
```

**記下現在的結果**(容器數量、狀態都是 `Up`、網站回 `200`、nginx 寫 `successful`)。之後的檢查要跟這次一樣。

再確認資源和埠號:

```bash
free -h                                   # available 至少要剩 1.2 GB
df -h /                                   # 剩 10 GB 以上
sudo ss -tlnp | grep ':8090 ' || echo '8090 沒人用,可以'
sudo ufw status                           # 如果是 active,確認只有 22、80、443,不要加 8090
```

備份目前的 nginx 設定(撤回時用):

```bash
sudo tar czf ~/nginx-before-itinerary.tgz /etc/nginx && ls -l ~/nginx-before-itinerary.tgz
```

### 2. 設定網域(路由器的 TP-Link DDNS)

Itinerary 用 **TP-Link 路由器內建的 DDNS**(`你的名稱.tplinkdns.com`),不用另外申請 DuckDNS。
家裡對外 IP 變動時,由**路由器自己更新**,伺服器上不用裝任何更新程式。carwash 的 DuckDNS 照舊,兩個網域都指到同一個對外 IP,互不影響。

1. **在路由器開 TP-Link DDNS**(在手機或電腦上操作):
   - 一般 TP-Link 路由器:登入路由器管理頁 → 進階 → 網路 → 動態 DNS → 服務提供者選「TP-Link」→ 用 TP-Link ID 登入 → 註冊網域名稱,填你要的名稱。
   - Deco:Deco App → 更多 → 進階 → DDNS(**不同型號與韌體版本選單不一樣**,有些 Deco 的 DDNS 只支援 NO-IP/DynDNS。找不到 TP-Link 選項時,先回報再決定)。
   - 一台路由器的 TP-Link DDNS 通常只能綁**一個**名稱,就用給 Itinerary 的這個。
2. **確認網域指到你家的對外 IP**(在伺服器上):
   ```bash
   getent hosts "$IT_DOMAIN"                                       # TP-Link DDNS 的 IP
   getent hosts "$(echo "$CARWASH_URL" | cut -d/ -f3)"             # carwash 網域的 IP
   curl -s https://api.ipify.org; echo                # 伺服器實際的對外 IP
   ```
   三個 IP 要一樣。
   - TP-Link DDNS 的 IP 是 `192.168.`、`10.`、`100.64`~`100.127` 開頭:路由器前面還有一台數據機也在做路由(雙重 NAT),或電信業者給的是共用 IP。這時網域指不到你家,要先處理(把數據機設成橋接),否則外網連不進來。
   - 剛註冊可能要等幾分鐘。
3. **80/443 轉發不用動**:carwash 已經把 80/443 轉到這台伺服器。新網域走同一個 IP,由 nginx 依網域名稱分給 carwash 或 Itinerary。

4. **確認不會跟 carwash 的 nginx 站台撞名**:
   ```bash
   sudo grep -rn "server_name" /etc/nginx/sites-enabled/
   ```
   列出來的名稱裡**不能已經有** `$IT_DOMAIN`(有的話代表之前設過,先問清楚再繼續)。carwash 用的是它自己的 DuckDNS 名稱,和 `tplinkdns.com` 不會重複。

#### 網址會影響哪些設定

Itinerary 沒有要填「網站網址」的設定,下面這些都由**瀏覽器實際打開的網址**決定,所以一律用 `https://$IT_DOMAIN` 開:

| 功能 | 跟網址的關係 | 要做的事 |
| --- | --- | --- |
| 登入 Cookie | 只屬於這個網域,不會跟 carwash 的 Cookie 混在一起;`.env` 已設成只走 HTTPS | 無 |
| 推播通知 | 訂閱綁在網址上;金鑰第一次用到時自動產生並存進資料庫 | 每台裝置在**這個網址**的設定頁按一次「在這個裝置開啟提醒」。`.env` 的 `PUSH_SUBJECT` 填自己的信箱 |
| 手機主畫面 App | 綁網址 | 用這個網址安裝 |
| ICS 日曆訂閱、預約頁連結 | 依打開的網址產生(nginx 會把網域與 https 傳給程式) | 在**這個網址**的設定頁複製,不要從 `localhost` 或 SSH 通道的頁面複製 |
| Google 登入 | 預設關閉 | 不用設。日後要開,Google Cloud Console 的重新導向 URI 填 `https://這個網域/login/oauth2/code/google` |
| 管理員後台 | nginx 擋掉 `/admin` | 走第 9 步的 SSH 通道 |

### 3. 取得程式

```bash
cd ~
git clone https://github.com/center783-tech/itinerary.git
cd ~/itinerary
git log -1 --oneline
```

確認 nginx 範本在:

```bash
ls -l deploy/nginx-host.conf.example
```

### 4. 建立 `.env`

整段複製貼上,會自動產生兩組資料庫密碼(只有英數字,沒有 Docker Compose 會誤判的 `$`):

```bash
cd ~/itinerary
cat > .env <<EOF
DB_PASSWORD=$(openssl rand -hex 24)
DB_ROOT_PASSWORD=$(openssl rand -hex 24)
APP_PORT=127.0.0.1:8090
SERVER_SERVLET_SESSION_COOKIE_SECURE=true
PUSH_SUBJECT=mailto:you@example.com
JAVA_TOOL_OPTIONS=-Xmx384m
EOF
chmod 600 .env
nano .env     # 把 PUSH_SUBJECT 改成你的信箱,Ctrl+O 存檔、Ctrl+X 離開
```

| 變數 | 意思 |
| --- | --- |
| `DB_PASSWORD`、`DB_ROOT_PASSWORD` | 資料庫密碼,自動產生,不用記。只在第一次建立資料庫時生效 |
| `APP_PORT=127.0.0.1:8090` | 只讓伺服器自己(nginx)連,區網、外網都直接連不到 |
| `SERVER_SERVLET_SESSION_COOKIE_SECURE=true` | 登入 Cookie 只經由 HTTPS 傳送 |
| `PUSH_SUBJECT` | 推播服務出問題時聯絡你的信箱,不會公開顯示 |
| `JAVA_TOOL_OPTIONS=-Xmx384m` | 限制程式記憶體,避免擠到 carwash |

不需要設 `DOMAIN`、`COMPOSE_FILE`,**也不要用 `compose.prod.yml`**:它的 Caddy 會跟 nginx 搶 80/443。

### 5. 啟動 Itinerary

```bash
cd ~/itinerary
docker compose up -d --build          # 第一次要下載與建置,約 5–10 分鐘
docker compose ps                     # db 是 healthy、app 是 Up
docker compose logs app | grep -E 'Started ItineraryApplication|ERROR' | tail -5
curl -s -o /dev/null -w '%{http_code}\n' http://127.0.0.1:8090/login     # 要 200
carwash_check                         # 要跟第 1 步一樣
```

### 6A. 乾淨資料庫:建立第一個管理員(建議)

產生密碼雜湊(會**問兩次密碼**,輸入時不會顯示;密碼不會留在指令紀錄裡):

```bash
docker run --rm -it httpd:2.4-alpine htpasswd -nBC 10 admin | cut -d: -f2
```

複製印出來 `$2y$10$` 開頭的整串。下面整段貼上前,先在編輯器裡把三個值換掉(Email、雜湊、名稱):

```bash
cd ~/itinerary
docker compose exec -T db sh -c 'mysql -uitinerary -p"$MYSQL_PASSWORD" itinerary' <<'SQL'
INSERT INTO app_user (email, password_hash, display_name, email_verified, role, created_at)
VALUES ('你的Email', '貼上$2y$10$開頭的雜湊', '管理員', TRUE, 'ADMIN', UTC_TIMESTAMP(6));
SELECT id, email, role FROM app_user;
SQL
```

一般使用者帳號之後由管理員在後台新增(第 9 步)。

### 6B. 搬現有資料(二選一,不建議)

**在舊電腦**(Windows 的 Git Bash,itinerary 資料夾):

```bash
sh deploy/backup.sh       # 產生 backups/itinerary-日期-時間.sql.gz
```

**在 Windows 的 PowerShell** 複製到伺服器(檔名換成剛產生的):

```powershell
scp <Windows上的itinerary資料夾>\backups\itinerary-日期-時間.sql.gz <伺服器帳號>@<伺服器的Tailscale名稱>:~/itinerary/backups/
```

**回到伺服器**,停下網站、匯入、刪掉測試帳號、再啟動:

```bash
cd ~/itinerary
docker compose stop app
gunzip -c backups/itinerary-日期-時間.sql.gz > backups/import.sql
docker compose cp backups/import.sql db:/tmp/import.sql
docker compose exec db sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE" < /tmp/import.sql && rm /tmp/import.sql'
rm backups/import.sql
```

刪測試帳號:先進資料庫,把 `測試帳號的Email條件` 換成剛好挑出測試帳號的條件,**先看清單**:

```bash
docker compose exec db sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"'
```

```sql
SELECT id, email, role FROM app_user WHERE email LIKE '測試帳號的Email條件' AND role <> 'ADMIN';
```

清單正確才執行:

```sql
CREATE TEMPORARY TABLE doomed AS
  SELECT id FROM app_user WHERE email LIKE '測試帳號的Email條件' AND role <> 'ADMIN';
START TRANSACTION;
DELETE FROM calendar_event WHERE created_by IN (SELECT id FROM doomed);
DELETE FROM booking_page   WHERE owner_id   IN (SELECT id FROM doomed);
DELETE FROM calendar       WHERE owner_id   IN (SELECT id FROM doomed);
DELETE FROM app_user       WHERE id         IN (SELECT id FROM doomed);
COMMIT;
exit
```

```bash
docker compose start app
docker compose logs app | grep -E 'Started ItineraryApplication|ERROR' | tail -5
```

搬完後:**每台裝置要在新網址重新開推播、重新加到主畫面;ICS 日曆訂閱與分享出去的預約頁連結要換成新網址**(舊網址的都失效)。備份檔用完就刪:`rm backups/itinerary-*.sql.gz`。

### 7. 加 nginx 站台與 HTTPS

```bash
cd ~/itinerary
sudo cp deploy/nginx-host.conf.example /etc/nginx/sites-available/itinerary
sudo sed -i "s/itinerary.example.com/$IT_DOMAIN/g" /etc/nginx/sites-available/itinerary
grep -n "server_name\|proxy_pass" /etc/nginx/sites-available/itinerary    # 確認網域與 127.0.0.1:8090
sudo ln -s /etc/nginx/sites-available/itinerary /etc/nginx/sites-enabled/itinerary
sudo nginx -t && sudo systemctl reload nginx
carwash_check
```

`nginx -t` **失敗就不會 reload**,carwash 不受影響;照錯誤訊息修好或看最後的「撤回」。

申請憑證(certbot 會在這個站台加上 443,並把 http 轉成 https,不會動 carwash 的站台;Let's Encrypt 會從外網連 `http://$IT_DOMAIN` 驗證,所以第 2 步的 IP 要先對):

```bash
sudo certbot --nginx -d "$IT_DOMAIN" --redirect
sudo certbot renew --dry-run          # carwash 與 itinerary 兩張憑證都要顯示 success
sudo certbot certificates             # 確認 itinerary 是獨立的一張,沒有併進 carwash 的憑證
carwash_check
```

這份範本做了三件事:

- 轉給 `127.0.0.1:8090`,並帶 `X-Forwarded-Proto`(少了它登入後會被導到 `http://`)。
- **`/admin` 開頭的網址一律 404**,管理員後台不對網路開放。
- **登入限流**:同一個 IP 送出登入(POST `/login`)每分鐘最多 10 次,可短暫多 5 次,超過回 `429`。打開登入頁不受限制。

### 8. 從外網驗證

在伺服器上:

```bash
curl -s -o /dev/null -w 'login  %{http_code}\n' "https://$IT_DOMAIN/login"          # 200
curl -s -o /dev/null -w 'admin  %{http_code}\n' "https://$IT_DOMAIN/admin/login"    # 404
for i in $(seq 1 25); do curl -s -o /dev/null -w '%{http_code}\n' -X POST "https://$IT_DOMAIN/login"; done | sort | uniq -c
# 前面幾次是 403(沒有登入表單的安全碼,正常),後面要出現 429 = 限流有效
carwash_check
```

用手機**關掉 Wi-Fi、走行動網路**開 `https://你的itinerary子網域`,看到登入頁、網址列有鎖頭。

> 家裡連主 Wi-Fi 的手機用這個網址連不連得到,要看路由器支不支援「NAT loopback」,沒實測過。連不到就先用行動網路。

### 9. 管理員後台(只走 SSH 通道)

**在 Windows** 開 PowerShell,執行後**不要關這個視窗**:

```powershell
ssh -L 8090:127.0.0.1:8090 <伺服器帳號>@<伺服器的Tailscale名稱>
```

用 Chrome 或 Edge 開 `http://localhost:8090/admin/login`,用第 6A 步的帳號登入。第一次會要求**綁定雙重驗證**,用手機的驗證器 App 掃 QR code,**把復原碼存好**。伺服器時鐘要準:`timedatectl` 要顯示 `System clock synchronized: yes`。

在「帳號管理」新增要測試的人的帳號。之後他們用 `https://你的itinerary子網域` 登入。

### 10. 每日備份

和 carwash 的 03:30 錯開,設在 03:00:

```bash
mkdir -p ~/itinerary/backups
(crontab -l 2>/dev/null; echo "0 3 * * * cd $HOME/itinerary && sh deploy/backup.sh >> backups/backup.log 2>&1") | crontab -
crontab -l | grep itinerary
sh ~/itinerary/deploy/backup.sh && ls -l ~/itinerary/backups/     # 先手動跑一次確認
```

保留最近 14 份。備份裡有密碼雜湊與雙重驗證金鑰,**不要放到公開的地方**。

### 11. 開機自動啟動與不休眠

carwash 已經能在這台伺服器上 24 小時運作,Itinerary 沿用同樣的條件:

```bash
systemctl is-enabled docker                       # 要是 enabled
grep -E '^HandleLidSwitch' /etc/systemd/logind.conf   # 筆電合蓋:應為 ignore(carwash 已在用,通常已設好)
```

容器設了 `restart: unless-stopped`,重開機後會自己起來。測試:`sudo reboot`,等 3 分鐘後跑 `carwash_check` 與第 8 步的 curl。

---

## 之後:更新 Itinerary

```bash
cd ~/itinerary
sh deploy/backup.sh                                          # 1. 先備份
docker tag itinerary-app:latest itinerary-app:before-update  # 2. 留舊映像檔
git pull                                                     # 3. 取得新版
docker compose up -d --build                                 # 4. 重建
docker compose logs app | grep -E 'Migrating schema|Started|ERROR' | tail -5
carwash_check
```

退回上一版:

```bash
cd ~/itinerary
docker compose stop app
docker tag itinerary-app:before-update itinerary-app:latest
docker compose up -d --no-build app
```

如果更新時紀錄裡出現 `Migrating schema`(資料庫結構改了),退回時還要還原第 1 步的備份:`sh deploy/restore.sh backups/檔名.sql.gz`。

## 撤回:Itinerary 出問題、要整個拿掉

依序執行,每一段都不碰 carwash:

```bash
# 1. 先讓 nginx 不再轉給 itinerary(carwash 照常)
sudo rm -f /etc/nginx/sites-enabled/itinerary
sudo nginx -t && sudo systemctl reload nginx
carwash_check

# 2. 停掉 itinerary 的容器(資料還留在 volume)
cd ~/itinerary && docker compose down

# 3. 確定不要了才做:刪憑證、刪資料、刪站台檔與排程
sudo certbot delete --cert-name "$IT_DOMAIN"
docker compose down -v                                      # 會刪掉 itinerary 的資料庫,不能復原
sudo rm -f /etc/nginx/sites-available/itinerary
crontab -l | grep -v 'itinerary' | crontab -
carwash_check
```

**nginx 被改壞、carwash 也打不開**(例如手動改到其他檔案)時,整個還原第 1 步的備份:

```bash
sudo tar xzf ~/nginx-before-itinerary.tgz -C /
sudo nginx -t && sudo systemctl reload nginx
carwash_check
```

> 注意:這會把 `/etc/nginx` 還原到第 1 步的狀態。之後如果 carwash 那邊也改過 nginx,那些改動會一起被還原。

TP-Link DDNS 留著無害(它只是把名稱指到你家);不要了就到路由器的動態 DNS 頁面登出或刪除。carwash 的 DuckDNS 不受影響。

## 測試期間要知道的限制

| 項目 | 狀況 |
| --- | --- |
| 登入次數 | 程式沒有限制,只靠 nginx 每個 IP 每分鐘 10 次。帳號一律用長密碼 |
| 雙重驗證金鑰 | 存在資料庫裡沒有加密,備份檔要保護好 |
| 忘記密碼 | 網站不會寄信,由管理員在後台重設 |
| 推播、主畫面 App、ICS 訂閱、「記住帳號」 | 都跟網址綁定。**先決定好正式網址再請大家安裝**,換網址要重來 |
| 伺服器資安 | `ufw` 與 `fail2ban` 是否已開還不知道(carwash 紀錄寫著待確認)。對外前建議 `ufw` 只開 22、80、443 |
| 兩個網站共用一台 | 記憶體不夠時兩邊都會變慢;用 `free -h`、`docker stats --no-stream` 觀察 |

## 疑難排解

| 狀況 | 檢查 |
| --- | --- |
| `app` 一直重啟 | `docker compose logs app`。常見是 `.env` 改過資料庫密碼(只在第一次建立時生效),測試站可以 `docker compose down -v` 重來 |
| 外網打開是 nginx 預設頁或 carwash | `server_name` 沒換成你的網域:`grep server_name /etc/nginx/sites-available/itinerary` |
| `502 Bad Gateway` | itinerary 沒在跑:`docker compose ps`、`curl -I http://127.0.0.1:8090/login` |
| certbot 失敗 | 網域還沒指到你家的對外 IP(第 2 步),或 80 埠沒有轉發到這台。錯誤訊息有 `too many certificates`/`rateLimited`:`tplinkdns.com` 是很多人共用的網域,Let's Encrypt 的每週憑證數量限制可能被別人用掉(**是否會發生沒有查證過**),隔幾天再試 |
| 登入後跑到 `http://` 打不開 | 站台檔少了 `X-Forwarded-Proto`,重新從範本複製 |
| 一直被回 `429` | 登入限流。等一分鐘;同一個 Wi-Fi 很多人同時登入時,把範本的 `rate=10r/m` 調高 |
| 管理員雙重驗證碼一直錯 | 伺服器與手機的時間都要自動校時 |
