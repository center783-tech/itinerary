package app.itinerary.user;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 使用者的介面顏色設定。主題色與模式都會被放進 CSS,所以只接受 {@code #rrggbb} 與固定的三種模式,
 * 其他一律拒絕(防止注入 CSS)。
 */
public record Theme(String accent, String mode) {

    public static final String DEFAULT_ACCENT = "#4f7cff";
    public static final List<String> MODES = List.of("system", "light", "dark");
    /** 設定頁上的快速選色。 */
    public static final List<String> PRESETS = List.of("#4f7cff", "#16a34a", "#9333ea", "#ea580c", "#e11d48", "#0d9488");

    /** 相對亮度超過這個值,白字的對比度就低於 3:1,改用深字。 */
    private static final double LIGHT_ACCENT_LUMINANCE = 0.30;

    private static final Pattern HEX = Pattern.compile("#[0-9a-fA-F]{6}");

    public static final Theme DEFAULT = new Theme(null, "system");

    /**
     * @param accent 空白或 null 代表預設主題色
     * @throws IllegalArgumentException 顏色格式或模式不對
     */
    public static Theme of(String accent, String mode) {
        String a = accent == null || accent.isBlank() ? null : accent.trim();
        if (a != null) {
            if (!HEX.matcher(a).matches()) {
                throw new IllegalArgumentException("顏色格式不正確");
            }
            a = a.toLowerCase(Locale.ROOT);
        }
        if (!MODES.contains(mode)) {
            throw new IllegalArgumentException("不支援的模式");
        }
        return new Theme(a, mode);
    }

    /** 表單上顯示的目前顏色(沒設定就是預設色)。 */
    public String effectiveAccent() {
        return accent == null ? DEFAULT_ACCENT : accent;
    }

    /**
     * 主題色底上的文字顏色:一般用白字(對比度至少約 3:1,和原本的藍色按鈕一致),
     * 只有主題色很亮(例如黃色)時改用深字,淺色主題色也讀得到。
     */
    public String onAccent() {
        String hex = effectiveAccent();
        double r = channel(Integer.parseInt(hex.substring(1, 3), 16));
        double g = channel(Integer.parseInt(hex.substring(3, 5), 16));
        double b = channel(Integer.parseInt(hex.substring(5, 7), 16));
        double luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b;
        return luminance <= LIGHT_ACCENT_LUMINANCE ? "#ffffff" : "#111111";
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** 蓋在 app.css 後面的 :root 設定。內容都是上面驗證過的值。 */
    public String css() {
        String scheme = switch (mode) {
            case "light" -> "light";
            case "dark" -> "dark";
            default -> "light dark";
        };
        return ":root{--accent:" + effectiveAccent() + ";--on-accent:" + onAccent() + ";color-scheme:" + scheme + "}";
    }
}
