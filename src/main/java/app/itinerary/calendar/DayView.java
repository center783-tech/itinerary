package app.itinerary.calendar;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Everything one day cell or column needs to draw. {@code items} is every occurrence that
 * touches the day (month view); {@code allDayItems} and {@code segments} split them into the
 * all-day strip and the positioned time blocks (week and day views).
 */
public record DayView(
        LocalDate date,
        boolean inMonth,
        boolean today,
        List<Occurrence> items,
        List<Occurrence> allDayItems,
        List<Segment> segments) {

    /** A timed occurrence placed on the day's 24-hour column; minutes count from midnight. */
    public record Segment(Occurrence occurrence, int top, int height, int lane, int lanes) {
        /** 很短的活動(45 分鐘以內)畫出來只有一兩行高,畫面要把時間與標題排成同一行才放得下。 */
        public boolean isCompact() {
            return height <= 45;
        }
    }

    /** Shortest block drawn, so a 5-minute event is still clickable. */
    private static final int MIN_BLOCK_MINUTES = 30;

    /** {@code occurrences} must be sorted already; they are filtered down to this day. */
    public static DayView of(LocalDate date, boolean inMonth, LocalDate today, List<Occurrence> occurrences) {
        List<Occurrence> items = occurrences.stream().filter(o -> o.coversDate(date)).toList();
        List<Occurrence> allDay = items.stream().filter(Occurrence::allDay).toList();
        List<Occurrence> timed = items.stream().filter(o -> !o.allDay()).toList();
        return new DayView(date, inMonth, date.equals(today), items, allDay, layout(date, timed));
    }

    private record Block(Occurrence occurrence, int top, int bottom) {
    }

    private record Placed(Block block, int lane) {
    }

    /**
     * 排出一天內時間格的位置。時間重疊的活動要並排,不能蓋在一起。
     * <p>做法:
     * <ol>
     *   <li>先把每個活動換成「從當天第幾分鐘到第幾分鐘」。跨午夜的活動在這一天會被截在 0 或 1440。</li>
     *   <li>依開始時間排序,把互相連鎖重疊的活動分成一群(cluster):下一個活動的開始時間
     *       已經不早於群內最晚的結束時間,就表示新的一群開始了。</li>
     *   <li>群內用貪心法分欄(lane):每個活動放進第一條「已經空出來」的欄,
     *       沒有就開新欄。群內總欄數決定每個活動的寬度是 1/欄數。</li>
     * </ol>
     * 分群是為了讓沒有重疊的活動仍然佔滿整個寬度,不會因為別處擠了三個就跟著變窄。
     */
    private static List<Segment> layout(LocalDate date, List<Occurrence> timed) {
        List<Block> blocks = new ArrayList<>();
        for (Occurrence o : timed) {
            // 活動不是從今天開始 → 從 0 分鐘起畫;不是今天結束 → 畫到 1440 分鐘(午夜)。
            int top = o.start().toLocalDate().equals(date) ? minuteOfDay(o.start().toLocalTime().toSecondOfDay()) : 0;
            int bottom = o.end().toLocalDate().equals(date) ? minuteOfDay(o.end().toLocalTime().toSecondOfDay()) : 24 * 60;
            // 太短的活動撐到最小高度,不然 5 分鐘的活動會細到點不到。
            blocks.add(new Block(o, top, Math.min(24 * 60, Math.max(bottom, top + MIN_BLOCK_MINUTES))));
        }
        // 開始早的在前;開始時間相同時,結束晚的(比較長的)在前,讓它占靠左的欄。
        blocks.sort(Comparator.comparingInt(Block::top).thenComparing(Comparator.comparingInt(Block::bottom).reversed()));

        List<Segment> segments = new ArrayList<>();
        List<Placed> cluster = new ArrayList<>();
        // laneEnds[i] = 第 i 欄目前最後一個活動結束的分鐘數,用來判斷這欄有沒有空。
        List<Integer> laneEnds = new ArrayList<>();
        int clusterEnd = -1;
        for (Block block : blocks) {
            if (!cluster.isEmpty() && block.top() >= clusterEnd) {
                // 這個活動和前一群完全沒有重疊:前一群結算,從新的一群重新開始分欄。
                flush(cluster, laneEnds.size(), segments);
                cluster.clear();
                laneEnds.clear();
                clusterEnd = -1;
            }
            // 找第一條已經空出來的欄(結束時間不晚於這個活動的開始)。
            int lane = 0;
            while (lane < laneEnds.size() && laneEnds.get(lane) > block.top()) {
                lane++;
            }
            if (lane == laneEnds.size()) {
                laneEnds.add(block.bottom()); // 都被占住,開新的一欄
            } else {
                laneEnds.set(lane, block.bottom());
            }
            cluster.add(new Placed(block, lane));
            clusterEnd = Math.max(clusterEnd, block.bottom());
        }
        flush(cluster, laneEnds.size(), segments);
        return segments;
    }

    /** 一群排完之後才知道總共幾欄,這時才能替群內每個活動算寬度。 */
    private static void flush(List<Placed> cluster, int lanes, List<Segment> out) {
        for (Placed p : cluster) {
            Block b = p.block();
            out.add(new Segment(b.occurrence(), b.top(), b.bottom() - b.top(), p.lane(), lanes));
        }
    }

    private static int minuteOfDay(int secondOfDay) {
        return secondOfDay / 60;
    }
}
