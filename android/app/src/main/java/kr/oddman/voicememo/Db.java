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

    private Db(Context c) { super(c, "memo.db", null, 6); }

    @Override
    public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE memo(id INTEGER PRIMARY KEY AUTOINCREMENT, path TEXT, created INTEGER, duration INTEGER, transcript TEXT, status TEXT, error TEXT, kind TEXT DEFAULT 'memo', title TEXT, summary TEXT, actions TEXT)");
        d.execSQL("CREATE TABLE item(id INTEGER PRIMARY KEY AUTOINCREMENT, memo_id INTEGER, category TEXT, text TEXT, due TEXT, amount TEXT, person TEXT, done INTEGER DEFAULT 0, created INTEGER, event_id INTEGER DEFAULT 0, repeat TEXT, place TEXT, note TEXT, orig TEXT, edited INTEGER DEFAULT 0, next_id INTEGER DEFAULT 0, day INTEGER DEFAULT 0, sender TEXT)");
        indexes(d);
        v6(d);
        d.execSQL("CREATE TABLE place(id INTEGER PRIMARY KEY AUTOINCREMENT, category TEXT, name TEXT, lat REAL, lng REAL)");
    }

    private static void v6(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE IF NOT EXISTS att(id INTEGER PRIMARY KEY AUTOINCREMENT, uid TEXT UNIQUE, memo_id INTEGER DEFAULT 0, item_id INTEGER DEFAULT 0, name TEXT, mime TEXT, size INTEGER, w INTEGER, h INTEGER, dur INTEGER, created INTEGER, up INTEGER DEFAULT 0)");
        d.execSQL("CREATE INDEX IF NOT EXISTS att_memo ON att(memo_id)");
        d.execSQL("CREATE INDEX IF NOT EXISTS att_item ON att(item_id)");
        d.execSQL("CREATE TABLE IF NOT EXISTS sync(uid TEXT PRIMARY KEY, type TEXT, lid INTEGER, snap TEXT)");
        d.execSQL("CREATE TABLE IF NOT EXISTS post(id TEXT PRIMARY KEY, mine INTEGER, peer TEXT, nick TEXT, kind TEXT, text TEXT, at INTEGER, due TEXT, note TEXT, state TEXT, created INTEGER, lid INTEGER DEFAULT 0)");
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
        if (o < 6) {
            d.execSQL("ALTER TABLE item ADD COLUMN sender TEXT");
            v6(d);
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
        /** 가까운 사람이 보낸 것이면 그 사람 */
        public String sender;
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
                if (o.touched() || o.sender != null || hasAtt(d, o.id)) items.set(i, it = o); // 바꾸거나 끝낸 항목은 그대로
                else { it.id = o.id; it.eventId = o.eventId; it.created = o.created; }
                keep(d, it);
            }
            for (Item o : new ArrayList<>(old)) if (o.touched() || hasAtt(d, o.id)) { keep(d, o); items.add(o); old.remove(o); }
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

    private static boolean hasAtt(SQLiteDatabase d, long item) {
        try (Cursor c = d.rawQuery("SELECT 1 FROM att WHERE item_id=? LIMIT 1", a(item))) { return c.moveToFirst(); }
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
        v.put("sender", it.sender);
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
        i.sender = str(c, "sender");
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


    public List<Item> allItems() { return itemQuery("SELECT * FROM item", null); }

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

    public void deleteItem(Context c, long id) {
        for (Att x : atts("item_id", id)) deleteAtt(c, x);
        getWritableDatabase().delete("item", "id=?", a(id));
    }

    /** 반복 항목이 다음 번으로 넘어가면 사진도 따라가요 */
    public void moveAtts(long from, long to) {
        ContentValues v = new ContentValues();
        v.put("item_id", to);
        getWritableDatabase().update("att", v, "item_id=?", a(from));
    }

    public void setField(long id, String col, String val) {
        ContentValues v = new ContentValues();
        v.put(col, val);
        v.put("edited", 1);
        upd(id, v);
    }

    public void deleteMemo(Context c, long id) {
        for (Item i : itemsOfMemo(id)) for (Att x : atts("item_id", i.id)) deleteAtt(c, x);
        for (Att x : atts("memo_id", id)) deleteAtt(c, x);
        Memo m = memo(id);
        if (m != null && m.path != null) new File(m.path).delete();
        getWritableDatabase().delete("item", "memo_id=?", a(id));
        getWritableDatabase().delete("memo", "id=?", a(id));
    }

    // ---------- 사진·영상 ----------

    public long insertAtt(Att a) {
        ContentValues v = new ContentValues();
        v.put("uid", a.uid);
        v.put("memo_id", a.memoId);
        v.put("item_id", a.itemId);
        v.put("name", a.name);
        v.put("mime", a.mime);
        v.put("size", a.size);
        v.put("w", a.w);
        v.put("h", a.h);
        v.put("dur", a.dur);
        v.put("created", a.created);
        v.put("up", a.up);
        return a.id = getWritableDatabase().insert("att", null, v);
    }

    private List<Att> attQuery(String sql, String[] args) {
        List<Att> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) {
                Att x = new Att();
                x.id = lng(c, "id");
                x.uid = str(c, "uid");
                x.memoId = lng(c, "memo_id");
                x.itemId = lng(c, "item_id");
                x.name = str(c, "name") == null ? "" : str(c, "name");
                x.mime = str(c, "mime") == null ? "image/jpeg" : str(c, "mime");
                x.size = lng(c, "size");
                x.w = (int) lng(c, "w");
                x.h = (int) lng(c, "h");
                x.dur = lng(c, "dur");
                x.created = lng(c, "created");
                x.up = (int) lng(c, "up");
                out.add(x);
            }
        }
        return out;
    }

    /** col: memo_id 또는 item_id */
    public List<Att> atts(String col, long id) { return attQuery("SELECT * FROM att WHERE " + col + "=? ORDER BY id", a(id)); }
    public List<Att> allAtts() { return attQuery("SELECT * FROM att ORDER BY id", null); }

    public Att att(long id) {
        List<Att> l = attQuery("SELECT * FROM att WHERE id=?", a(id));
        return l.isEmpty() ? null : l.get(0);
    }

    /** 항목에 붙인 것 + 그 항목이 나온 메모에 붙인 것 */
    public List<Att> attsOf(Item it) {
        List<Att> l = atts("item_id", it.id);
        if (it.memoId > 0) l.addAll(atts("memo_id", it.memoId));
        return l;
    }

    public void deleteAtt(Context c, Att x) {
        getWritableDatabase().delete("att", "id=?", a(x.id));
        Att.deleteFiles(c, x);
    }

    public void setUp(long id, int up) {
        ContentValues v = new ContentValues();
        v.put("up", up);
        getWritableDatabase().update("att", v, "id=?", a(id));
    }

    /** 쓰던 메모를 저장하면 미리 붙여 둔 것을 그 메모로 */
    public void adoptDraft(long memo) {
        ContentValues v = new ContentValues();
        v.put("memo_id", memo);
        getWritableDatabase().update("att", v, "memo_id=?", a(Att.DRAFT));
    }

    // ---------- 서버와 맞춘 기록 ----------

    public static class Link {
        public String uid, type, snap;
        public long lid;
    }

    public static class Links extends HashMap<String, Link> {
        final Map<String, String> rev = new HashMap<>();
    }

    public Links links() {
        Links out = new Links();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT * FROM sync", null)) {
            while (c.moveToNext()) {
                Link l = linkFrom(c);
                out.put(l.uid, l);
                out.rev.put(l.type + l.lid, l.uid);
            }
        }
        return out;
    }

    private static Link linkFrom(Cursor c) {
        Link l = new Link();
        l.uid = str(c, "uid");
        l.type = str(c, "type");
        l.lid = lng(c, "lid");
        l.snap = str(c, "snap");
        return l;
    }

    public Link link(String uid) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT * FROM sync WHERE uid=?", new String[]{uid})) { return c.moveToFirst() ? linkFrom(c) : null; }
    }

    public void link(Links all, String uid, String type, long lid) {
        ContentValues v = new ContentValues();
        v.put("uid", uid);
        v.put("type", type);
        v.put("lid", lid);
        getWritableDatabase().insertWithOnConflict("sync", null, v, SQLiteDatabase.CONFLICT_REPLACE);
        if (all == null) return;
        Link l = new Link();
        l.uid = uid;
        l.type = type;
        l.lid = lid;
        all.put(uid, l);
        all.rev.put(type + lid, uid);
    }

    public void unlink(String uid) { getWritableDatabase().delete("sync", "uid=?", new String[]{uid}); }

    public void snap(String uid, org.json.JSONObject d) {
        ContentValues v = new ContentValues();
        v.put("snap", d.toString());
        getWritableDatabase().update("sync", v, "uid=?", new String[]{uid});
    }

    /** 올라간 칸을 '맞춘 모습'에 적어요 */
    public void pushed(List<org.json.JSONObject> sent) throws Exception {
        SQLiteDatabase d = getWritableDatabase();
        d.beginTransaction();
        try {
            for (org.json.JSONObject p : sent) {
                String id = p.getString("id");
                if (p.optBoolean("del")) { unlink(id); continue; }
                Link l = link(id);
                if (l == null) continue;
                org.json.JSONObject s = l.snap == null ? new org.json.JSONObject() : new org.json.JSONObject(l.snap), x = p.getJSONObject("patch");
                for (java.util.Iterator<String> k = x.keys(); k.hasNext(); ) { String f = k.next(); s.put(f, x.get(f)); }
                snap(id, s);
            }
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
    }

    public void clearSync() {
        SQLiteDatabase d = getWritableDatabase();
        d.delete("sync", null, null);
        d.delete("post", null, null);
        d.execSQL("UPDATE att SET up=0 WHERE up=1");
    }

    // ---------- 가까운 사람과 주고받은 것 ----------

    public static class Post {
        public String id, peer, nick, kind, text, due, note, state;
        public boolean mine;
        public long at, created, lid;
    }

    public void savePost(Post p) {
        ContentValues v = new ContentValues();
        v.put("id", p.id);
        v.put("mine", p.mine ? 1 : 0);
        v.put("peer", p.peer);
        v.put("nick", p.nick);
        v.put("kind", p.kind);
        v.put("text", p.text);
        v.put("at", p.at);
        v.put("due", p.due);
        v.put("note", p.note);
        v.put("state", p.state);
        v.put("created", p.created);
        v.put("lid", p.lid);
        getWritableDatabase().insertWithOnConflict("post", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    private List<Post> postQuery(String sql, String[] args) {
        List<Post> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) {
                Post p = new Post();
                p.id = str(c, "id");
                p.mine = lng(c, "mine") != 0;
                p.peer = str(c, "peer");
                p.nick = str(c, "nick");
                p.kind = str(c, "kind");
                p.text = str(c, "text") == null ? "" : str(c, "text");
                p.at = lng(c, "at");
                p.due = str(c, "due");
                p.note = str(c, "note");
                p.state = str(c, "state");
                p.created = lng(c, "created");
                p.lid = lng(c, "lid");
                out.add(p);
            }
        }
        return out;
    }

    public List<Post> posts(int n) { return postQuery("SELECT * FROM post ORDER BY created DESC LIMIT " + n, null); }

    public Post post(String id) {
        List<Post> l = postQuery("SELECT * FROM post WHERE id=?", new String[]{id});
        return l.isEmpty() ? null : l.get(0);
    }

    public void deletePost(String id) { getWritableDatabase().delete("post", "id=?", new String[]{id}); }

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
