-- ICS 訂閱連結用的私密代號:知道這串代號的人就能讀這個使用者看得到的行程,所以要猜不到,也要能隨時重設。
ALTER TABLE app_user ADD COLUMN ics_token VARCHAR(40);
CREATE UNIQUE INDEX uk_app_user_ics_token ON app_user (ics_token);
