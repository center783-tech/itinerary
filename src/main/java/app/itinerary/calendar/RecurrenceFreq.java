package app.itinerary.calendar;

import java.time.temporal.ChronoUnit;

/** How often an event repeats; the step is {@code interval} times this unit. */
public enum RecurrenceFreq {
    NONE(null, "不重複"),
    DAILY(ChronoUnit.DAYS, "每天"),
    WEEKLY(ChronoUnit.WEEKS, "每週"),
    MONTHLY(ChronoUnit.MONTHS, "每月"),
    YEARLY(ChronoUnit.YEARS, "每年");

    private final ChronoUnit unit;
    private final String label;

    RecurrenceFreq(ChronoUnit unit, String label) {
        this.unit = unit;
        this.label = label;
    }

    public ChronoUnit unit() { return unit; }
    public String getLabel() { return label; }
}
