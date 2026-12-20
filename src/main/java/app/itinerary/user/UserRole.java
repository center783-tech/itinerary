package app.itinerary.user;

/** 帳號層級。存在 {@code app_user.role}。 */
public enum UserRole {
    /** 管理員:只有獨立的後台(/admin):新增帳號、設定層級、重設密碼、停用帳號。沒有行事曆、預約頁,也不能用 Google 登入。 */
    ADMIN("管理員"),
    /** 建立者:可以建立預約頁。 */
    CREATOR("建立者"),
    /** 一般使用者:不能建立預約頁,只能預約(除非被加為某個預約頁的共用編輯者)。 */
    MEMBER("一般使用者");

    private final String label;

    UserRole(String label) {
        this.label = label;
    }

    public String getLabel() { return label; }

    public boolean canCreateBookingPages() {
        return this == CREATOR;
    }
}
