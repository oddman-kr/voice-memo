package kr.oddman.voicememo;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** AI 답은 형식이 조금씩 흔들려요. 저장하기 전에 여기서 한 가지 모양으로 맞추고, 말이 안 되는 값은 버려요 */
public class Norm {
    private static final Pattern YMD = Pattern.compile("(?<!\\d)(\\d{4})\\s*[-/.년]\\s*(\\d{1,2})\\s*[-/.월]\\s*(\\d{1,2})(?!\\d)\\s*[일.]?");
    private static final Pattern PACKED = Pattern.compile("(?<!\\d)(\\d{4})(\\d{2})(\\d{2})(?!\\d)");
    private static final Pattern MD = Pattern.compile("(?<!\\d)(\\d{1,2})\\s*월\\s*(\\d{1,2})\\s*일");
    private static final Pattern REL = Pattern.compile("오늘|내일|모레|글피");
    private static final Pattern HM = Pattern.compile("(?<!\\d)(\\d{1,2}):(\\d{2})(?!\\d)(?::\\d{2}(?:[.,]\\d+)?)?\\s*(Z|[+-]\\d{2}:?\\d{2})?");
    private static final Pattern KO = Pattern.compile("(?<!\\d)(\\d{1,2})\\s*시\\s*(?:(\\d{1,2})\\s*분|(반))?");

    /** 'YYYY-MM-DD' 또는 'YYYY-MM-DD HH:mm'. 알아볼 수 없으면 null. base: 메모한 시각 */
    public static String date(String raw, long base) { return date(raw, base, ZoneId.systemDefault()); }

    static String date(String raw, long base, ZoneId zone) {
        if (raw == null) return null;
        String s = raw.trim().replace('\u00a0', ' ');
        if (s.isEmpty()) return null;
        LocalDateTime now = LocalDateTime.ofInstant(Instant.ofEpochMilli(base), zone);
        try {
            LocalDate d = null;
            String rest = s;
            Matcher m;
            if ((m = YMD.matcher(s)).find() || (m = PACKED.matcher(s)).find()) {
                d = day(num(m.group(1)), num(m.group(2)), num(m.group(3)));
                if (d == null) return null;
            } else if ((m = MD.matcher(s)).find()) {
                d = day(now.getYear(), num(m.group(1)), num(m.group(2)));
                if (d == null) return null;
                if (d.isBefore(now.toLocalDate().minusDays(31))) d = d.plusYears(1);
            } else if ((m = REL.matcher(s)).find()) {
                int add = m.group().equals("내일") ? 1 : m.group().equals("모레") ? 2 : m.group().equals("글피") ? 3 : 0;
                d = now.toLocalDate().plusDays(add);
            } else m = null;
            if (m != null) rest = s.substring(0, m.start()) + " " + s.substring(m.end());
            if (d != null && (d.getYear() < now.getYear() - 1 || d.getYear() > now.getYear() + 20)) return null;

            int h = -1, mi = 0;
            String zoneText = null;
            Matcher t = HM.matcher(rest), k = KO.matcher(rest);
            if (t.find()) {
                h = num(t.group(1)); mi = num(t.group(2)); zoneText = t.group(3);
            } else if (k.find()) {
                h = num(k.group(1)); mi = k.group(2) != null ? num(k.group(2)) : k.group(3) != null ? 30 : 0;
            } else if (rest.contains("정오")) h = 12;
            else if (rest.contains("자정")) h = 0;
            if (h < 0) return d == null ? null : d.toString();

            String low = rest.toLowerCase(Locale.ROOT).replace(".", "");
            boolean pm = low.contains("오후") || low.contains("저녁") || low.contains("밤") || low.contains("낮") || low.matches(".*\\bpm\\b.*") || low.matches(".*\\dpm.*");
            boolean am = low.contains("오전") || low.contains("아침") || low.contains("새벽") || low.matches(".*\\bam\\b.*") || low.matches(".*\\dam.*");
            if (pm && h < 12 && !(low.contains("낮") && h == 11)) h += 12;
            else if ((am || low.contains("밤")) && h == 12) h = am ? 0 : 24;
            if (h > 24 || mi > 59 || h == 24 && mi > 0) return d == null ? null : d.toString(); // 날짜만 맞으면 날짜라도 살려요
            if (d == null) { // 시각만 왔으면 메모한 뒤 가장 가까운 그 시각
                LocalDateTime x = now.toLocalDate().atStartOfDay().plusHours(h).plusMinutes(mi);
                if (!x.isAfter(now)) x = x.plusDays(1);
                return rest.matches(".*\\d+\\s*[-/.]\\s*\\d+.*") ? null : fmt(x); // 27-01-02 처럼 모르는 날짜가 섞였으면 추측하지 않아요
            }
            LocalDateTime x = d.atStartOfDay().plusDays(h / 24).withHour(h % 24).withMinute(mi);
            if (zoneText != null) {
                String z = zoneText.equals("Z") || zoneText.contains(":") ? zoneText : zoneText.substring(0, 3) + ":" + zoneText.substring(3);
                x = OffsetDateTime.of(x, java.time.ZoneOffset.of(z)).atZoneSameInstant(zone).toLocalDateTime();
            }
            return fmt(x);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int num(String s) { return Integer.parseInt(s); }

    private static LocalDate day(int y, int m, int d) {
        try { return LocalDate.of(y, m, d); } catch (RuntimeException e) { return null; }
    }

    private static String fmt(LocalDateTime x) { return x.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)); }

    /** JSON null이 글자 "null"로 온 것, 줄바꿈까지 정리한 한 줄 글 */
    public static String line(Object o) {
        if (!(o instanceof String || o instanceof Number || o instanceof Boolean)) return "";
        String s = o.toString().replaceAll("\\s+", " ").trim();
        return s.equalsIgnoreCase("null") ? "" : s;
    }

    public static String repeat(String r) {
        String s = r.toLowerCase(Locale.ROOT).replace(" ", "");
        switch (s) {
            case "daily": case "매일": case "everyday": return "daily";
            case "weekly": case "매주": return "weekly";
            case "monthly": case "매달": case "매월": return "monthly";
            case "yearly": case "annually": case "매년": case "해마다": return "yearly";
        }
        return null;
    }

    /** '월화수', '매일', '평일' → 요일 비트(월=1 … 일=64) */
    public static int days(String s) {
        if (s.contains("매일")) return 127;
        if (s.contains("평일")) return 31;
        if (s.contains("주말")) return 96;
        int out = 0;
        for (char ch : s.replace("요일", "").toCharArray()) { int i = "월화수목금토일".indexOf(ch); if (i >= 0) out |= 1 << i; }
        return out;
    }

    /** 50000, "50000", "5만원" → "50,000원" */
    public static String amount(String a) {
        if (a.isEmpty() || a.equals("-")) return null;
        long v = won(a);
        return v > 0 ? String.format(Locale.ROOT, "%,d원", v) : a;
    }

    /** "1만 5천원", "50,000원", "3.5만" → 원 단위 숫자. 금액 말고 다른 말이 섞였으면 0 */
    public static long won(String a) {
        String s = a.replace(",", "").replaceAll("\\s+", "");
        if (!s.matches("(?:\\d+(?:\\.\\d+)?(?:억|만|천|백)?)+원?")) return 0;
        Matcher m = Pattern.compile("(\\d+(?:\\.\\d+)?)(억|만|천|백)?").matcher(s);
        double sum = 0, last = Double.MAX_VALUE;
        try {
            while (m.find()) {
                String u = m.group(2);
                double x = Double.parseDouble(m.group(1)), unit = u == null ? 1 : u.equals("억") ? 1e8 : u.equals("만") ? 1e4 : u.equals("천") ? 1e3 : 100;
                if (unit >= last) return 0; // 큰 단위부터 차례로 나올 때만
                last = unit;
                sum += x * unit;
            }
        } catch (NumberFormatException e) {
            return 0;
        }
        return sum < 1 || sum > 1e12 ? 0 : Math.round(sum);
    }

    private static String bare(String s) { return s.replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase(Locale.ROOT); }

    /** AI가 쓴 분류 이름을 내 분류 중 하나로. 못 찾으면 other */
    public static String category(String raw, List<String> cats, String other) {
        String s = raw.trim();
        if (cats.contains(s)) return s;
        String b = bare(s), head = bare(s.split("[:(]", 2)[0]);
        if (b.isEmpty()) return other;
        for (String c : cats) if (bare(c).equals(b)) return c;
        for (String c : cats) if (!head.isEmpty() && bare(c).equals(head)) return c;
        String ko = null;
        switch (b) {
            case "todo": case "task": case "tasks": ko = "할일"; break;
            case "coupang": ko = "쿠팡"; break;
            case "daiso": ko = "다이소"; break;
            case "transfer": case "remittance": ko = "송금"; break;
        }
        for (String c : cats) if (bare(c).equals(ko)) return c;
        return other;
    }
}
