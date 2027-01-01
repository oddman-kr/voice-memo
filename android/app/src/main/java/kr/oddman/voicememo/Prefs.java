package kr.oddman.voicememo;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class Prefs {
    /** 짧은 메모: 가장 빠른 Flash-Lite (생각 단계 최소) */
    public static final String DEFAULT_MODEL = "gemini-flash-lite-latest";
    /** 회의 요약: 조금 더 똑똑한 Flash */
    public static final String MEETING_MODEL = "gemini-flash-latest";
    /** 모델 이름이 없을 때 차례로 시도 */
    public static final String[] FALLBACKS = {"gemini-3.5-flash-lite", "gemini-2.5-flash-lite", "gemini-2.5-flash"};
    public static final String FALLBACK_MODEL = "gemini-2.5-flash";
    public static final String DEFAULT_CATS = "할 일, 송금, 쿠팡, 다이소, 기타";
    public static final String OTHER = "기타";

    static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("cfg", Context.MODE_PRIVATE);
    }

    public static String key(Context c) { return sp(c).getString("key", "").trim(); }

    public static String model(Context c) {
        String m = sp(c).getString("model", "").trim();
        // 예전 기본값(느린 모델)으로 저장된 경우 새 기본값으로
        return m.isEmpty() || m.equals("gemini-flash-latest") ? DEFAULT_MODEL : m;
    }

    public static String catsRaw(Context c) { return sp(c).getString("cats", DEFAULT_CATS); }

    // ---------- 분류(카테고리) ----------

    /** 분류 하나. role은 이름을 바꿔도 따라가는 쓰임새(송금 버튼, 쿠팡 검색 등) */
    public static class Cat {
        public String name, icon, hint, role;
        public int color;

        public Cat(String name, String icon, int color, String hint, String role) {
            this.name = name; this.icon = icon; this.color = color; this.hint = hint == null ? "" : hint; this.role = role == null ? "" : role;
        }

        JSONObject json() throws Exception {
            return new JSONObject().put("name", name).put("icon", icon).put("color", color).put("hint", hint).put("role", role);
        }
    }

    public static final String[] ICONS = {"task", "send", "cart", "basket", "label", "place", "person", "event", "bell", "phone", "more"};
    /** [글자색, 배경색] — 앞의 다섯 개는 기본 분류 색 */
    public static final int[][] PALETTE = {
            {0xFF6B5CE7, 0xFFF3F0FF}, {0xFF119E7A, 0xFFE8F7F1}, {0xFFF2633A, 0xFFFFF1EC}, {0xFFE0468A, 0xFFFFEEF5},
            {0xFF6B7684, 0xFFF2F3F5}, {0xFF3182F6, 0xFFE8F3FF}, {0xFFD99A00, 0xFFFFF6E0}, {0xFF0098B3, 0xFFE3F6FA},
            {0xFF8B5E3C, 0xFFF5EEE8}};

    static Cat builtIn(String name) {
        switch (name) {
            case "할 일": return new Cat(name, "task", 0, "언제까지 해야 하는 일이나 일정", "todo");
            case "송금": return new Cat(name, "send", 1, "누군가에게 돈을 보내거나 갚아야 하는 것", "money");
            case "쿠팡": return new Cat(name, "cart", 2, "쿠팡에서 살 것", "coupang");
            case "다이소": return new Cat(name, "basket", 3, "다이소에서 살 것", "");
            case "기타": return new Cat(name, "more", 4, "어디에도 안 맞는 것", "other");
        }
        return null;
    }

    private static String cacheKey;
    private static List<Cat> cache;

    /** 목록을 그릴 때 항목마다 부르니까 설정이 바뀌었을 때만 새로 읽어요. 돌려주는 목록은 복사본 */
    public static synchronized List<Cat> catDefs(Context c) {
        String k = sp(c).getString("catDefs", "") + "\u0000" + catsRaw(c);
        if (cache == null || !k.equals(cacheKey)) { cache = readCats(c); cacheKey = k; }
        List<Cat> out = new ArrayList<>(cache.size());
        for (Cat x : cache) out.add(new Cat(x.name, x.icon, x.color, x.hint, x.role));
        return out;
    }

    private static List<Cat> readCats(Context c) {
        List<Cat> out = new ArrayList<>();
        String raw = sp(c).getString("catDefs", null);
        if (raw != null) {
            try {
                JSONArray a = new JSONArray(raw);
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    String n = o.optString("name", "").trim();
                    if (n.isEmpty() || find(out, n) != null) continue;
                    out.add(new Cat(n, o.optString("icon", "label"), o.optInt("color", 5), o.optString("hint", ""), o.optString("role", "")));
                }
            } catch (Exception ignored) { out.clear(); }
        }
        if (out.isEmpty()) {
            // 예전 방식(쉼표 목록)에서 옮겨오기
            int extra = 5;
            for (String s : catsRaw(c).split(",")) {
                String t = s.trim();
                if (t.isEmpty() || find(out, t) != null) continue;
                Cat b = builtIn(t);
                out.add(b != null ? b : new Cat(t, "label", extra++ % PALETTE.length, "", ""));
            }
        }
        Cat other = null;
        for (Cat x : out) if ("other".equals(x.role)) other = x;
        if (other == null) other = find(out, OTHER);
        if (other == null) other = builtIn(OTHER);
        else other.role = "other";
        out.remove(other);
        out.add(other); // '기타'는 항상 마지막
        return out;
    }

    public static void saveCatDefs(Context c, List<Cat> cats) {
        JSONArray a = new JSONArray();
        try { for (Cat x : cats) a.put(x.json()); } catch (Exception ignored) { }
        sp(c).edit().putString("catDefs", a.toString()).apply();
    }

    static Cat find(List<Cat> l, String name) {
        for (Cat x : l) if (x.name.equals(name)) return x;
        return null;
    }

    public static Cat cat(Context c, String name) { return name == null ? null : find(catDefs(c), name); }

    /** 쓰임새(role)로 분류 이름 찾기. 없으면 null */
    public static String nameOfRole(Context c, String role) {
        for (Cat x : catDefs(c)) if (role.equals(x.role)) return x.name;
        return null;
    }

    public static boolean isRole(Context c, String name, String role) {
        Cat x = cat(c, name);
        return x != null && role.equals(x.role);
    }

    /** 어디에도 안 맞을 때 넣는 분류의 지금 이름 */
    public static String otherName(Context c) {
        List<Cat> l = catDefs(c);
        return l.get(l.size() - 1).name;
    }

    public static List<String> cats(Context c) {
        List<String> out = new ArrayList<>();
        for (Cat x : catDefs(c)) out.add(x.name);
        return out;
    }

    public static boolean briefOn(Context c) { return sp(c).getBoolean("briefOn", true); }

    public static int briefMinutes(Context c) { return sp(c).getInt("briefMin", 8 * 60 + 30); }

    public static void setBrief(Context c, boolean on, int minutes) {
        sp(c).edit().putBoolean("briefOn", on).putInt("briefMin", minutes).apply();
    }

    public static boolean calOn(Context c) { return sp(c).getBoolean("calOn", false); }

    public static void setCalOn(Context c, boolean on) { sp(c).edit().putBoolean("calOn", on).apply(); }

    public static long calId(Context c) { return sp(c).getLong("calId", -1); }

    public static void setCalId(Context c, long id) { sp(c).edit().putLong("calId", id).apply(); }

    public static void save(Context c, String key, String cats, String model) {
        sp(c).edit().putString("key", key.trim()).putString("cats", cats).putString("model", model.trim()).apply();
    }
}
