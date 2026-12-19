package app.itinerary.calendar;

/** Access level on one calendar, modelled on Google Calendar ACL roles. */
public enum CalendarRole {
    /** Full control, including sharing and deleting the calendar. */
    OWNER("擁有者"),
    /** Can create, change and delete events. */
    EDITOR("可編輯"),
    /** Can see events and their details. */
    VIEWER("唯讀"),
    /** Can only see when the calendar is busy. */
    FREE_BUSY("只看忙碌時段");

    private final String label;

    CalendarRole(String label) {
        this.label = label;
    }

    public String getLabel() { return label; }

    public boolean canEditEvents() {
        return this == OWNER || this == EDITOR;
    }

    public boolean canManageMembers() {
        return this == OWNER;
    }
}
