package kr.oddman.voicememo;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** 음메 연동 서버와 주고받기 */
class Net {
    static final String HOST = "https://tognnsgghtmnwfwksegp.supabase.co";
    static final String API = HOST + "/functions/v1/eumme-sync";
    static final String WEB = "https://oddman-kr.github.io/voice-memo/";

    /** 서버가 알려준 사정. code로 구분하고 메시지는 그대로 보여줘도 돼요 */
    static class Bad extends Exception {
        final int status;
        final String code;
        Bad(int status, String code, String msg) { super(msg); this.status = status; this.code = code; }
        boolean later() { return status == 0 || status == 429 || status >= 500; }
    }

    private static HttpURLConnection open(String url, String method) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setRequestMethod(method);
        return c;
    }

    static JSONObject call(String token, String action, JSONObject body) throws Bad {
        HttpURLConnection c = null;
        try {
            c = open(API, "POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("x-region", "ap-northeast-2");
            if (token != null) c.setRequestProperty("x-eumme-token", token);
            byte[] data = (body == null ? new JSONObject() : body).put("action", action).toString().getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(data.length);
            try (OutputStream os = c.getOutputStream()) { os.write(data); }
            int code = c.getResponseCode();
            InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String txt = is == null ? "" : Gemini.readAll(is);
            JSONObject o;
            try { o = new JSONObject(txt); } catch (Exception e) { o = new JSONObject(); }
            if (code >= 400) throw new Bad(code, o.optString("error", ""), o.optString("message", "서버가 잠깐 안 돼요. 나중에 다시 해 주세요"));
            return o;
        } catch (Bad e) {
            throw e;
        } catch (Exception e) {
            throw new Bad(0, "net", "인터넷 연결을 확인해 주세요");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    static void put(String url, File f, String mime) throws Exception {
        HttpURLConnection c = open(url, "PUT");
        try {
            c.setDoOutput(true);
            c.setReadTimeout(300000);
            c.setRequestProperty("Content-Type", mime);
            c.setRequestProperty("x-upsert", "true");
            c.setFixedLengthStreamingMode(f.length());
            try (OutputStream os = c.getOutputStream(); InputStream in = new FileInputStream(f)) { pipe(in, os); }
            if (c.getResponseCode() >= 300) throw new Bad(c.getResponseCode(), "upload", "올리지 못했어요");
        } finally {
            c.disconnect();
        }
    }

    /** 다 받은 뒤에만 제 이름으로 바꿔요 (받다 만 파일이 남지 않게) */
    static void get(String url, File to) throws Exception {
        HttpURLConnection c = open(url, "GET");
        File tmp = new File(to.getPath() + ".part");
        try {
            if (c.getResponseCode() >= 300) throw new Bad(c.getResponseCode(), "download", "내려받지 못했어요");
            try (InputStream in = c.getInputStream(); OutputStream os = new FileOutputStream(tmp)) { pipe(in, os); }
            if (!tmp.renameTo(to)) throw new Exception("rename");
        } finally {
            tmp.delete();
            c.disconnect();
        }
    }

    static void pipe(InputStream in, OutputStream os) throws Exception {
        byte[] b = new byte[65536];
        int n;
        while ((n = in.read(b)) > 0) os.write(b, 0, n);
    }
}
