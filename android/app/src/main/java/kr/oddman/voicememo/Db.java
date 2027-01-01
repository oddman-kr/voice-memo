package kr.oddman.voicememo;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Db extends SQLiteOpenHelper {
    private static Db inst;

    public static synchronized Db get(Context c) {
        if (inst == null) inst = new Db(c.getApplicationContext());
        return inst;
    }

    private Db(Context c) { super(c, "memo.db", null, 5); }

    @Override
    public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE memo(id INTEGER PRIMARY KEY AUTOINCREMENT, path TEXT, created INTEGER, duration INTEGER, transcript TEXT, status TEXT, error TEXT, kind TEXT DEFAULT 'memo', title TEXT, summary TEXT, actions TEXT)");
        d.execSQL("CREATE TABLE item(id INTEGER PRIMARY KEY AUTOINCREMENT, memo_id INTEGER, category TEXT, text TEXT, due TEXT, amount TEXT, person TEXT, done INTEGER DEFAULT 0, created INTEGER, event_id INTEGER DEFAULT 0, repeat TEXT, place TEXT, note TEXT, orig TEXT, edited INTEGER DEFAULT 0, next_id INTEGER DEFAULT 0, day INTEGER DEFAULT 0)");
        indexes(d);
        d.execSQL("CREATE TABLE place(id INTEGER PRIMARY KEY AUTOINCREMENT, category TEXT, name TEXT, lat REAL, lng REAL)");
    }

    private static void indexes(SQLiteDatabase d) {
        d.execSQL("CREATE INDEX IF NOT EXISTS item_memo ON item(memo_id)");
        d.execSQL("CREATE INDEX IF NOT EXISTS item_done ON item(done)");
        d.execSQL("CREATE INDEX IF NOT EXISTS memo_created ON memo(created)");
        d.execSQL("CREATE INDEX IF NOT EXISTS memo_status ON memo(status)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase d, int o, int n) {
        if (o < 2) d.execSQL("ALTER TABLE item ADD COLUMN event_id INTEGER DEFAULT 0");
        if (o < 4) d.execSQL("ALTER TABLE item ADD COLUMN note TEXT"); // 항목마다 적는 자세한 내용
        if (o < 5) {
            d.execSQL("ALTER TABLE item ADD COLUMN orig TEXT");
            d.execSQL("ALTER TABLE item ADD COLUMN edited INTEGER DEFAULT 0");
            d.execSQL("ALTER TABLE item ADD COLUMN next_id INTEGER DEFAULT 0");
            d.execSQL("ALTER TABLE item ADD COLUMN day INTEGER DEFAULT 0");
            indexes(d);
        }
        if (o < 3) {
            d.execSQL("ALTER TABLE memo ADD COLUMN kind TEXT DEFAULT 'memo'");
            d.execSQL("ALTER TABLE memo ADD COLUMN title TEXT");
            d.execSQL("ALTER TABLE memo ADD COLUMN summary TEXT");
            d.execSQL("ALTER TABLE memo ADD COLUMN actions TEXT");
            d.execSQL("ALTER TABLE item ADD COLUMN repeat TEXT");
            d.execSQL("ALTER TABLE item ADD COLUMN place TEXT");
            d.execSQL("CREATE TABLE IF NOT EXISTS place(id INTEGER PRIMARY KEY AUTOINCREMENT, category TEXT, name TEXT, lat REAL, lng REAL)");
        }
    }

    public static class Memo {
        public long id, created, duration;
        public String path, transcript, status, error, kind, title, summary, actions;

        public boolean meeting() { return "meeting".equals(kind); }
        /** 녹음이 아니라 직접 글로 쓴 메모 */
        public boolean typed() { return "text".equals(kind); }
    }

    public static class Item {
        public long id, memoId, created, eventId;
        public String category, text, due, amount, person, repeat, place, note;
        /** AI가 처음 붙인 이름. 이름을 고쳐도 다시 정리할 때 같은 항목인지 알아봐요 */
        public String orig;
        /** 사용자가 직접 또는 말로 바꾼 적 있음: 다시 정리해도 지켜요 */
        public boolean edited;
        /** 반복 항목을 끝냈을 때 만들어진 다음 번 항목 */
        public long nextId;
        /** 매달·매년 반복의 원래 날짜(일) */
        public int day;
        public boolean done;

        boolean touched() { return edited || done || note != null && !note.trim().isEmpty(); }
    }

    public static class Place {
        public long id;
        public String category, name;
        public double lat, lng;
    }

    private static String[] a(long v) { return new String[]{String.valueOf(v)}; }

    private static String str(Cursor c, String col) {
        int i = c.getColumnIndex(col);
        return i < 0 || c.isNull(i) ? null : c.getString(i);
    }

    private static long lng(Cursor c, String col) {
        int i = c.getColumnIndex(col);
        return i < 0 || c.isNull(i) ? 0 : c.getLong(i);
    }

    // ---------- 녹음 ----------

    public long addMemo(String path, long created, long dur, String kind) {
        ContentValues v = new ContentValues();
        v.put("path", path);
        v.put("created", created);
        v.put("duration", dur);
        v.put("status", "pending");
        v.put("kind", kind);
        return getWritableDatabase().insert("memo", null, v);
    }

    /** 글로 쓴 메모: 녹음 파일 없이 쓴 내용을 transcript에 둬요 */
    public long addTextMemo(String text, long created) {
        ContentValues v = new ContentValues();
        v.putNull("path");
        v.put("created", created);
        v.put("duration", 0);
        v.put("status", "pending");
        v.put("kind", "text");
        v.put("transcript", text);
        return getWritableDatabase().insert("memo", null, v);
    }

    public void setTranscript(long id, String text) {
        ContentValues v = new ContentValues();
        v.put("transcript", text);
        v.put("status", "pending");
        v.putNull("error");
        v.putNull("actions"); // 글이 바뀌었으니 말로 처리한 것도 새로 봐요
        getWritableDatabase().update("memo", v, "id=?", a(id));
    }

    public void setStatus(long id, String status, String error) {
        ContentValues v = new ContentValues();
        v.put("status", status);
        if (error == null) v.putNull("error"); else v.put("error", error);
        getWritableDatabase().update("memo", v, "id=?", a(id));
    }

    /**
     * 정리 결과 저장. items에는 실제로 남은 항목이 담겨요(id 채움). 사라진 옛 항목을 돌려줘요.
     * 그 사이 메모가 지워졌거나 글이 바뀌었으면 아무것도 하지 않고 null.
     */
    public List<Item> setResult(long id, String typed, String transcript, String title, String summary, String actions, List<Item> items) {
        SQLiteDatabase d = getWritableDatabase();
        d.beginTransaction();
        try {
            Memo cur = memo(id);
            if (cur == null || typed != null && !typed.equals(cur.transcript == null ? "" : cur.transcript.trim())) return null;
            List<Item> old = itemQuery("SELECT * FROM item WHERE memo_id=? ORDER BY done, id", a(id));
            Item[] same = new Item[items.size()];
            // 이름과 기한이 모두 같은 것끼리 먼저, 그다음 이름만 같은 것끼리 짝지어요
            for (int pass = 0; pass < 2; pass++)
                for (int i = 0; i < same.length; i++) {
                    if (same[i] != null) continue;
                    Item it = items.get(i);
                    for (Item o : old)
                        if (o.orig.equals(it.text) && (pass == 1 || java.util.Objects.equals(o.due, it.due))) { same[i] = o; break; }
                    old.remove(same[i]);
                }
            d.delete("item", "memo_id=?", a(id));
            long now = System.currentTimeMillis();
            for (int i = 0; i < same.length; i++) {
                Item it = items.get(i), o = same[i];
                it.memoId = id;
                it.created = now;
                if (o == null) { it.id = d.insert("item", null, itemValues(it)); continue; }
                if (o.touched()) items.set(i, it = o); // 바꾸거나 끝낸 항목은 그대로
                else { it.id = o.id; it.eventId = o.eventId; it.created = o.created; }
                keep(d, it);
            }
            for (Item o : new ArrayList<>(old)) if (o.touched()) { keep(d, o); items.add(o); old.remove(o); }
            ContentValues m = new ContentValues();
            if (typed == null) m.put("transcript", transcript);
            m.put("title", title);
            m.put("summary", summary);
            m.put("actions", actions);
            m.put("status", "done");
            m.putNull("error");
            d.update("memo", m, "id=?", a(id));
            d.setTransactionSuccessful();
            return old;
        } finally {
            d.endTransaction();
        }
    }

    private static void keep(SQLiteDatabase d, Item it) {
        ContentValues v = itemValues(it);
        v.put("id", it.id);
        d.insert("item", null, v);
    }

    /** 적는 중에 사라진 항목이면 되살려서라도 글을 지켜요 */
    public void ensureItem(Item it) { if (item(it.id) == null) keep(getWritableDatabase(), it); }

    private static ContentValues itemValues(Item it) {
        ContentValues v = new ContentValues();
        v.put("memo_id", it.memoId);
        v.put("category", it.category);
        v.put("text", it.text);
        v.put("due", it.due);
        v.put("amount", it.amount);
        v.put("person", it.person);
        v.put("done", it.done ? 1 : 0);
        v.put("created", it.created);
        v.put("event_id", it.eventId);
        v.put("repeat", it.repeat);
        v.put("place", it.place);
        v.put("note", it.note);
        v.put("orig", it.orig == null ? it.text : it.orig);
        v.put("edited", it.edited ? 1 : 0);
        v.put("next_id", it.nextId);
        v.put("day", it.day > 0 ? it.day : it.repeat == null || it.due == null ? 0 : Recur.dayOf(it.due));
        return v;
    }

    public long insertItem(Item it) {
        it.id = getWritableDatabase().insert("item", null, itemValues(it));
        return it.id;
    }

    private static Memo memoFrom(Cursor c) {
        Memo m = new Memo();
        m.id = lng(c, "id");
        m.path = str(c, "path");
        m.created = lng(c, "created");
        m.duration = lng(c, "duration");
        m.transcript = str(c, "transcript");
        m.status = str(c, "status");
        m.error = str(c, "error");
        m.kind = str(c, "kind");
        if (m.kind == null) m.kind = "memo";
        m.title = str(c, "title");
        m.summary = str(c, "summary");
        m.actions = str(c, "actions");
        return m;
    }

    private static Item itemFrom(Cursor c) {
        Item i = new Item();
        i.id = lng(c, "id");
        i.memoId = lng(c, "memo_id");
        i.category = str(c, "category");
        i.text = str(c, "text");
        i.due = str(c, "due");
        i.amount = str(c, "amount");
        i.person = str(c, "person");
        i.done = lng(c, "done") != 0;
        i.created = lng(c, "created");
        i.eventId = lng(c, "event_id");
        i.repeat = str(c, "repeat");
        i.place = str(c, "place");
        i.note = str(c, "note");
        i.edited = lng(c, "edited") != 0;
        i.nextId = lng(c, "next_id");
        i.day = (int) lng(c, "day");
        i.orig = str(c, "orig");
        if (i.category == null) i.category = Prefs.OTHER;
        if (i.text == null) i.text = "";
        if (i.orig == null) i.orig = i.text;
        if (i.day == 0 && i.repeat != null && i.due != null) i.day = Recur.dayOf(i.due);
        return i;
    }

    private List<Memo> memoQuery(String sql, String[] args) {
        List<Memo> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) out.add(memoFrom(c));
        }
        return out;
    }

    private List<Item> itemQuery(String sql, String[] args) {
        List<Item> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) out.add(itemFrom(c));
        }
        return out;
    }

    public List<Memo> memos() { return memoQuery("SELECT * FROM memo ORDER BY created DESC", null); }

    public Memo memo(long id) {
        List<Memo> l = memoQuery("SELECT * FROM memo WHERE id=?", a(id));
        return l.isEmpty() ? null : l.get(0);
    }

    // ---------- 항목 ----------

    public List<Item> items(String category) { return itemQuery("SELECT * FROM item WHERE category=?", new String[]{category}); }

    public List<Item> itemsOfMemo(long memoId) { return itemQuery("SELECT * FROM item WHERE memo_id=? ORDER BY id", a(memoId)); }


    public List<Item> allOpen() { return itemQuery("SELECT * FROM item WHERE done=0", null); }

    public Item item(long id) {
        List<Item> l = itemQuery("SELECT * FROM item WHERE id=?", a(id));
        return l.isEmpty() ? null : l.get(0);
    }

    public List<String> usedCategories() {
        List<String> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT DISTINCT category FROM item", null)) {
            while (c.moveToNext()) if (c.getString(0) != null) out.add(c.getString(0));
        }
        return out;
    }

    public Map<String, Integer> openCounts() {
        Map<String, Integer> out = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT category, COUNT(*) FROM item WHERE done=0 GROUP BY category", null)) {
            while (c.moveToNext()) out.put(c.getString(0), c.getInt(1));
        }
        return out;
    }

    private void upd(long id, ContentValues v) { getWritableDatabase().update("item", v, "id=?", a(id)); }

    private int count(String sql) {
        try (Cursor c = getReadableDatabase().rawQuery(sql, null)) { return c.moveToFirst() ? c.getInt(0) : 0; }
    }

    public boolean usesEvent(long ev) { return count("SELECT EXISTS(SELECT 1 FROM item WHERE event_id=" + ev + ")") > 0; }
    public boolean anyMemo() { return count("SELECT EXISTS(SELECT 1 FROM memo)") > 0; }
    public boolean anyOpen() { return count("SELECT EXISTS(SELECT 1 FROM item WHERE done=0)") > 0; }

    /** 메모마다 나온 항목 수를 한 번에 */
    public Map<Long, Integer> itemCounts() {
        Map<Long, Integer> out = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT memo_id, COUNT(*) FROM item GROUP BY memo_id", null)) {
            while (c.moveToNext()) out.put(c.getLong(0), c.getInt(1));
        }
        return out;
    }

    /** 아직 안 끝난 메모(정리 전·실패)만, 오래된 것부터 */
    public List<Memo> unfinished() { return memoQuery("SELECT * FROM memo WHERE status<>'done' ORDER BY created, id", null); }

    public void setNextId(long id, long next) {
        ContentValues v = new ContentValues();
        v.put("next_id", next);
        upd(id, v);
    }

    public void setActions(long id, String actions) {
        ContentValues v = new ContentValues();
        v.put("actions", actions);
        getWritableDatabase().update("memo", v, "id=?", a(id));
    }

    public void setDone(long id, boolean done) {
        ContentValues v = new ContentValues();
        v.put("done", done ? 1 : 0);
        upd(id, v);
    }

    /** 분류 이름이 바뀌면 항목과 장소도 새 이름으로 */
    public void renameCategory(String from, String to) {
        SQLiteDatabase d = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("category", to);
        d.update("item", v, "category=?", new String[]{from});
        d.update("place", v, "category=?", new String[]{from});
    }

    public int countCategory(String cat) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM item WHERE category=?", new String[]{cat})) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public void moveItem(long id, String category) {
        ContentValues v = new ContentValues();
        v.put("category", category);
        v.put("edited", 1);
        upd(id, v);
    }

    public void editItem(long id, String text) {
        ContentValues v = new ContentValues();
        v.put("text", text);
        v.put("edited", 1);
        upd(id, v);
    }

    public void setNote(long id, String note) {
        ContentValues v = new ContentValues();
        if (note == null || note.trim().isEmpty()) v.putNull("note"); else v.put("note", note);
        upd(id, v);
    }

    public void setDue(long id, String due) {
        ContentValues v = new ContentValues();
        if (due == null) v.putNull("due"); else v.put("due", due);
        v.put("day", due == null ? 0 : Recur.dayOf(due));
        v.put("edited", 1);
        upd(id, v);
    }

    public void setEventId(long id, long eventId) {
        ContentValues v = new ContentValues();
        v.put("event_id", eventId);
        upd(id, v);
    }

    public void deleteItem(long id) { getWritableDatabase().delete("item", "id=?", a(id)); }

    public void deleteMemo(long id) {
        Memo m = memo(id);
        if (m != null && m.path != null) new File(m.path).delete();
        getWritableDatabase().delete("item", "memo_id=?", a(id));
        getWritableDatabase().delete("memo", "id=?", a(id));
    }

    // ---------- 장소 ----------

    public List<Place> places() {
        List<Place> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT * FROM place ORDER BY id", null)) {
            while (c.moveToNext()) {
                Place p = new Place();
                p.id = lng(c, "id");
                p.category = str(c, "category");
                p.name = str(c, "name");
                p.lat = c.getDouble(c.getColumnIndexOrThrow("lat"));
                p.lng = c.getDouble(c.getColumnIndexOrThrow("lng"));
                out.add(p);
            }
        }
        return out;
    }

    public long addPlace(String category, String name, double lat, double lng) {
        ContentValues v = new ContentValues();
        v.put("category", category);
        v.put("name", name);
        v.put("lat", lat);
        v.put("lng", lng);
        return getWritableDatabase().insert("place", null, v);
    }

    public void deletePlace(long id) { getWritableDatabase().delete("place", "id=?", a(id)); }
}
