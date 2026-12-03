// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.os.Environment;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Renders capsule cards as images for sharing.
 * Generates a visual summary of the monthly listening capsule.
 */
public final class CapsuleCardRenderer {
    private static final String TAG = "CapsuleCardRenderer";

    // Card dimensions (1080x1350 for Instagram-style portrait)
    private static final int CARD_WIDTH = 1080;
    private static final int CARD_HEIGHT = 1350;

    // Colors (dark theme)
    private static final int BG_COLOR = 0xFF0D0D0D;
    private static final int TEXT_PRIMARY = 0xFFFFFFFF;
    private static final int TEXT_SECONDARY = 0xFFB4B4B4;
    private static final int TEXT_MUTED = 0xFF949494;
    private static final int ACCENT_COLOR = 0xFFEA7351;
    private static final int SURFACE_COLOR = 0xFF1A1A1A;
    private static final int BORDER_COLOR = 0xFF2A2A2A;

    private final Context context;
    private final Paint textPaint;
    private final Paint titlePaint;
    private final Paint accentPaint;
    private final Paint surfacePaint;
    private final Paint borderPaint;
    private final Paint progressBgPaint;
    private final Paint progressFillPaint;
    private final Typeface typeface;
    private final Typeface typefaceBold;

    public CapsuleCardRenderer(Context context) {
        this.context = context.getApplicationContext();
        this.textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.surfacePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.progressBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.progressFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        // Load system font
        this.typeface = Typeface.create("sans-serif", Typeface.NORMAL);
        this.typefaceBold = Typeface.create("sans-serif", Typeface.BOLD);

        // Configure paints
        textPaint.setTypeface(typeface);
        textPaint.setColor(TEXT_PRIMARY);

        titlePaint.setTypeface(typefaceBold);
        titlePaint.setColor(TEXT_PRIMARY);

        accentPaint.setTypeface(typefaceBold);
        accentPaint.setColor(ACCENT_COLOR);

        surfacePaint.setColor(SURFACE_COLOR);
        surfacePaint.setStyle(Paint.Style.FILL);

        borderPaint.setColor(BORDER_COLOR);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(2);

        progressBgPaint.setColor(BORDER_COLOR);
        progressBgPaint.setStyle(Paint.Style.FILL);

        progressFillPaint.setColor(ACCENT_COLOR);
        progressFillPaint.setStyle(Paint.Style.FILL);
    }

    /**
     * Renders a capsule card to a bitmap.
     */
    public Bitmap renderCapsuleCard(JSONObject capsule) {
        try {
            Bitmap bitmap = Bitmap.createBitmap(CARD_WIDTH, CARD_HEIGHT, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);

            // Background
            canvas.drawColor(BG_COLOR);

            // Draw decorative top accent bar
            drawTopAccentBar(canvas);

            // Draw header with month and logo
            int y = drawHeader(canvas, capsule);

            // Draw main stats
            y = drawMainStats(canvas, capsule, y);

            // Draw top tracks
            y = drawTopTracks(canvas, capsule, y);

            // Draw top artists
            y = drawTopArtists(canvas, capsule, y);

            // Draw trends if available
            y = drawTrends(canvas, capsule, y);

            // Draw footer with branding
            drawFooter(canvas);

            return bitmap;

        } catch (Exception e) {
            Log.e(TAG, "Failed to render capsule card", e);
            return createErrorBitmap();
        }
    }

    /**
     * Saves the capsule card to a file.
     */
    public File saveCapsuleCard(JSONObject capsule, String fileName) {
        Bitmap bitmap = renderCapsuleCard(capsule);
        try {
            File dir = new File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Slasher/Capsules");
            if (!dir.exists()) dir.mkdirs();

            File file = new File(dir, fileName + ".png");
            FileOutputStream fos = new FileOutputStream(file);
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos);
            fos.flush();
            fos.close();
            bitmap.recycle();
            return file;
        } catch (Exception e) {
            Log.e(TAG, "Failed to save capsule card", e);
            bitmap.recycle();
            return null;
        }
    }

    /**
     * Generates a PDF report for the capsule.
     */
    public File generatePdfReport(JSONObject capsule, String fileName) {
        try {
            PdfDocument document = new PdfDocument();
            PdfDocument.PageInfo pageInfo = new PdfDocument.PageInfo.Builder(CARD_WIDTH, CARD_HEIGHT, 1).create();
            PdfDocument.Page page = document.startPage(pageInfo);

            Bitmap bitmap = renderCapsuleCard(capsule);
            Canvas canvas = page.getCanvas();
            canvas.drawBitmap(bitmap, 0, 0, null);
            bitmap.recycle();

            document.finishPage(page);

            File dir = new File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "Slasher/Capsules");
            if (!dir.exists()) dir.mkdirs();

            File file = new File(dir, fileName + ".pdf");
            FileOutputStream fos = new FileOutputStream(file);
            document.writeTo(fos);
            document.close();
            fos.close();

            return file;
        } catch (Exception e) {
            Log.e(TAG, "Failed to generate PDF report", e);
            return null;
        }
    }

    private void drawTopAccentBar(Canvas canvas) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(ACCENT_COLOR);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawRect(0, 0, CARD_WIDTH, 8, paint);
    }

    private int drawHeader(Canvas canvas, JSONObject capsule) {
        int y = 80;
        int padding = 60;

        // Month label
        String month = capsule.optString("month", "");
        String formattedMonth = formatMonth(month);
        titlePaint.setTextSize(48);
        canvas.drawText(formattedMonth, padding, y, titlePaint);

        // Subtitle
        y += 60;
        textPaint.setTextSize(20);
        textPaint.setColor(TEXT_SECONDARY);
        canvas.drawText("Cápsula do tempo · Slasher", padding, y, textPaint);

        // Slash logo
        y += 80;
        drawSlashLogo(canvas, padding, y - 40);

        return y + 40;
    }

    private void drawSlashLogo(Canvas canvas, int x, int y) {
        Paint logoPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        logoPaint.setColor(TEXT_PRIMARY);
        logoPaint.setStyle(Paint.Style.STROKE);
        logoPaint.setStrokeWidth(6);
        logoPaint.setStrokeCap(Paint.Cap.ROUND);

        // Draw the Slasher logo (two parallel slashes)
        int logoHeight = 60;
        int logoWidth = 40;
        int gap = 10;

        // Left slash
        canvas.drawLine(x, y + logoHeight, x + logoWidth, y, logoPaint);
        // Right slash
        canvas.drawLine(x + logoWidth + gap, y + logoHeight, x + 2 * logoWidth + gap, y, logoPaint);
    }

    private int drawMainStats(Canvas canvas, JSONObject capsule, int y) {
        long totalMs = capsule.optLong("totalMs", 0);
        int trackCount = capsule.optInt("trackCount", 0);
        int artistCount = capsule.optInt("artistCount", 0);
        int totalPlays = capsule.optInt("totalPlays", 0);

        int padding = 60;
        int cardWidth = CARD_WIDTH - 2 * padding;
        int statWidth = (cardWidth - 30) / 3;

        // Three stat cards
        String[] labels = {"Tempo", "Faixas", "Artistas"};
        String[] values = {formatDuration(totalMs), String.valueOf(trackCount), String.valueOf(artistCount)};

        for (int i = 0; i < 3; i++) {
            int x = padding + i * (statWidth + 15);
            int cardHeight = 140;

            // Card background
            RectF rect = new RectF(x, y, x + statWidth, y + cardHeight);
            canvas.drawRoundRect(rect, 16, 16, surfacePaint);
            canvas.drawRoundRect(rect, 16, 16, borderPaint);

            // Value
            titlePaint.setTextSize(36);
            titlePaint.setColor(TEXT_PRIMARY);
            float valueWidth = titlePaint.measureText(values[i]);
            canvas.drawText(values[i], x + (statWidth - valueWidth) / 2, y + 65, titlePaint);

            // Label
            textPaint.setTextSize(16);
            textPaint.setColor(TEXT_MUTED);
            float labelWidth = textPaint.measureText(labels[i]);
            canvas.drawText(labels[i], x + (statWidth - labelWidth) / 2, y + 105, textPaint);
        }

        return y + 160;
    }

    private int drawTopTracks(Canvas canvas, JSONObject capsule, int y) {
        JSONArray topTracks = capsule.optJSONArray("topTracks");
        if (topTracks == null || topTracks.length() == 0) return y;

        int padding = 60;
        int contentWidth = CARD_WIDTH - 2 * padding;

        // Section title
        titlePaint.setTextSize(28);
        titlePaint.setColor(TEXT_PRIMARY);
        canvas.drawText("Suas músicas do mês", padding, y, titlePaint);
        y += 50;

        // Draw top 10 tracks
        int maxTracks = Math.min(10, topTracks.length());
        for (int i = 0; i < maxTracks; i++) {
            JSONObject track = topTracks.optJSONObject(i);
            if (track == null) continue;

            int rank = track.optInt("rank", i + 1);
            String title = track.optString("title", "Desconhecido");
            String artist = track.optString("artist", "Desconhecido");
            long ms = track.optLong("ms", 0);

            // Rank circle
            Paint rankPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            if (rank <= 3) {
                rankPaint.setColor(ACCENT_COLOR);
            } else {
                rankPaint.setColor(BORDER_COLOR);
            }
            canvas.drawCircle(padding + 25, y + 30, 22, rankPaint);

            // Rank number
            titlePaint.setTextSize(18);
            titlePaint.setColor(rank <= 3 ? TEXT_PRIMARY : TEXT_MUTED);
            String rankStr = String.valueOf(rank);
            float rankWidth = titlePaint.measureText(rankStr);
            canvas.drawText(rankStr, padding + 25 - rankWidth / 2, y + 36, titlePaint);

            // Track info
            titlePaint.setTextSize(20);
            titlePaint.setColor(TEXT_PRIMARY);
            canvas.drawText(truncate(title, 35), padding + 65, y + 32, titlePaint);

            textPaint.setTextSize(16);
            textPaint.setColor(TEXT_SECONDARY);
            canvas.drawText(truncate(artist, 35), padding + 65, y + 58, textPaint);

            // Duration
            textPaint.setTextSize(14);
            textPaint.setColor(TEXT_MUTED);
            String dur = formatDuration(ms);
            float durWidth = textPaint.measureText(dur);
            canvas.drawText(dur, CARD_WIDTH - padding - durWidth, y + 32, textPaint);

            // Progress bar for top 3
            if (rank <= 3) {
                long maxMs = topTracks.optJSONObject(0).optLong("ms", 1);
                float progress = (float) ms / maxMs;
                float barWidth = (contentWidth - 80) * progress;
                RectF bgRect = new RectF(padding + 65, y + 70, CARD_WIDTH - padding, y + 76);
                RectF fillRect = new RectF(padding + 65, y + 70, padding + 65 + barWidth, y + 76);
                canvas.drawRoundRect(bgRect, 3, 3, progressBgPaint);
                canvas.drawRoundRect(fillRect, 3, 3, progressFillPaint);
            }

            y += 90;
        }

        return y + 20;
    }

    private int drawTopArtists(Canvas canvas, JSONObject capsule, int y) {
        JSONArray topArtists = capsule.optJSONArray("topArtists");
        if (topArtists == null || topArtists.length() == 0) return y;

        int padding = 60;
        int contentWidth = CARD_WIDTH - 2 * padding;

        // Section title
        titlePaint.setTextSize(28);
        titlePaint.setColor(TEXT_PRIMARY);
        canvas.drawText("Seus artistas do mês", padding, y, titlePaint);
        y += 50;

        // Draw top 5 artists as horizontal chips
        int maxArtists = Math.min(5, topArtists.length());
        int chipHeight = 60;
        int chipPadding = 20;
        int chipRadius = 30;

        for (int i = 0; i < maxArtists; i++) {
            JSONObject artist = topArtists.optJSONObject(i);
            if (artist == null) continue;

            int rank = artist.optInt("rank", i + 1);
            String name = artist.optString("artist", "Desconhecido");
            long ms = artist.optLong("ms", 0);

            // Chip background
            Paint chipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            chipPaint.setColor(SURFACE_COLOR);
            chipPaint.setStyle(Paint.Style.FILL);

            String label = rank + ". " + name + " · " + formatDuration(ms);
            textPaint.setTextSize(18);
            textPaint.setColor(TEXT_PRIMARY);
            float textWidth = textPaint.measureText(label);
            int chipWidth = (int) textWidth + 2 * chipPadding;

            // Wrap to next row if needed
            int x = padding + (i % 2) * (contentWidth / 2);
            if (i % 2 == 0 && i > 0) {
                y += chipHeight + 15;
            }

            RectF chipRect = new RectF(x, y, x + chipWidth, y + chipHeight);
            canvas.drawRoundRect(chipRect, chipRadius, chipRadius, chipPaint);

            // Rank indicator for top 3
            if (rank <= 3) {
                Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                dotPaint.setColor(ACCENT_COLOR);
                canvas.drawCircle(x + chipPadding / 2, y + chipHeight / 2, 8, dotPaint);
            }

            // Text
            canvas.drawText(label, x + chipPadding + (rank <= 3 ? 15 : 0), y + chipHeight / 2 + 6, textPaint);
        }

        return y + chipHeight + 30;
    }

    private int drawTrends(Canvas canvas, JSONObject capsule, int y) {
        JSONArray trends = capsule.optJSONArray("trends");
        if (trends == null || trends.length() == 0) return y;

        int padding = 60;

        // Section title
        titlePaint.setTextSize(28);
        titlePaint.setColor(TEXT_PRIMARY);
        canvas.drawText("Tendências", padding, y, titlePaint);
        y += 50;

        // Show up to 3 trends
        int maxTrends = Math.min(3, trends.length());
        for (int i = 0; i < maxTrends; i++) {
            JSONObject trend = trends.optJSONObject(i);
            if (trend == null) continue;

            String type = trend.optString("type", "");
            String text = "";

            switch (type) {
                case "new_track":
                    text = "🆕 Nova faixa: " + trend.optString("title") + " — " + trend.optString("artist");
                    break;
                case "rising_track":
                    text = "📈 " + trend.optString("title") + " subiu " + trend.optInt("changePct") + "%";
                    break;
                case "new_artist":
                    text = "🎤 Novo artista: " + trend.optString("artist");
                    break;
                case "rising_artist":
                    text = "📈 " + trend.optString("artist") + " subiu " + trend.optInt("changePct") + "%";
                    break;
                case "listening_volume":
                    int change = trend.optInt("changePct", 0);
                    String dir = change >= 0 ? "⬆️" : "⬇️";
                    text = dir + " Volume de audição " + (change >= 0 ? "aumentou" : "diminuiu") + " " + Math.abs(change) + "%";
                    break;
            }

            if (!text.isEmpty()) {
                textPaint.setTextSize(18);
                textPaint.setColor(TEXT_SECONDARY);
                canvas.drawText(text, padding, y, textPaint);
                y += 40;
            }
        }

        return y + 20;
    }

    private void drawFooter(Canvas canvas) {
        int padding = 60;
        int y = CARD_HEIGHT - 80;

        // Divider line
        borderPaint.setStrokeWidth(1);
        canvas.drawLine(padding, y - 20, CARD_WIDTH - padding, y - 20, borderPaint);

        // Branding
        textPaint.setTextSize(16);
        textPaint.setColor(TEXT_MUTED);
        canvas.drawText("Gerado pelo Slasher · Sua biblioteca de mídia", padding, y, textPaint);

        // Date
        String date = new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(new Date());
        float dateWidth = textPaint.measureText(date);
        canvas.drawText(date, CARD_WIDTH - padding - dateWidth, y, textPaint);
    }

    private Bitmap createErrorBitmap() {
        Bitmap bitmap = Bitmap.createBitmap(CARD_WIDTH, CARD_HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(BG_COLOR);
        titlePaint.setTextSize(48);
        titlePaint.setColor(ACCENT_COLOR);
        canvas.drawText("Erro ao gerar cápsula", 60, CARD_HEIGHT / 2, titlePaint);
        return bitmap;
    }

    private String formatMonth(String yearMonth) {
        if (yearMonth.length() != 7) return yearMonth;
        String[] months = {"Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho",
            "Julho", "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro"};
        int year = Integer.parseInt(yearMonth.substring(0, 4));
        int month = Integer.parseInt(yearMonth.substring(5, 7));
        return months[month - 1] + " " + year;
    }

    private String formatDuration(long ms) {
        long minutes = ms / 60000;
        long hours = minutes / 60;
        if (hours > 0) {
            return hours + "h " + (minutes % 60) + "min";
        }
        return minutes + "min";
    }

    private String truncate(String text, int maxLen) {
        if (text.length() <= maxLen) return text;
        return text.substring(0, maxLen - 1) + "…";
    }
}