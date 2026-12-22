-- 管理員雙重驗證(TOTP):密鑰、是否啟用、最後一次用掉的時間步(防重放)、連續失敗次數與鎖定時間。
ALTER TABLE app_user ADD COLUMN totp_secret VARCHAR(64) NULL;
ALTER TABLE app_user ADD COLUMN totp_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE app_user ADD COLUMN totp_last_step BIGINT NULL;
ALTER TABLE app_user ADD COLUMN totp_failed_count INT NOT NULL DEFAULT 0;
ALTER TABLE app_user ADD COLUMN totp_locked_until DATETIME(6) NULL;

-- 一次性復原碼(只存雜湊),手機遺失時用來登入。帳號刪除時一起刪除。
CREATE TABLE admin_recovery_code (
    id        BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id   BIGINT       NOT NULL,
    code_hash VARCHAR(100) NOT NULL,
    used_at   DATETIME(6)  NULL,
    CONSTRAINT fk_admin_recovery_code_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE INDEX idx_admin_recovery_code_user ON admin_recovery_code (user_id);
