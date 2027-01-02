package kr.oddman.voicememo;

import android.content.Context;

/** 항목 처리 (반복·캘린더까지 같이 챙김) */
public class Ops {
    public static void setDone(Context c, Db.Item it, boolean done) {
        Db db = Db.get(c);
        if (done && !it.done && it.repeat != null) {
            String next = Recur.next(it.due, it.repeat, it.day);
            if (next != null) {
                Db.Item n = new Db.Item();
                n.memoId = it.memoId;
                n.category = it.category;
                n.text = it.text;
                n.orig = it.orig;
                n.edited = true;
                n.due = next;
                n.day = it.day;
                n.amount = it.amount;
                n.person = it.person;
                n.repeat = it.repeat;
                n.place = it.place;
                n.note = it.note;
                n.eventId = it.eventId;
                n.created = System.currentTimeMillis();
                n.sender = it.sender;
                db.setNextId(it.id, db.insertItem(n));
                db.moveAtts(it.id, n.id);
                db.setEventId(it.id, 0);
            }
        }
        if (!done && it.repeat != null) {
            // 되돌리기: 완료할 때 만들어 둔 다음 번 항목을 지우고 캘린더 일정도 돌려받아요 (두 개로 남지 않게)
            Db.Item now = db.item(it.id), n = now == null || now.nextId == 0 ? null : db.item(now.nextId);
            if (n != null && !n.done) {
                if (n.eventId > 0) db.setEventId(it.id, n.eventId);
                db.moveAtts(n.id, it.id);
                db.deleteItem(c, n.id);
            }
            db.setNextId(it.id, 0);
        }
        db.setDone(it.id, done);
        Places.refreshSoon(c);
    }

    public static void delete(Context c, Db.Item it) {
        Cal.deleteEvent(c, it.eventId);
        Db.get(c).deleteItem(c, it.id);
    }

    /** 메모와 거기서 나온 것(항목·일정·알람·사진)을 모두 */
    public static void deleteMemo(Context c, Db.Memo m) {
        synchronized (Classifier.APPLY) {
            for (Db.Item it : Db.get(c).itemsOfMemo(m.id)) Cal.deleteEvent(c, it.eventId);
            Alarms.cancelForMemo(c, m.id);
            Db.get(c).deleteMemo(c, m.id);
        }
    }

    public static void update(Context c, Db.Item it, String due, String text) {
        Db db = Db.get(c);
        if (text != null && !text.isEmpty()) { db.editItem(it.id, text); it.text = text; }
        if (due != null) { db.setDue(it.id, due); it.due = due; }
        if (due != null) it.day = Recur.dayOf(due);
        if (it.due != null && !it.done && Cal.active(c)) { // 캘린더 연동을 꺼 뒀으면 기존 일정은 그대로 둬요
            long ev = Cal.addEvent(c, it, System.currentTimeMillis());
            if (ev > 0) {
                Cal.deleteEvent(c, it.eventId);
                db.setEventId(it.id, ev);
                it.eventId = ev;
            }
        }
    }
}
