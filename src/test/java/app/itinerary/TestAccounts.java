package app.itinerary;

import app.itinerary.user.EmailAlreadyUsedException;
import app.itinerary.user.UserRole;
import app.itinerary.user.UserService;

/** 測試用:網站沒有註冊頁,改用服務直接建立帳號(密碼一律 correct-horse)。 */
final class TestAccounts {

    private TestAccounts() {
    }

    /** 建立「建立者」層級的帳號(能建立預約頁),大部分測試都需要。 */
    static void create(UserService users, String email, String displayName) {
        create(users, email, displayName, UserRole.CREATOR);
    }

    static void create(UserService users, String email, String displayName, UserRole role) {
        try {
            users.register(email, "correct-horse", displayName, role);
        } catch (EmailAlreadyUsedException alreadyThere) {
            // 同一個測試資料庫裡重複建立時沿用既有帳號,和原本重複註冊被拒絕的效果相同。
        }
    }
}
