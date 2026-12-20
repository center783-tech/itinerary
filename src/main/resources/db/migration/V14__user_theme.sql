-- 每個使用者自己的介面顏色:主題色(#rrggbb,空白代表用預設)與明暗模式(system 跟隨系統 / light / dark)。
ALTER TABLE app_user ADD COLUMN theme_accent VARCHAR(7) NULL;
ALTER TABLE app_user ADD COLUMN theme_mode VARCHAR(6) NOT NULL DEFAULT 'system';
