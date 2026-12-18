package ink.pengfei.lvguo.model;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从剧名识别季数，用于海报角标。
 *
 * 规则参考 producer 去重逻辑：
 * - 末尾的「第X季 / 第X部 / 第X期」以及省略「第」的写法；
 * - 末尾阿拉伯数字（如「剧名2」）和末尾中文数字（如「野神三」）；
 * - 额外支持括号季号：【二】【2】【第二季】【2季】等。
 *
 * 识别不到时返回 0，不猜测。
 */
public final class SeasonTitle {
    private SeasonTitle() {}

    private static final String NUM_CHARS = "0-9０-９零〇一二两三四五六七八九十百";
    private static final int MAX_EXPLICIT = 999;
    private static final int MAX_BARE = 99;

    private static final Pattern SEASON_SUFFIX = Pattern.compile(
            "(?:第\\s*)?([" + NUM_CHARS + "]+)\\s*[季部期]\\s*$");
    private static final Pattern BRACKET_SEASON = Pattern.compile(
            "[【\\[（(]\\s*((?:第\\s*)?[" + NUM_CHARS + "]+\\s*(?:[季部期])?)\\s*[】\\]）)]");
    private static final Pattern TRAILING_NUMBER = Pattern.compile("([0-9０-９]+)\\s*$");
    private static final Pattern TRAILING_CHINESE_NUMBER = Pattern.compile("([零〇一二两三四五六七八九十百]+)\\s*$");
    private static final Pattern NUM_RUN = Pattern.compile("[" + NUM_CHARS + "]+");

    /** 返回可以直接显示的角标文案（单个阿拉伯数字，如「4」）；无法识别返回 null。 */
    public static String badge(String title) {
        int n = seasonNumber(title);
        return n > 0 ? String.valueOf(n) : null;
    }

    /** 去掉末尾明确的「第X季/部/期」后缀；整名都是后缀时保留原值。 */
    public static String stripSeasonSuffix(String title) {
        String value = title == null ? "" : title.trim();
        if (value.isEmpty()) return "";
        String clean = SEASON_SUFFIX.matcher(value).replaceFirst("").trim();
        return clean.isEmpty() ? value : clean;
    }

    /** 出品分组用的标题 key：去掉季数后缀、括号季号和末尾季数数字，得到同系列的基础剧名。 */
    public static String groupKey(String title) {
        String value = title == null ? "" : title.trim();
        if (value.isEmpty()) return "";
        String s = value;

        Matcher suffix = SEASON_SUFFIX.matcher(s);
        if (suffix.find()) {
            int n = parseNumber(suffix.group(1));
            if (n > 0 && n <= MAX_EXPLICIT) s = s.substring(0, suffix.start()).trim();
        }

        s = stripBracketSeasons(s);

        Matcher trailing = TRAILING_NUMBER.matcher(s);
        if (trailing.find()) {
            int n = parseDigits(trailing.group(1));
            if (n > 0 && n <= MAX_BARE) s = s.substring(0, trailing.start()).trim();
        }
        Matcher trailingCn = TRAILING_CHINESE_NUMBER.matcher(s);
        if (trailingCn.find()) {
            int n = parseNumber(trailingCn.group(1));
            if (n > 0 && n <= MAX_EXPLICIT) s = s.substring(0, trailingCn.start()).trim();
        }
        return s.isEmpty() ? value : s;
    }

    private static String stripBracketSeasons(String text) {
        Matcher m = BRACKET_SEASON.matcher(text);
        StringBuffer out = new StringBuffer();
        boolean changed = false;
        while (m.find()) {
            String raw = m.group(1);
            Matcher num = NUM_RUN.matcher(raw);
            if (!num.find()) continue;
            int n = parseNumber(num.group());
            boolean explicit = raw.indexOf('第') >= 0 || raw.indexOf('季') >= 0
                    || raw.indexOf('部') >= 0 || raw.indexOf('期') >= 0;
            int max = explicit ? MAX_EXPLICIT : MAX_BARE;
            if (n > 0 && n <= max) {
                m.appendReplacement(out, "");
                changed = true;
            }
        }
        if (!changed) return text;
        m.appendTail(out);
        return out.toString().trim();
    }

    /** 返回识别出的季数；无法识别返回 0。 */
    public static int seasonNumber(String title) {
        if (title == null) return 0;
        String t = title.trim();
        if (t.isEmpty()) return 0;

        Matcher m = SEASON_SUFFIX.matcher(t);
        if (m.find()) {
            int n = parseNumber(m.group(1));
            if (n > 0 && n <= MAX_EXPLICIT) return n;
        }

        m = BRACKET_SEASON.matcher(t);
        while (m.find()) {
            String raw = m.group(1);
            Matcher num = NUM_RUN.matcher(raw);
            if (!num.find()) continue;
            int n = parseNumber(num.group());
            boolean explicit = raw.indexOf('第') >= 0 || raw.indexOf('季') >= 0
                    || raw.indexOf('部') >= 0 || raw.indexOf('期') >= 0;
            int max = explicit ? MAX_EXPLICIT : MAX_BARE;
            if (n > 0 && n <= max) return n;
        }

        m = TRAILING_NUMBER.matcher(t);
        if (m.find()) {
            int n = parseDigits(m.group(1));
            if (n > 0 && n <= MAX_BARE) return n;
        }

        m = TRAILING_CHINESE_NUMBER.matcher(t);
        if (m.find()) {
            int n = parseNumber(m.group(1));
            if (n > 0 && n <= MAX_EXPLICIT) return n;
        }
        return 0;
    }

    private static int parseNumber(String raw) {
        if (raw == null) return 0;
        String s = raw.replaceAll("\\s+", "");
        if (s.isEmpty()) return 0;

        boolean allDigits = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!isDigitChar(c)) { allDigits = false; break; }
        }
        if (allDigits) return parseDigits(s);

        int total = 0, current = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int d = chineseDigit(c);
            if (d >= 0) {
                current = d;
            } else if (c == '十') {
                if (current == 0) current = 1;
                total += current * 10;
                current = 0;
            } else if (c == '百') {
                if (current == 0) current = 1;
                total += current * 100;
                current = 0;
            } else {
                return 0;
            }
        }
        int n = total + current;
        return n > 0 ? n : 0;
    }

    private static int parseDigits(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        long n = 0;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            int d = digitValue(c);
            if (d < 0) return 0;
            n = n * 10 + d;
            if (n > MAX_EXPLICIT) return 0;
        }
        return (int) n;
    }

    private static boolean isDigitChar(char c) {
        return digitValue(c) >= 0;
    }

    private static int digitValue(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= '０' && c <= '９') return c - '０';
        return -1;
    }

    private static int chineseDigit(char c) {
        switch (c) {
            case '零': case '〇': return 0;
            case '一': return 1;
            case '二': case '两': return 2;
            case '三': return 3;
            case '四': return 4;
            case '五': return 5;
            case '六': return 6;
            case '七': return 7;
            case '八': return 8;
            case '九': return 9;
            default: return -1;
        }
    }
}
