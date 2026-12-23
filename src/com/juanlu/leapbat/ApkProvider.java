package com.juanlu.leapbat;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/**
 * Proveedor mínimo para entregar el APK descargado al instalador de Android por una URI content://.
 * Evita FileUriExposedException al lanzar la instalación desde la propia app (Android 7+).
 */
public final class ApkProvider extends ContentProvider {
    static final String AUT = "com.juanlu.leapbat.apk";
    static final String FICHERO = "update.apk";

    static File fichero(android.content.Context c) { return new File(c.getCacheDir(), FICHERO); }
    static Uri uri() { return Uri.parse("content://" + AUT + "/" + FICHERO); }

    @Override public boolean onCreate() { return true; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(fichero(getContext()), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] proj, String sel, String[] args, String ord) {
        if (proj == null) proj = new String[]{ OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE };
        MatrixCursor c = new MatrixCursor(proj);
        Object[] fila = new Object[proj.length];
        for (int i = 0; i < proj.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(proj[i])) fila[i] = FICHERO;
            else if (OpenableColumns.SIZE.equals(proj[i])) fila[i] = fichero(getContext()).length();
            else fila[i] = null;
        }
        c.addRow(fila);
        return c;
    }

    @Override public String getType(Uri uri) { return "application/vnd.android.package-archive"; }
    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
