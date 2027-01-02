package kr.oddman.voicememo;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** 카메라 앱이 찍은 것을 받거나, 다른 앱에 사진을 공유할 때만 잠깐 열어 주는 문 */
public class AttProvider extends ContentProvider {
    static final String AUTH = "kr.oddman.voicememo.att";

    static File cam(Context c, boolean video) {
        File d = new File(c.getCacheDir(), "cam");
        d.mkdirs();
        return new File(d, System.currentTimeMillis() + (video ? ".mp4" : ".jpg"));
    }

    static Uri uri(File f) { return Uri.parse("content://" + AUTH + "/" + f.getParentFile().getName() + "/" + Uri.encode(f.getName())); }

    private File file(Uri u) throws FileNotFoundException {
        java.util.List<String> p = u.getPathSegments();
        if (p.size() != 2 || p.get(1).contains("/") || p.get(1).startsWith(".")) throw new FileNotFoundException();
        if ("cam".equals(p.get(0))) return new File(new File(getContext().getCacheDir(), "cam"), p.get(1));
        if ("att".equals(p.get(0))) return new File(Att.dir(getContext()), p.get(1));
        throw new FileNotFoundException();
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        File f = file(u);
        boolean cam = "cam".equals(u.getPathSegments().get(0));
        return ParcelFileDescriptor.open(f, cam ? ParcelFileDescriptor.parseMode(mode) : ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri u) {
        String n = u.getLastPathSegment() == null ? "" : u.getLastPathSegment();
        return n.endsWith(".gif") ? "image/gif" : n.endsWith(".jpg") ? "image/jpeg" : n.endsWith(".webm") ? "video/webm" : n.endsWith(".mov") ? "video/quicktime" : n.endsWith(".3gp") ? "video/3gpp" : "video/mp4";
    }

    @Override
    public Cursor query(Uri u, String[] cols, String s, String[] a, String o) {
        try {
            File f = file(u);
            MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
            c.addRow(new Object[]{(getType(u).startsWith("video") ? "음메 영상" : "음메 사진") + f.getName().substring(f.getName().lastIndexOf('.')), f.length()});
            return c;
        } catch (FileNotFoundException e) {
            return null;
        }
    }

    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
