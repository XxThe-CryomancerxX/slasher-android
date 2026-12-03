package com.slasher.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** Read-only URI grants, deliberately scoped to Slasher's own download directory. */
public final class SlasherFileProvider extends ContentProvider {
    public static Uri uriFor(Context context, File file) {
        return new Uri.Builder().scheme("content").authority(context.getPackageName()+".files").appendPath(file.getName()).build();
    }
    private File checkedFile(Uri uri) throws FileNotFoundException {
        if (uri.getPathSegments().size()!=1) throw new FileNotFoundException("Invalid media path");
        File dir=getContext().getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir==null) throw new FileNotFoundException("Storage unavailable");
        try {
            File file=new File(dir,uri.getLastPathSegment()).getCanonicalFile();
            if (!file.getParentFile().equals(dir.getCanonicalFile()) || !file.isFile()) throw new FileNotFoundException("File unavailable");
            return file;
        } catch (IOException ex) {throw new FileNotFoundException("Invalid media path");}
    }
    @Override public boolean onCreate(){return true;}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Read-only provider");
        return ParcelFileDescriptor.open(checkedFile(uri),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public String getType(Uri uri) {
        String name=uri.getLastPathSegment();
        int dot=name==null?-1:name.lastIndexOf('.');String ext=dot<0?"":name.substring(dot+1).toLowerCase(java.util.Locale.ROOT);
        String mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);if(mime!=null)return mime;
        if(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper()){String recorded=name==null?null:new DownloadRepository(getContext()).mimeForFile(name);if(recorded!=null&&!recorded.isEmpty())return recorded;}
        return "application/octet-stream";
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sortOrder) {
        try {
            File f=checkedFile(uri);
            String[] cols=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
            MatrixCursor cursor=new MatrixCursor(cols);Object[] row=new Object[cols.length];
            for (int i=0;i<cols.length;i++) {if(OpenableColumns.DISPLAY_NAME.equals(cols[i]))row[i]=f.getName();if(OpenableColumns.SIZE.equals(cols[i]))row[i]=f.length();}
            cursor.addRow(row);return cursor;
        } catch(FileNotFoundException ex){return null;}
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException("Read-only");}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException("Read-only");}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException("Read-only");}
}
