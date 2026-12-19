package app.itinerary.user;

/** 這個 Google 帳號沒有對應的 Itinerary 帳號(帳號要先由管理者建立),或帳號已停用。 */
public class AccountNotProvisionedException extends RuntimeException {

    public AccountNotProvisionedException(String email) {
        super("No account for " + email + "; ask the administrator to create one");
    }
}
