package app.itinerary.calendar;

/** Access level on one calendar, modelled on Google Calendar ACL roles. */
public enum CalendarRole {
    /** Full control, including sharing and deleting the calendar. */
    OWNER,
    /** Can create, change and delete events. */
    EDITOR,
    /** Can see events and their details. */
    VIEWER,
    /** Can only see when the calendar is busy. */
    FREE_BUSY;

    public boolean canEditEvents() {
        return this == OWNER || this == EDITOR;
    }

    public boolean canManageMembers() {
        return this == OWNER;
    }
}
