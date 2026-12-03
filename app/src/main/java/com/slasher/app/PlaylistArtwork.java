package com.slasher.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.AtomicFile;
import android.webkit.WebResourceResponse;
import com.slasher.app.data.AccountDatabase;
import com.slasher.app.data.CollectionRow;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;

/** Stores normalized cover images in each account's private device files. */
final class PlaylistArtwork {
    private static final String PREFIX = "/playlist-cover/";
    private static final int MAX_INPUT_BYTES = 20 * 1024 * 1024;
    private static final int MAX_SIDE = 1024;
    private static final Object LOCK = new Object();

    private PlaylistArtwork() {}

    private static File folder(Context context, String scope) {
        return new File(context.getFilesDir(), "playlist-covers/" + Jsons.digest(scope));
    }

    private static File file(Context context, String scope, String id) {
        return new File(folder(context, scope), Jsons.digest(id) + ".jpg");
    }

    static void requirePlaylist(Context context, String scope, String id) {
        if (!AccountStore.scope(context).equals(scope) || id == null || id.isEmpty() || id.length() > 256)
            throw new IllegalArgumentException("A playlist não está disponível.");
        CollectionRow row = AccountDatabase.open(context, scope).accountDao().collection(id);
        if (row == null || row.deleted || !"playlist".equals(row.type))
            throw new IllegalArgumentException("A playlist não está disponível.");
    }

    static String url(Context context, String scope, String id) {
        File cover = file(context, scope, id);
        return cover.isFile() ? "https://slasher.local" + PREFIX + Jsons.digest(scope) + "/"
                + cover.getName().replace(".jpg", "") + "/" + cover.lastModified() : "";
    }

    static WebResourceResponse intercept(Context context, Uri uri) {
        String path = uri.getPath();
        if (!"https".equals(uri.getScheme()) || !"slasher.local".equals(uri.getHost())
                || path == null || !path.startsWith(PREFIX)) return null;
        String scope = AccountStore.scope(context);
        java.util.List<String> segments = uri.getPathSegments();
        if (segments.size() == 4 && Jsons.digest(scope).equals(segments.get(1))
                && segments.get(2).matches("[a-f0-9]{64}") && segments.get(3).matches("[0-9]{1,19}")) {
            try {
                File cover = new File(folder(context, scope), segments.get(2) + ".jpg");
                return new WebResourceResponse("image/jpeg", null, 200, "OK",
                        Collections.singletonMap("Cache-Control", "no-store"),
                        new AtomicFile(cover).openRead());
            } catch (IOException ignored) {}
        }
        return new WebResourceResponse("image/jpeg", null, 404, "Not Found",
                Collections.singletonMap("Cache-Control", "no-store"), null);
    }

    static void save(Context context, String scope, String id, Uri uri) throws IOException {
        if (!"content".equals(uri.getScheme())) throw new IOException("Invalid image URI");
        File staged = File.createTempFile("playlist-cover-", ".image", context.getCacheDir());
        Bitmap bitmap = null;
        try {
            try (InputStream in = context.getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(staged)) {
                if (in == null) throw new IOException("Missing image");
                byte[] buffer = new byte[32 * 1024];
                int size = 0;
                for (int read; (read = in.read(buffer)) != -1;) {
                    size += read;
                    if (size > MAX_INPUT_BYTES) throw new IOException("Image exceeds 20 MB");
                    out.write(buffer, 0, read);
                }
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(staged.toString(), bounds);
            int side = Math.max(bounds.outWidth, bounds.outHeight);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || side > 32768)
                throw new IOException("Invalid image dimensions");
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                bitmap = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(staged),
                        (decoder, info, source) -> {
                            int width = info.getSize().getWidth(), height = info.getSize().getHeight();
                            float scale = Math.min(1f, MAX_SIDE / (float) Math.max(width, height));
                            decoder.setTargetSize(Math.max(1, Math.round(width * scale)),
                                    Math.max(1, Math.round(height * scale)));
                            decoder.setAllocator(android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE);
                        });
            } else {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = 1;
                while (side / options.inSampleSize > MAX_SIDE) options.inSampleSize *= 2;
                bitmap = BitmapFactory.decodeFile(staged.toString(), options);
            }
            if (bitmap == null) throw new IOException("Invalid image");
            synchronized (LOCK) {
                requirePlaylist(context, scope, id);
                AtomicFile output = new AtomicFile(file(context, scope, id));
                FileOutputStream stream = output.startWrite();
                try {
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 88, stream))
                        throw new IOException("Unable to encode image");
                    output.finishWrite(stream);
                } catch (IOException | RuntimeException error) {
                    output.failWrite(stream);
                    throw error;
                }
            }
        } finally {
            if (bitmap != null) bitmap.recycle();
            staged.delete();
        }
    }

    static void remove(Context context, String scope, String id) {
        synchronized (LOCK) {
            new AtomicFile(file(context, scope, id)).delete();
        }
    }
}
