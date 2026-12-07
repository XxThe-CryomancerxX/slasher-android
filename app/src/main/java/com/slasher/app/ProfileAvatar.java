// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.media.ExifInterface;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

final class ProfileAvatar {
    private static final int SIDE = 128;
    private static final int MAX_BYTES = 24 * 1024;

    static String encode(ContentResolver resolver, Uri uri) throws IOException {
        if (!"content".equals(uri.getScheme())) throw new IOException("Expected selected photo");
        Bitmap bitmap = Build.VERSION.SDK_INT >= 28 ? decodeOriented(resolver, uri) : decodeSampled(resolver, uri);
        if (bitmap == null) throw new IOException("Unreadable photo");
        Bitmap square = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888);
        try {
            int width = bitmap.getWidth(), height = bitmap.getHeight(), side = Math.min(width, height);
            int left = (width - side) / 2, top = (height - side) / 2;
            Canvas canvas = new Canvas(square);
            canvas.drawColor(Color.rgb(39, 33, 48));
            canvas.drawBitmap(bitmap, new Rect(left, top, left + side, top + side),
                    new Rect(0, 0, SIDE, SIDE), new Paint(Paint.FILTER_BITMAP_FLAG));
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            for (int quality = 87; quality >= 57; quality -= 10) {
                bytes.reset();
                if (!square.compress(Bitmap.CompressFormat.JPEG, quality, bytes)) break;
                if (bytes.size() <= MAX_BYTES) {
                    return "data:image/jpeg;base64," + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
                }
            }
            throw new IOException("Photo exceeds thumbnail limit");
        } finally {
            bitmap.recycle();
            square.recycle();
        }
    }

    @androidx.annotation.RequiresApi(28)
    private static Bitmap decodeOriented(ContentResolver resolver, Uri uri) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri), (decoder, info, source) -> {
            int width = info.getSize().getWidth(), height = info.getSize().getHeight();
            checkDimensions(width, height);
            float factor = Math.max(1f, Math.max(width, height) / 512f);
            decoder.setTargetSize(Math.max(1, (int) (width / factor)), Math.max(1, (int) (height / factor)));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }

    private static Bitmap decodeSampled(ContentResolver resolver, Uri uri) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream input = resolver.openInputStream(uri)) {
            if (input == null) throw new IOException("Unreadable photo");
            BitmapFactory.decodeStream(input, null, options);
        }
        checkDimensions(options.outWidth, options.outHeight);
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 512) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        Bitmap bitmap;
        try (InputStream input = resolver.openInputStream(uri)) {
            if (input == null) throw new IOException("Unreadable photo");
            bitmap = BitmapFactory.decodeStream(input, null, options);
        }
        if (bitmap == null) return null;
        try (InputStream input = resolver.openInputStream(uri)) {
            if (input == null) return bitmap;
            int orientation = new ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            Matrix transform = new Matrix();
            switch (orientation) {
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: transform.setScale(-1f, 1f); break;
                case ExifInterface.ORIENTATION_ROTATE_180: transform.setRotate(180f); break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL: transform.setScale(1f, -1f); break;
                case ExifInterface.ORIENTATION_TRANSPOSE:
                    transform.setRotate(90f);
                    transform.postScale(-1f, 1f);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_90: transform.setRotate(90f); break;
                case ExifInterface.ORIENTATION_TRANSVERSE:
                    transform.setRotate(-90f);
                    transform.postScale(-1f, 1f);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_270: transform.setRotate(-90f); break;
                default: return bitmap;
            }
            Bitmap corrected = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), transform, true);
            if (corrected != bitmap) bitmap.recycle();
            return corrected;
        } catch (IOException unsupportedMetadata) {
            return bitmap;
        }
    }

    private static void checkDimensions(int width, int height) {
        if (width < 1 || height < 1 || width > 16000 || height > 16000
                || (long) width * height > 100_000_000L) throw new IllegalArgumentException("Invalid photo size");
    }
}
