# AGENTS.md

本檔記錄專案現況與每一次更動。之後任何程式、設定、資料表或文件的變更,都要在「更動紀錄」補上一筆。

## 專案概要

開源、可自行架設的共用行事曆。技術:Java 21、Spring Boot 4.2、Thymeleaf、Spring Security(Email 密碼與 Google 登入)、MySQL 8.4、Flyway、Docker Compose。

## 目前進度

| 階段 | 內容 | 狀態 |
| --- | --- | --- |
| 1 | 專案骨架、Docker Compose(MySQL)、註冊登入、Google 登入、自動建立個人行事曆 | 完成 |
| 2 | 月/週/日檢視、活動新增修改刪除、重複活動、時區 | 未開始 |
| 3 | 共用行事曆、邀請、權限設定、疊加顯示 | 未開始 |
| 4 | 公開預約頁 | 未開始 |
| 5 | 手機 PWA、推播提醒、ICS 訂閱、部署 | 未開始 |

## 程式結構(`src/main/java/app/itinerary/`)

- `user/`:`AppUser`、`AppUserRepository`、`UserService`、`EmailAlreadyUsedException`
- `security/`:`SecurityConfig`、`PasswordUserDetailsService`、`GoogleOidcUserService`、`ItineraryPrincipal`
- `calendar/`:`Calendar`、`CalendarMember`、`CalendarRole`、`CalendarService` 與對應 Repository
- `web/`:`AuthController`、`HomeController`、`RegistrationForm`
- 資料庫遷移:`src/main/resources/db/migration/V1__users_and_calendars.sql`
- 測試:`AuthFlowTest`、`UserServiceTest`、`GoogleLoginConfigTest`、`MySqlMigrationTest`

## 已知問題

- 尚未推上 GitHub(等 GitHub 帳號連結後建立私人 itinerary 專案)。
- `MySqlMigrationTest` 需要 Docker,沒有 Docker 時會自動略過。

## 更動紀錄

最新的放最上面。

### 2026-12-19
- 刪除 Initializr 殘留的 `app.itinerary.itinerary` 套件(重複的 `ItineraryApplication`、`ItineraryApplicationTests`、`TestcontainersConfiguration`、`TestItineraryApplication`)與重複的 `application.properties`,設定統一放在 `application.yml`。
- `pom.xml`:H2 的 scope 由 runtime 改為 test(只給測試用,正式環境用 MySQL);補上專案說明與 MIT 授權資訊。
- 建立 git 儲存庫並做第一次提交。
- 驗證:`./mvnw test` 共 13 個測試,12 個通過、1 個(MySQL 實機測試)因無 Docker 略過。
- 建立本檔,寫入專案現況作為基準。
