package kr.oddman.voicememo;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.LruCache;
import android.widget.ImageView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 메모에 붙인 사진·영상. 파일은 앱 안에 복사해 두니까 갤러리에서 지워도 남아요 */
public class Att {
    /** 아직 저장하지 않은 새 메모에 붙인 것 */
    static final long DRAFT = -1;
    static final int SIDE = 2048, THUMB = 480;
    static final long VIDEO_MAX = 500L << 20, SEND_MAX = 50L << 20;

    public long id, memoId, itemId, size, dur, created;
    public String uid, name, mime;
    public int w, h;
    /** 0: 폰에만 있음, 1: 서버에도 있음, 2: 커서 폰에서만 */
    public int up;

    boolean video() { return mime.startsWith("video/"); }

    static final ExecutorService IO = Executors.newFixedThreadPool(2);

    static File dir(Context c) {
        File d = new File(c.getFilesDir(), "att");
        d.mkdirs();
        return d;
    }

    File file(Context c) { return new File(dir(c), uid + ext(mime)); }
    File thumb(Context c) { return new File(dir(c), uid + ".t.jpg"); }

    static String ext(String mime) {
        switch (mime) {
            case "image/gif": return ".gif";
            case "video/webm": return ".webm";
            case "video/3gpp": return ".3gp";
            case "video/quicktime": return ".mov";
        }
        return mime.startsWith("video/") ? ".mp4" : ".jpg";
    }

    static class TooBig extends Exception { }

    /** 고른 것·찍은 것·공유받은 것을 복사해 붙여요. 오래 걸릴 수 있으니 화면 스레드에서 부르지 않아요 */
    static Att add(Context c, Uri u, long memoId, long itemId) throws Exception {
        String mime = c.getContentResolver().getType(u);
        if (mime == null) mime = u.toString().matches("(?i).*\\.(mp4|mov|webm|3gp)$") ? "video/mp4" : "image/jpeg";
        Att a = new Att();
        a.uid = UUID.randomUUID().toString();
        a.memoId = memoId;
        a.itemId = itemId;
        a.created = System.currentTimeMillis();
        a.name = nameOf(c, u);
        File raw = new File(dir(c), a.uid + ".raw");
        try {
            long max = mime.startsWith("video/") ? VIDEO_MAX : 100L << 20;
            try (InputStream in = c.getContentResolver().openInputStream(u); OutputStream os = new FileOutputStream(raw)) {
                if (in == null) throw new Exception("열 수 없는 파일");
                byte[] b = new byte[65536];
                long sum = 0;
                int n;
                while ((n = in.read(b)) > 0) { sum += n; if (sum > max) throw new TooBig(); os.write(b, 0, n); }
            }
            if (mime.startsWith("video/")) {
                a.mime = mime;
                MediaMetadataRetriever m = new MediaMetadataRetriever();
                try {
                    m.setDataSource(raw.getPath());
                    a.dur = num(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                    Bitmap f = m.getFrameAtTime(500_000);
                    if (f == null) f = m.getFrameAtTime();
                    if (f == null) { f = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888); f.eraseColor(0xFF333333); }
                    a.w = f.getWidth();
                    a.h = f.getHeight();
                    save(fit(f, THUMB), a.thumb(c), 80);
                } finally {
                    m.release();
                }
                if (!raw.renameTo(a.file(c))) throw new Exception("rename");
            } else {
                Bitmap b = decode(raw, SIDE);
                if (b == null) throw new Exception("사진이 아니에요");
                boolean gif = "image/gif".equals(mime) && raw.length() < 10 << 20;
                a.mime = gif ? mime : "image/jpeg";
                a.w = b.getWidth();
                a.h = b.getHeight();
                if (gif) { if (!raw.renameTo(a.file(c))) throw new Exception("rename"); }
                else save(b, a.file(c), 86); // 새로 저장하면서 찍은 위치 같은 정보는 빠져요
                save(fit(b, THUMB), a.thumb(c), 80);
            }
            a.size = a.file(c).length();
            a.up = a.size > SEND_MAX ? 2 : 0;
            a.id = Db.get(c).insertAtt(a);
            return a;
        } catch (Exception | OutOfMemoryError e) {
            if (a.mime != null) { a.file(c).delete(); a.thumb(c).delete(); }
            throw e instanceof Exception ? (Exception) e : new Exception("사진이 너무 커요");
        } finally {
            raw.delete();
        }
    }

    private static long num(String s) { try { return Long.parseLong(s); } catch (Exception e) { return 0; } }

    private static String nameOf(Context c, Uri u) {
        try (Cursor q = c.getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (q != null && q.moveToFirst() && q.getString(0) != null) return q.getString(0);
        } catch (Exception ignored) { }
        return new java.text.SimpleDateFormat("M월 d일 a h시 m분", java.util.Locale.KOREAN).format(new java.util.Date());
    }

    /** 긴 쪽이 side를 넘지 않게, 찍은 방향대로 세워서 읽어요 */
    static Bitmap decode(File f, int side) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0) return null;
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= side) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
        if (b == null) return null;
        int deg = 0;
        try {
            switch (new ExifInterface(f.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                case ExifInterface.ORIENTATION_ROTATE_90: deg = 90; break;
                case ExifInterface.ORIENTATION_ROTATE_180: deg = 180; break;
                case ExifInterface.ORIENTATION_ROTATE_270: deg = 270; break;
            }
        } catch (Exception ignored) { }
        b = fit(b, side);
        if (deg == 0) return b;
        Matrix m = new Matrix();
        m.postRotate(deg);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    static Bitmap fit(Bitmap b, int side) {
        int mx = Math.max(b.getWidth(), b.getHeight());
        if (mx <= side) return b;
        float k = side / (float) mx;
        return Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * k)), Math.max(1, Math.round(b.getHeight() * k)), true);
    }

    private static void save(Bitmap b, File f, int q) throws Exception {
        if (b.hasAlpha()) { // 투명한 그림은 흰 바탕으로
            Bitmap w = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(w);
            cv.drawColor(Color.WHITE);
            cv.drawBitmap(b, 0, 0, null);
            b = w;
        }
        try (OutputStream os = new FileOutputStream(f)) { if (!b.compress(Bitmap.CompressFormat.JPEG, q, os)) throw new Exception("save"); }
    }

    /** 폰에 파일이 없으면(PC에서 붙인 것, 새 폰) 서버에서 받아와요. 없으면 null */
    File ready(Context c) {
        File f = file(c);
        if (f.exists()) return f;
        return up == 1 && fetch(c, f, false) ? f : null;
    }

    File readyThumb(Context c) {
        File f = thumb(c);
        if (f.exists()) return f;
        return up == 1 && fetch(c, f, true) ? f : null;
    }

    private boolean fetch(Context c, File to, boolean small) {
        if (!Sync.on(c)) return false;
        synchronized (uid.intern()) {
            if (to.exists()) return true;
            try {
                JSONObject r = Net.call(Sync.token(c), "down", new JSONObject().put("ids", new JSONArray().put(uid)).put("thumb", small));
                Net.get(r.getJSONObject("urls").getString(uid), to);
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }

    /** AI에게 보여줄 사진들 (영상은 첫 장면) */
    static List<byte[]> forAi(Context c, long memoId) {
        List<byte[]> out = new ArrayList<>();
        for (Att a : Db.get(c).atts("memo_id", memoId)) {
            if (out.size() >= 6) break;
            File f = a.video() ? a.readyThumb(c) : a.ready(c);
            Bitmap b = f == null ? null : decode(f, 1280);
            if (b == null) continue;
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 78, bo);
            out.add(bo.toByteArray());
        }
        return out;
    }

    // ---------- 작은 그림 보여주기 ----------

    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(24 << 20) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    void show(ImageView v) {
        v.setTag(uid);
        Bitmap b = CACHE.get(uid);
        if (b != null) { v.setImageBitmap(b); return; }
        Context app = v.getContext().getApplicationContext();
        IO.execute(() -> {
            File f = readyThumb(app);
            Bitmap x = f == null ? null : decode(f, 320);
            if (x == null) return;
            CACHE.put(uid, x);
            v.post(() -> { if (uid.equals(v.getTag())) v.setImageBitmap(x); });
        });
    }

    static void deleteFiles(Context c, Att a) {
        a.file(c).delete();
        a.thumb(c).delete();
        CACHE.remove(a.uid);
    }

    static String time(long ms) { return ms <= 0 ? "" : MainActivity.dur(ms); }
}
