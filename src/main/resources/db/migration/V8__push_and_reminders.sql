-- 每個使用者要在活動開始前幾分鐘收到提醒;0 代表不提醒。
ALTER TABLE app_user ADD COLUMN reminder_minutes INT NOT NULL DEFAULT 10;

-- 伺服器自己的設定值,目前只放推播用的 VAPID 金鑰(第一次啟動時產生,之後一直沿用)。
CREATE TABLE app_setting (
    name          VARCHAR(64) NOT NULL,
    setting_value TEXT        NOT NULL,
    PRIMARY KEY (name)
);

-- 一個使用者可以在多個裝置各訂閱一次。endpoint 很長,不適合直接當唯一鍵,所以另存它的 SHA-256。
CREATE TABLE push_subscription (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    user_id       BIGINT       NOT NULL,
    endpoint      TEXT         NOT NULL,
    endpoint_hash CHAR(64)     NOT NULL,
    p256dh        VARCHAR(255) NOT NULL,
    auth          VARCHAR(255) NOT NULL,
    created_at    DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_push_endpoint UNIQUE (endpoint_hash),
    CONSTRAINT fk_push_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);

CREATE INDEX idx_push_user ON push_subscription (user_id);

-- 已經提醒過的場次,避免同一場被重複提醒。重複活動每一場是不同的 occurrence_start。
CREATE TABLE sent_reminder (
    id               BIGINT      NOT NULL AUTO_INCREMENT,
    user_id          BIGINT      NOT NULL,
    event_id         BIGINT      NOT NULL,
    occurrence_start DATETIME(6) NOT NULL,
    sent_at          DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_sent_reminder UNIQUE (user_id, event_id, occurrence_start),
    CONSTRAINT fk_sent_reminder_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_sent_reminder_event FOREIGN KEY (event_id) REFERENCES calendar_event (id) ON DELETE CASCADE
);
