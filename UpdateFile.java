package unbajaj;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/** Grant the installer read access to just the verified APK in the private cache. */
public final class UpdateFile extends ContentProvider {
    private static final Uri APK = Uri.parse("content://app.unbajaj.v2.updates/update.apk");
    private static final String TYPE = "application/vnd.android.package-archive";

    static void install(Activity activity) {
        if (!file(activity).isFile()) throw new IllegalStateException("Update no longer cached");
        activity.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(APK, TYPE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    private static File file(Context context) {
        return new File(context.getCacheDir(), "update.apk");
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return APK.equals(uri) ? TYPE : null; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!APK.equals(uri) || !"r".equals(mode)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file(getContext()), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] columns, String where, String[] args, String sort) {
        if (!APK.equals(uri)) return null;
        if (columns == null) columns = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor result = new MatrixCursor(columns, 1);
        File apk = file(getContext());
        if (apk.isFile()) {
            MatrixCursor.RowBuilder row = result.newRow();
            for (String column : columns) {
                if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(apk.getName());
                else if (OpenableColumns.SIZE.equals(column)) row.add(apk.length());
                else row.add(null);
            }
        }
        return result;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) {
        throw new UnsupportedOperationException();
    }
}
