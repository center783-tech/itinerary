# Itinerary

開源、可自行架設的共用行事曆：每人有自己的行事曆，可以建立共用行事曆並設定誰能編輯，還有類似 Google 日曆「預約時間表」的公開預約頁。

技術：Java 21、Spring Boot 4.2、Thymeleaf、Spring Security（Email 密碼與 Google 登入）、MySQL 8.4、Flyway、Docker Compose。

## 目前進度

| 階段 | 內容 | 狀態 |
| --- | --- | --- |
| 1 | 專案骨架、Docker Compose（MySQL）、註冊登入、Google 登入、自動建立個人行事曆 | 完成 |
| 2 | 月／週／日檢視、活動新增修改刪除、重複活動、時區 | 未開始 |
| 3 | 共用行事曆、邀請、權限設定、疊加顯示 | 未開始 |
| 4 | 公開預約頁 | 未開始 |
| 5 | 手機 PWA、推播提醒、ICS 訂閱、部署 | 未開始 |

## 用 Docker 啟動

```bash
cp .env.example .env    # 填入資料庫密碼
docker compose up -d --build
```

打開 http://localhost:8080 ，註冊帳號即可使用。

## 開啟 Google 登入（選用）

1. 到 [Google Cloud Console](https://console.cloud.google.com/apis/credentials) 建立「OAuth 用戶端 ID」，類型選「網頁應用程式」。
2. 「已授權的重新導向 URI」填 `https://你的網域/login/oauth2/code/google`（本機測試用 `http://localhost:8080/login/oauth2/code/google`）。
3. 把用戶端 ID 與密鑰填進 `.env` 的 `SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_GOOGLE_*` 三行，取消註解後重新啟動。

有設定時登入頁會出現「使用 Google 帳號登入」。用 Google 登入且 Email 已驗證時，會自動連結到同 Email 的既有帳號。

## 開發

需要 Java 21。測試用記憶體資料庫 H2（MySQL 模式），不需要 Docker；有 Docker 時會另外對真正的 MySQL 跑一次資料表遷移測試。

```bash
./mvnw test
```

本機直接執行時，先啟動資料庫：`docker compose up -d db`，再執行 `./mvnw spring-boot:run`（預設連 `localhost:3306`，帳密見 `application.yml`）。

## 授權

[MIT](LICENSE)
