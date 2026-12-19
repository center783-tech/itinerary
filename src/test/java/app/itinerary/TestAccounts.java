package app.itinerary;

import app.itinerary.user.EmailAlreadyUsedException;
import app.itinerary.user.UserService;

/** 測試用:網站沒有註冊頁,改用服務直接建立帳號(密碼一律 correct-horse)。 */
final class TestAccounts {

    private TestAccounts() {
    }

    static void create(UserService users, String email, String displayName) {
        try {
            users.register(email, "correct-horse", displayName);
        } catch (EmailAlreadyUsedException alreadyThere) {
            // 同一個測試資料庫裡重複建立時沿用既有帳號,和原本重複註冊被拒絕的效果相同。
        }
    }
}
