-- 帳號層級:ADMIN(管理員,可用後台管理帳號,也能建立預約頁)、CREATOR(建立者,可以建立預約頁)、
-- MEMBER(一般使用者,不能建立預約頁,只能預約)。停用的帳號不能登入。
ALTER TABLE app_user ADD COLUMN role VARCHAR(10) NOT NULL DEFAULT 'MEMBER';
ALTER TABLE app_user ADD COLUMN enabled BOOLEAN NOT NULL DEFAULT TRUE;

-- 已經建立過預約頁的人升為建立者,免得升級後連自己的頁面都不能再建立新的。
UPDATE app_user SET role = 'CREATOR' WHERE id IN (SELECT owner_id FROM booking_page);

-- 預約頁「所有帳號都是共用編輯者」:打開後每個帳號(包含之後新增的)都能管理這個預約頁。
ALTER TABLE booking_page ADD COLUMN all_users_edit BOOLEAN NOT NULL DEFAULT FALSE;
