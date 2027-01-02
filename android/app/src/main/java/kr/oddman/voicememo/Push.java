package kr.oddman.voicememo;

import android.content.Context;

import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import org.json.JSONObject;

/** 앱이 닫혀 있어도 서버가 바로 깨워 줘요. 깨우는 신호에는 내용이 없고, 깨어난 폰이 직접 받아와요 */
public class Push extends FirebaseMessagingService {
    @Override
    public void onMessageReceived(RemoteMessage m) { Sync.now(getApplicationContext()); }

    @Override
    public void onNewToken(String t) { Context c = getApplicationContext(); new Thread(() -> save(c, t), "push").start(); }

    /** 연동을 켠 사람만 깨우는 주소를 서버에 알려요 */
    static void register(Context c) {
        try {
            if (!Sync.on(c) || FirebaseApp.getApps(c).isEmpty()) return;
            FirebaseMessaging.getInstance().getToken().addOnSuccessListener(t -> new Thread(() -> save(c, t), "push").start());
        } catch (Throwable e) { android.util.Log.w("eumme", "push", e); } // 구글 서비스가 없는 폰은 15분마다 받아요
    }

    private static synchronized void save(Context c, String t) {
        if (t == null || !Sync.on(c) || t.equals(Sync.sp(c).getString("push", null))) return;
        try {
            Net.call(Sync.token(c), "push_set", new JSONObject().put("token", t));
            Sync.sp(c).edit().putString("push", t).apply();
        } catch (Exception e) { android.util.Log.w("eumme", "push", e); }
    }
}
