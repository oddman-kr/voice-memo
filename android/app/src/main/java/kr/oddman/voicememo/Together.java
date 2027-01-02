package kr.oddman.voicememo;

import android.app.DatePickerDialog;
import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** PC에서 보기 · 함께하는 사람 화면 */
class Together {
    private static final String[] RELS = {"배우자", "부모님", "자녀", "가족", "친구", "동료"};
    private final MainActivity m;

    Together(MainActivity m) { this.m = m; }

    interface Work { JSONObject run() throws Exception; }
    interface Then { void run(JSONObject r) throws Exception; }

    /** 서버에 물어보는 동안 화면이 멈추지 않게 */
    private void net(Work w, Then ok, java.util.function.Consumer<String> bad) {
        new Thread(() -> {
            try {
                JSONObject r = w.run();
                m.runOnUiThread(() -> {
                    if (m.isFinishing() || m.isDestroyed()) return;
                    try { ok.run(r); } catch (Exception e) { bad.accept("잠깐 안 돼요. 다시 해 주세요"); }
                });
            } catch (Exception e) {
                String s = e instanceof Net.Bad ? e.getMessage() : "잠깐 안 돼요. 다시 해 주세요";
                m.runOnUiThread(() -> { if (!m.isFinishing() && !m.isDestroyed()) bad.accept(s); });
            }
        }, "together").start();
    }

    private void toast(String s) { Toast.makeText(m, s, Toast.LENGTH_LONG).show(); }

    private LinearLayout box(String title, String sub) {
        LinearLayout b = new LinearLayout(m);
        b.setOrientation(LinearLayout.VERTICAL);
        b.addView(m.tv(title, 22, MainActivity.T1, 3));
        if (sub != null) b.addView(para(sub));
        return b;
    }

    private TextView para(String s) {
        TextView t = m.tv(s, 15, MainActivity.T2, 0);
        t.setLineSpacing(m.dp(5), 1f);
        t.setPadding(0, m.dp(10), 0, 0);
        return t;
    }

    private Dialog show(LinearLayout b) {
        ScrollView sv = new ScrollView(m);
        sv.addView(b);
        Dialog d = m.sheet(sv);
        if (d.getWindow() != null) d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        return d;
    }

    private LinearLayout.LayoutParams gap(int h, int top) {
        LinearLayout.LayoutParams l = m.lp(-1, h < 0 ? h : m.dp(h));
        l.topMargin = m.dp(top);
        return l;
    }

    private Switch sw(LinearLayout b, String title, String sub, boolean on) {
        LinearLayout r = m.settingRow(title, sub);
        Switch s = new Switch(m);
        s.setChecked(on);
        r.addView(s);
        r.setOnClickListener(v -> s.toggle());
        b.addView(r);
        return s;
    }

    private EditText line(String val, String hint) {
        EditText e = m.input(val, hint);
        e.setSingleLine(true);
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(20)});
        return e;
    }

    /** 처음 켤 때: 무엇이 서버로 가는지 알려주고 동의를 받아요 */
    private void need(String title, String why, boolean pc, Runnable then) {
        if (pc ? Sync.pc(m) : Sync.on(m)) { then.run(); return; }
        LinearLayout b = box(title, why);
        LinearLayout info = new LinearLayout(m);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setBackground(m.round(MainActivity.BG, 16));
        info.setPadding(m.dp(16), m.dp(6), m.dp(16), m.dp(16));
        if (pc) {
            info.addView(para("켜면 이 폰의 메모 글과 사진·영상이 음메 서버에 저장돼요."));
            info.addView(para("녹음 파일은 올라가지 않아요. 50MB가 넘는 영상도 폰에만 있어요."));
        } else {
            info.addView(para("켜면 내 이름과, 서로 주고받은 할 일·알람만 음메 서버에 저장돼요."));
            info.addView(para("내 메모와 사진은 이 서버에 올라가지 않아요."));
        }
        info.addView(para("언제든 끄면서 서버에 있는 것을 모두 지울 수 있어요."));
        b.addView(info, gap(-2, 18));
        TextView go = m.button("동의하고 켜기", true);
        b.addView(go, gap(54, 18));
        Dialog d = show(b);
        go.setOnClickListener(v -> {
            go.setEnabled(false);
            go.setText("켜는 중");
            net(() -> { Sync.enable(m, "", pc); return null; }, r -> { d.dismiss(); then.run(); }, s -> { go.setEnabled(true); go.setText("동의하고 켜기"); toast(s); });
        });
    }

    // ---------- PC에서 보기 ----------

    void pc() {
        need("PC에서 보기", "폰의 메모를 컴퓨터에서 보고, 고치고, 새로 적을 수 있어요. 회원가입은 필요 없어요.", true, this::pcSheet);
    }

    private void pcSheet() {
        LinearLayout b = box("PC에서 보기", "컴퓨터에서 아래 주소를 열고 숫자를 넣어 주세요.");
        TextView url = m.tv(Net.WEB.replace("https://", "").replaceAll("/$", ""), 17, 0xFF1B64DA, 3);
        url.setGravity(Gravity.CENTER);
        url.setPadding(m.dp(8), m.dp(18), m.dp(8), 0);
        url.setTextIsSelectable(true);
        b.addView(url);
        TextView code = m.tv("···· ····", 40, MainActivity.INK, 3);
        code.setLetterSpacing(0.08f);
        code.setGravity(Gravity.CENTER);
        code.setBackground(m.round(0xFFFFEEF1, 18));
        code.setPadding(0, m.dp(20), 0, m.dp(20));
        b.addView(code, gap(-2, 16));
        TextView left = m.tv("숫자를 받는 중이에요", 14, MainActivity.T3, 1);
        left.setGravity(Gravity.CENTER);
        left.setPadding(0, m.dp(10), 0, 0);
        b.addView(left);
        TextView send = m.button("주소를 나에게 보내기", false);
        send.setOnClickListener(v -> m.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "음메 PC 주소\n" + Net.WEB), null)));
        b.addView(send, gap(50, 16));
        b.addView(m.fieldLabel("연결된 PC"));
        LinearLayout devs = new LinearLayout(m);
        devs.setOrientation(LinearLayout.VERTICAL);
        b.addView(devs);
        TextView off = m.tv("PC 연결 끄고 서버에서 모두 지우기", 14, MainActivity.RED, 1);
        off.setGravity(Gravity.CENTER);
        off.setPadding(0, m.dp(22), 0, m.dp(4));
        b.addView(off);
        Dialog d = show(b);
        off.setOnClickListener(v -> {
            d.dismiss();
            m.confirm("서버에서 모두 지울까요?", "폰의 메모는 그대로 남아요. 연결된 PC와 함께하는 사람 연결은 모두 끊겨요.", "모두 지우기", () ->
                    net(() -> { Sync.wipe(m.getApplicationContext()); return null; }, r -> toast("서버에서 모두 지웠어요"), this::toast));
        });
        // 숫자는 10분 뒤 바뀌니까 창을 열어 두면 새로 받아요
        int[] known = {-1};
        Runnable[] tick = new Runnable[1];
        long[] until = {0};
        tick[0] = () -> {
            if (!d.isShowing()) return;
            long now = System.currentTimeMillis();
            if (now > until[0]) {
                until[0] = now + 20_000;
                net(() -> Net.call(Sync.token(m), "pair_new", null), r -> {
                    String c = r.getString("code");
                    code.setText(c.substring(0, 4) + " " + c.substring(4));
                    code.setContentDescription(c);
                    left.setText("10분 동안 쓸 수 있는 숫자예요");
                    until[0] = System.currentTimeMillis() + 9 * 60_000L;
                }, s -> { left.setText(s); until[0] = System.currentTimeMillis() + 60_000; });
            } else if (code.getText().charAt(0) != '·') left.setText(Math.max(1, (until[0] - now) / 60_000 + 1) + "분 동안 쓸 수 있는 숫자예요");
            net(() -> Net.call(Sync.token(m), "devices", null), r -> {
                JSONArray a = r.getJSONArray("devices");
                int n = 0;
                devs.removeAllViews();
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    if (!"web".equals(o.optString("kind"))) continue;
                    n++;
                    LinearLayout row = m.settingRow(o.optString("label", "PC"), MainActivity.when((long) o.optDouble("seen")) + "까지 씀");
                    TextView x = m.tv("끊기", 15, MainActivity.RED, 2);
                    x.setPadding(m.dp(14), m.dp(12), m.dp(8), m.dp(12));
                    x.setOnClickListener(v -> net(() -> Net.call(Sync.token(m), "device_drop", new JSONObject().put("id", o.getString("id"))), q -> { devs.removeView(row); toast("연결을 끊었어요"); }, this::toast));
                    row.addView(x);
                    devs.addView(row);
                }
                if (n == 0) devs.addView(m.tv("아직 없어요", 15, MainActivity.T3, 0));
                if (known[0] >= 0 && n > known[0]) { toast("PC와 연결됐어요"); until[0] = 0; }
                known[0] = n;
            }, s -> { });
            m.ui.postDelayed(tick[0], 4000);
        };
        tick[0].run();
    }

    // ---------- 함께하는 사람 ----------

    void people() {
        need("함께하는 사람", "배우자, 부모님, 자녀, 친구, 동료 누구와도 한 사람씩 연결해서 할 일과 알람을 보낼 수 있어요. 내 메모는 상대에게 보이지 않아요.", false, this::peopleSheet);
    }

    private void peopleSheet() {
        new Thread(() -> Sync.now(m), "people").start();
        LinearLayout b = box("함께하는 사람", "내 메모는 상대에게 보이지 않아요. 내가 보낸 할 일과 알람만 가요.");
        Dialog[] d = new Dialog[1];
        List<Sync.Friend> fs = Sync.friends(m);
        LinearLayout l = new LinearLayout(m);
        l.setOrientation(LinearLayout.VERTICAL);
        b.addView(l, gap(-2, 18));
        for (Sync.Friend f : fs) {
            String off = (f.canTodo ? "" : " · 할 일 받기 꺼 둠") + (f.canAlarm ? "" : " · 알람 받기 꺼 둠");
            LinearLayout r = m.settingRow(f.nick, (f.rel.isEmpty() ? "연결됨" : f.rel) + off);
            ImageView ch = new ImageView(m);
            ch.setImageResource(R.drawable.ic_chevron);
            ch.setColorFilter(MainActivity.T4);
            r.addView(ch, m.lp(m.dp(20), m.dp(20)));
            r.setOnClickListener(v -> { d[0].dismiss(); person(f); });
            l.addView(r);
        }
        if (fs.isEmpty()) l.addView(m.tv("아직 연결된 사람이 없어요", 15, MainActivity.T3, 0));
        TextView inv = m.button("초대하기", true);
        inv.setOnClickListener(v -> { d[0].dismiss(); invite(); });
        b.addView(inv, gap(54, 14));
        TextView in = m.button("초대 코드 넣기", false);
        in.setOnClickListener(v -> { d[0].dismiss(); enter(); });
        b.addView(in, gap(54, 8));
        List<Db.Post> ps = Db.get(m).posts(30);
        ps.removeIf(p -> "ask".equals(p.state));
        if (!ps.isEmpty()) b.addView(m.fieldLabel("주고받은 것"));
        for (Db.Post p : ps) {
            LinearLayout r = m.settingRow(Sync.what(p), (p.mine ? p.nick + "님에게 · " + state(p.state) : p.nick + "님이 보냄") + " · " + MainActivity.when(p.created));
            b.addView(r);
        }
        d[0] = show(b);
    }

    static String state(String s) {
        switch (s == null ? "" : s) {
            case "queue": return "보내는 중";
            case "got": return "받음";
            case "done": return "완료";
            case "fail": return "보내지 못함";
            case "declined": return "받지 않음";
        }
        return "아직 안 받음";
    }

    /** 관계 고르기. 이름표일 뿐이라 안 골라도 돼요 */
    private String[] rel(LinearLayout b, String cur) {
        String[] val = {cur == null ? "" : cur};
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(m);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(m);
        List<TextView> all = new ArrayList<>();
        for (String r : RELS) {
            TextView t = m.tv(r, 15, MainActivity.T2, 2);
            t.setGravity(Gravity.CENTER);
            t.setPadding(m.dp(16), 0, m.dp(16), 0);
            LinearLayout.LayoutParams tl = m.lp(-2, m.touch(44));
            tl.rightMargin = m.dp(8);
            row.addView(t, tl);
            all.add(t);
            t.setOnClickListener(v -> { val[0] = val[0].equals(r) ? "" : r; paint(all, val[0]); });
        }
        paint(all, val[0]);
        hs.addView(row);
        b.addView(hs);
        return val;
    }

    private void paint(List<TextView> all, String on) {
        for (TextView t : all) {
            boolean x = t.getText().toString().equals(on);
            t.setBackground(m.round(x ? MainActivity.INK : MainActivity.BG, 12));
            t.setTextColor(x ? Color.WHITE : MainActivity.T2);
        }
    }

    private void invite() {
        LinearLayout b = box("초대하기", "링크를 카톡으로 보내고, 상대가 수락하면 연결돼요.");
        b.addView(m.fieldLabel("상대에게 보일 내 이름"));
        EditText me = line(Sync.myName(m), "예: 정열");
        b.addView(me);
        b.addView(m.fieldLabel("내가 부르는 이름 (말할 때 이 이름으로 알아들어요)"));
        EditText nick = line("", "예: 엄마, 지훈이");
        b.addView(nick);
        b.addView(m.fieldLabel("관계 (안 골라도 돼요)"));
        String[] rel = rel(b, "");
        b.addView(m.fieldLabel("이 사람에게 허락할 것"));
        Switch t = sw(b, "내게 할 일 보내기", "내 '할 일'에 들어와요", true), a = sw(b, "내 폰에 알람 맞추기", "정한 시각에 내 폰이 울려요", true);
        TextView go = m.button("초대 링크 만들기", true);
        b.addView(go, gap(54, 14));
        Dialog d = show(b);
        go.setOnClickListener(v -> {
            String my = me.getText().toString().trim(), nk = nick.getText().toString().trim();
            if (my.isEmpty() || nk.isEmpty()) { toast("이름 두 칸을 적어 주세요"); return; }
            go.setEnabled(false);
            net(() -> Net.call(Sync.token(m), "invite_new", new JSONObject().put("name", my).put("nick", nk).put("rel", rel[0]).put("allow_todo", t.isChecked()).put("allow_alarm", a.isChecked())), r -> {
                Sync.sp(m).edit().putString("name", my).apply();
                d.dismiss();
                code(my, nk, r.getString("code"));
            }, s -> { go.setEnabled(true); toast(s); });
        });
    }

    private void code(String my, String nick, String c) {
        LinearLayout b = box(nick + "님에게 보내 주세요", "3일 동안, 한 사람만 쓸 수 있어요.");
        TextView t = m.tv(c.substring(0, 4) + "-" + c.substring(4), 36, MainActivity.INK, 3);
        t.setGravity(Gravity.CENTER);
        t.setLetterSpacing(0.06f);
        t.setBackground(m.round(0xFFFFEEF1, 18));
        t.setPadding(0, m.dp(20), 0, m.dp(20));
        b.addView(t, gap(-2, 18));
        TextView go = m.button("카톡·문자로 보내기", true);
        go.setOnClickListener(v -> m.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,
                my + "님이 음메로 초대했어요.\n아래 링크를 열면 연결돼요. (3일 동안 쓸 수 있어요)\n" + Net.WEB + "#i=" + c), null)));
        b.addView(go, gap(54, 16));
        b.addView(para("상대가 옆에 있으면 음메 → 설정 → 함께하는 사람 → 초대 코드 넣기에서 이 코드를 넣어도 돼요."));
        show(b);
    }

    private void enter() {
        LinearLayout b = box("초대 코드 넣기", "받은 초대에 있는 8자리를 넣어 주세요.");
        EditText e = line("", "예: ABCD-EFGH");
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        b.addView(e, gap(-2, 18));
        TextView go = m.button("확인", true);
        b.addView(go, gap(54, 16));
        Dialog d = show(b);
        go.setOnClickListener(v -> { String c = e.getText().toString(); if (c.trim().isEmpty()) return; d.dismiss(); accept(c); });
    }

    /** 초대 링크를 열었거나 코드를 넣었을 때 */
    void accept(String code) {
        need("초대를 받았어요", "연결하면 서로 할 일과 알람을 보낼 수 있어요.", false, () ->
                net(() -> Net.call(null, "invite_peek", new JSONObject().put("code", code)), r -> acceptSheet(code, r.optString("name")), this::toast));
    }

    private void acceptSheet(String code, String from) {
        LinearLayout b = box(from + "님과 연결할까요?", "서로 할 일과 알람을 보낼 수 있어요. 내 메모는 보이지 않아요.");
        b.addView(m.fieldLabel("상대에게 보일 내 이름"));
        EditText me = line(Sync.myName(m), "예: 순이");
        b.addView(me);
        b.addView(m.fieldLabel("내가 부르는 이름"));
        EditText nick = line(from, "예: 우리 아들");
        b.addView(nick);
        b.addView(m.fieldLabel("관계 (안 골라도 돼요)"));
        String[] rel = rel(b, "");
        b.addView(m.fieldLabel(from + "님에게 허락할 것 (나중에 바꿀 수 있어요)"));
        Switch t = sw(b, "내게 할 일 보내기", "내 '할 일'에 들어와요", true), a = sw(b, "내 폰에 알람 맞추기", "정한 시각에 내 폰이 울려요", true);
        TextView go = m.button("연결하기", true);
        b.addView(go, gap(54, 14));
        Dialog d = show(b);
        go.setOnClickListener(v -> {
            String my = me.getText().toString().trim();
            if (my.isEmpty()) { toast("내 이름을 적어 주세요"); return; }
            go.setEnabled(false);
            net(() -> Net.call(Sync.token(m), "invite_accept", new JSONObject().put("code", code).put("name", my).put("nick", nick.getText().toString()).put("rel", rel[0]).put("allow_todo", t.isChecked()).put("allow_alarm", a.isChecked())), r -> {
                Sync.keepFriends(m, r);
                Sync.sp(m).edit().putString("name", my).apply();
                d.dismiss();
                toast("연결됐어요");
                people();
            }, s -> { go.setEnabled(true); toast(s); });
        });
    }

    private void person(Sync.Friend f) {
        LinearLayout b = box(f.nick, f.rel.isEmpty() ? null : f.rel);
        Dialog[] d = new Dialog[1];
        LinearLayout r = new LinearLayout(m);
        TextView a1 = m.button("할 일 보내기", true), a2 = m.button("알람 보내기", true);
        r.addView(a1, new LinearLayout.LayoutParams(0, m.dp(54), 1));
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, m.dp(54), 1);
        l2.leftMargin = m.dp(8);
        r.addView(a2, l2);
        b.addView(r, gap(-2, 18));
        a1.setOnClickListener(v -> { d[0].dismiss(); send(f, "todo", "", null, null); });
        a2.setOnClickListener(v -> { d[0].dismiss(); send(f, "alarm", "", null, null); });
        b.addView(para("말로도 돼요. \"" + f.nick + "한테 저녁 8시에 약 드시라고 알람 보내 줘\""));
        b.addView(m.fieldLabel("말로 보낼 때"));
        Switch auto = sw(b, "묻지 않고 바로 보내기", "끄면 보내기 전에 한 번 확인해요", Sync.auto(m, f.id));
        auto.setOnCheckedChangeListener((x, on) -> Sync.sp(m).edit().putBoolean("auto_" + f.id, on).apply());
        b.addView(m.fieldLabel(f.nick + "님에게 허락할 것"));
        Switch t = sw(b, "내게 할 일 보내기", "끄면 더 받지 않아요", f.allowTodo), a = sw(b, "내 폰에 알람 맞추기", "끄면 더 받지 않아요", f.allowAlarm);
        b.addView(m.fieldLabel("부르는 이름"));
        EditText nick = line(f.nick, "");
        b.addView(nick);
        b.addView(m.fieldLabel("관계"));
        String[] rel = rel(b, f.rel);
        TextView save = m.button("저장", true);
        save.setOnClickListener(v -> net(() -> Net.call(Sync.token(m), "friend_set", new JSONObject().put("id", f.id).put("nick", nick.getText().toString()).put("rel", rel[0]).put("allow_todo", t.isChecked()).put("allow_alarm", a.isChecked())),
                q -> { Sync.keepFriends(m, q); d[0].dismiss(); toast("저장했어요"); }, this::toast));
        b.addView(save, gap(54, 18));
        TextView cut = m.tv("연결 끊기", 15, MainActivity.RED, 1);
        cut.setGravity(Gravity.CENTER);
        cut.setPadding(0, m.dp(18), 0, m.dp(4));
        cut.setOnClickListener(v -> {
            d[0].dismiss();
            m.confirm(f.nick + "님과 연결을 끊을까요?", "서로 할 일과 알람을 보낼 수 없게 돼요. 이미 받은 것은 남아요.", "연결 끊기", () ->
                    net(() -> Net.call(Sync.token(m), "friend_drop", new JSONObject().put("id", f.id)), q -> { Sync.keepFriends(m, q); toast("연결을 끊었어요"); }, this::toast));
        });
        b.addView(cut);
        d[0] = show(b);
    }

    /** 항목을 누구에게 보낼지 */
    void sendItem(Db.Item it) {
        List<Sync.Friend> fs = Sync.friends(m);
        if (fs.isEmpty()) { people(); return; }
        if (fs.size() == 1) { send(fs.get(0), "todo", it.text, it.due, it.note); return; }
        String[] names = new String[fs.size()];
        int[] cols = new int[fs.size()];
        for (int i = 0; i < names.length; i++) { names[i] = fs.get(i).nick; cols[i] = MainActivity.T1; }
        m.sheetMenu("누구에게 보낼까요?", names, cols, null, w -> send(fs.get(w), "todo", it.text, it.due, it.note));
    }

    private void send(Sync.Friend f, String kind, String text, String due, String note) {
        boolean al = "alarm".equals(kind);
        LinearLayout b = box(f.nick + "님에게 " + (al ? "알람" : "할 일") + " 보내기", al && !f.canAlarm ? f.nick + "님이 알람 받기를 꺼 뒀어요." : !al && !f.canTodo ? f.nick + "님이 할 일 받기를 꺼 뒀어요." : null);
        EditText e = m.input(text, al ? "예: 약 드세요" : "예: 우유 사 오기");
        e.setMaxLines(4);
        b.addView(e, gap(-2, 18));
        Calendar at = Calendar.getInstance();
        boolean[] has = {al};
        if (al) { at.add(Calendar.HOUR_OF_DAY, 1); at.set(Calendar.MINUTE, 0); at.set(Calendar.SECOND, 0); }
        else if (due != null) try { at.setTime(new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(due.substring(0, 10))); has[0] = true; } catch (Exception ignored) { }
        LinearLayout row = m.settingRow(al ? "울릴 시각" : "날짜", "");
        TextView sub = (TextView) ((LinearLayout) row.getChildAt(0)).getChildAt(1);
        Runnable paint = () -> sub.setText(!has[0] ? "없음 · 눌러서 정하기" : al ? Alarms.when(at.getTimeInMillis()) : new SimpleDateFormat("M월 d일 (E)", Locale.KOREAN).format(at.getTime()));
        paint.run();
        row.setOnClickListener(v -> new DatePickerDialog(m, (p, y, mo, da) -> {
            at.set(y, mo, da);
            has[0] = true;
            paint.run();
            if (al) new TimePickerDialog(m, (tp, hh, mm) -> { at.set(Calendar.HOUR_OF_DAY, hh); at.set(Calendar.MINUTE, mm); at.set(Calendar.SECOND, 0); paint.run(); }, at.get(Calendar.HOUR_OF_DAY), at.get(Calendar.MINUTE), false).show();
        }, at.get(Calendar.YEAR), at.get(Calendar.MONTH), at.get(Calendar.DAY_OF_MONTH)).show());
        b.addView(row, gap(-2, 12));
        TextView go = m.button("보내기", true);
        b.addView(go, gap(54, 12));
        Dialog d = show(b);
        go.setOnClickListener(v -> {
            String t = e.getText().toString().replace('\n', ' ').trim();
            if (t.isEmpty() && !al) { toast("보낼 내용을 적어 주세요"); return; }
            if (al && at.getTimeInMillis() <= System.currentTimeMillis()) { toast("지금보다 뒤 시각을 골라 주세요"); return; }
            d.dismiss();
            Sync.make(m, f, kind, t, al ? at.getTimeInMillis() : 0, !al && has[0] ? new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(at.getTime()) : null, note, false);
        });
    }

    /** 말로 부탁한 것: 보내기 전에 한 번 확인 */
    void askCards(LinearLayout list) {
        for (Db.Post p : Db.get(m).posts(50)) {
            if (!"ask".equals(p.state)) continue;
            LinearLayout c = new LinearLayout(m);
            c.setOrientation(LinearLayout.VERTICAL);
            android.graphics.drawable.GradientDrawable g = m.round(MainActivity.WHITE, 20);
            g.setStroke(m.dp(2), MainActivity.INK);
            c.setBackground(g);
            c.setPadding(m.dp(18), m.dp(16), m.dp(18), m.dp(16));
            c.addView(m.tv(p.nick + "님에게 보낼까요?", 17, MainActivity.T1, 3));
            c.addView(para(Sync.what(p)));
            LinearLayout r = new LinearLayout(m);
            TextView no = m.button("취소", false), ok = m.button("보내기", true);
            r.addView(no, new LinearLayout.LayoutParams(0, m.dp(48), 1));
            LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(0, m.dp(48), 1);
            ol.leftMargin = m.dp(8);
            r.addView(ok, ol);
            c.addView(r, gap(-2, 14));
            no.setOnClickListener(v -> Sync.answer(m, p.id, false));
            ok.setOnClickListener(v -> Sync.answer(m, p.id, true));
            LinearLayout.LayoutParams cl = m.lp(-1, -2);
            cl.bottomMargin = m.dp(12);
            list.addView(c, cl);
        }
    }
}
