# Itinerary

開源、可自行架設的共用行事曆：每人有自己的行事曆，可以建立共用行事曆並設定誰能編輯，還有類似 Google 日曆「預約時間表」的預約頁。

技術：Java 21、Spring Boot 4.2、Thymeleaf、Spring Security（Email 密碼與 Google 登入）、MySQL 8.4、Flyway、Docker Compose。

## 目前進度

| 階段 | 內容 | 狀態 |
| --- | --- | --- |
| 1 | 專案骨架、Docker Compose（MySQL）、登入（帳號由管理者建立）、Google 登入、自動建立個人行事曆 | 完成 |
| 2 | 月／週／日檢視、活動新增修改刪除、重複活動(固定台北時間) | 完成 |
| 3 | 共用行事曆、邀請、權限設定、疊加顯示 | 完成 |
| 4 | 公開預約頁 | 完成 |
| 5 | 手機 PWA、推播提醒、ICS 訂閱、部署 | 完成 |

## 功能

- 個人與共用行事曆,月／週／日檢視,重複活動,多人權限(擁有者、可編輯、唯讀、只看忙碌時段)。
- 預約頁:每週固定或指定日期,每個預約點自訂開始與結束;預約者要登入,主人可設定每個帳號最多預約幾個時段(預設 1)。建立者可以用 Email 加入共用編輯者(或一鍵讓所有帳號都成為共用編輯者)一起修改、取消預約或刪除預約頁,其他人只能預約。
- 帳號管理:管理員在「帳號管理」頁新增帳號並設定層級(管理員 / 建立者 / 一般使用者),也能重設密碼與停用帳號;只有管理員與建立者能建立預約頁。
- 手機:可安裝到主畫面(PWA),活動快開始與有人預約時推播通知,並可用 ICS 網址訂閱到 Google 日曆或 iPhone 日曆。

## 用 Docker 啟動

```bash
cp .env.example .env    # 填入資料庫密碼
docker compose up -d --build
```

網站沒有註冊功能。第一個管理員用 SQL 建立，之後的帳號由管理員在網站的「帳號管理」頁新增，步驟見 [DEPLOY.md 的「新增帳號」](DEPLOY.md#新增帳號)。建好後打開 http://localhost:8080 登入。

## 正式部署

要放到網路上讓別人用(自動 HTTPS、手機安裝與推播都需要),請看 [DEPLOY.md](DEPLOY.md)。
和其他網站共用一台已有 nginx 的家用 Ubuntu 伺服器(含撤回步驟、登入限流、管理後台只走 SSH 通道),請看 [LAPTOP.md](LAPTOP.md)。

## 開啟 Google 登入（選用）

1. 到 [Google Cloud Console](https://console.cloud.google.com/apis/credentials) 建立「OAuth 用戶端 ID」，類型選「網頁應用程式」。
2. 「已授權的重新導向 URI」填 `https://你的網域/login/oauth2/code/google`（本機測試用 `http://localhost:8080/login/oauth2/code/google`）。
3. 把用戶端 ID 與密鑰填進 `.env` 的 `SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_GOOGLE_*` 三行，取消註解後重新啟動。

**目前預設是關閉的**:除了填好上面三行,還要在 `.env` 加 `ITINERARY_GOOGLE_LOGIN_ENABLED=true` 才會啟用;沒打開時,即使憑證還在,登入頁也沒有 Google 按鈕,`/oauth2/**` 與 `/login/oauth2/**` 都不可用。打開並有設定時登入頁會出現「使用 Google 帳號登入」。用 Google 登入且 Email 已驗證時，會自動連結到同 Email 的既有帳號。

## 開發

需要 Java 21。測試用記憶體資料庫 H2（MySQL 模式），不需要 Docker；有 Docker 時會另外對真正的 MySQL 跑一次資料表遷移測試。

```bash
./mvnw test
```

本機直接執行時，先啟動資料庫：`docker compose up -d db`，再執行 `./mvnw spring-boot:run`（預設連 `localhost:3306`，帳密見 `application.yml`）。

## 授權

[MIT](LICENSE)
