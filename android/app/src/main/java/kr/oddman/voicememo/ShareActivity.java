package kr.oddman.voicememo;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** 카톡·갤러리·브라우저에서 '공유 → 음메': 묻지 않고 바로 메모로 저장하고 정리해요 */
public class ShareActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b != null) { finish(); return; } // 화면이 다시 만들어져도 두 번 저장하지 않게
        Intent i = getIntent();
        List<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
            ArrayList<Uri> l = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (l != null) uris.addAll(l);
        } else {
            Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) uris.add(u);
        }
        uris.removeIf(u -> u == null || AttProvider.AUTH.equals(u.getAuthority()) || !"content".equals(u.getScheme()));
        CharSequence body = i.getCharSequenceExtra(Intent.EXTRA_TEXT), subj = i.getCharSequenceExtra(Intent.EXTRA_SUBJECT);
        String t = body == null ? "" : body.toString().trim();
        if (subj != null && !subj.toString().trim().isEmpty() && !t.contains(subj.toString().trim())) t = subj.toString().trim() + (t.isEmpty() ? "" : "\n" + t);
        String text = t;
        if (text.isEmpty() && uris.isEmpty()) {
            Toast.makeText(this, "음메에는 글, 사진, 영상만 넣을 수 있어요", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        Toast.makeText(this, "음메에 저장하고 있어요", Toast.LENGTH_SHORT).show();
        // 다른 앱이 준 파일은 이 화면이 살아 있는 동안만 읽을 수 있어요
        new Thread(() -> {
            long id = Db.get(this).addTextMemo(text, System.currentTimeMillis());
            int ok = 0, bad = 0;
            boolean big = false;
            for (Uri u : uris.subList(0, Math.min(20, uris.size()))) {
                try { Att.add(this, u, id, 0); ok++; } catch (Att.TooBig e) { big = true; bad++; } catch (Exception e) { bad++; android.util.Log.w("eumme", "share", e); }
            }
            if (text.isEmpty() && ok == 0) Db.get(this).deleteMemo(this, id);
            else if (Prefs.key(this).isEmpty()) Db.get(this).setStatus(id, "nokey", null);
            else Classifier.enqueue(this, id);
            String msg = text.isEmpty() && ok == 0 ? (big ? "500MB가 넘는 영상은 넣을 수 없어요" : "파일을 열지 못했어요")
                    : "음메에 저장했어요" + (ok > 0 ? " · 첨부 " + ok + "개" : "") + (bad > 0 ? " · " + bad + "개는 못 넣었어요" : "");
            Sync.touch(this);
            UiBus.changed();
            runOnUiThread(() -> { Toast.makeText(this, msg, Toast.LENGTH_LONG).show(); finish(); });
        }, "share").start();
    }
}
