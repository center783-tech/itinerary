package app.itinerary.booking;

/** 預約頁的開放方式:二選一。 */
public enum ScheduleMode {
    /** 每週固定:選星期幾,每週都有。 */
    WEEKLY("每週固定"),
    /** 指定日期:一個個挑實際的日期,只有那幾天開放。 */
    DATES("指定日期");

    private final String label;

    ScheduleMode(String label) {
        this.label = label;
    }

    public String getLabel() { return label; }
}
