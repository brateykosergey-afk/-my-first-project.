package com.example.weightwidget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.widget.RemoteViews;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;

public class WeightWidget extends AppWidgetProvider {
    private static final String ACTION_REFRESH = "com.example.weightwidget.REFRESH";
    private static final String CSV_URL =
            "https://docs.google.com/spreadsheets/d/e/" +
            "2PACX-1vT-KzdH0f3VH24ciKLBSOMFBYitPX9KiABtGVDxGMZ3RLk97cI9dwNnHWMdOGAb7hwJYHke0Mi0DfK2/" +
            "pub?gid=0&single=true&output=csv";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (ACTION_REFRESH.equals(intent.getAction())) {
            int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID);
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID
                    && manager.getAppWidgetInfo(id) != null) {
                onUpdate(context, manager, new int[]{id});
            }
            return;
        }
        super.onReceive(context, intent);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                SharedPreferences prefs =
                        context.getSharedPreferences("data", Context.MODE_PRIVATE);
                String csv = prefs.getString("csv", "");
                boolean stale = true;
                String error = "Нет сохранённых данных";

                try {
                    String downloaded = downloadCsv();
                    if (parse(downloaded).isEmpty()) {
                        throw new IOException("Нет измерений в CSV");
                    }
                    csv = downloaded;
                    prefs.edit().putString("csv", csv).apply();
                    stale = false;
                } catch (SocketTimeoutException e) {
                    error = "Превышено время ожидания";
                } catch (Exception e) {
                    error = e.getMessage() == null ? "Ошибка загрузки" : e.getMessage();
                }

                Bitmap bitmap = draw(csv, stale, error);
                for (int id : ids) {
                    RemoteViews views = new RemoteViews(
                            context.getPackageName(), R.layout.widget);
                    views.setImageViewBitmap(R.id.chart, bitmap);

                    Intent refresh = new Intent(context, WeightWidget.class)
                            .setAction(ACTION_REFRESH)
                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
                    PendingIntent tap = PendingIntent.getBroadcast(
                            context, id, refresh,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                    views.setOnClickPendingIntent(R.id.chart, tap);

                    manager.updateAppWidget(id, views);
                }
            } finally {
                if (pending != null) {
                    pending.finish();
                }
            }
        }).start();
    }

    private static String downloadCsv() throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(CSV_URL).openConnection();
        try {
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(15000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "WeightWidget/1.0");

            int status = conn.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + status);
            }

            StringBuilder builder = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    builder.append(line).append('\n');
                }
            }
            return builder.toString();
        } finally {
            conn.disconnect();
        }
    }

    static class Measurement {
        final String date;
        final float weight;

        Measurement(String date, float weight) {
            this.date = date;
            this.weight = weight;
        }
    }

    static ArrayList<Measurement> parse(String csv) {
        ArrayList<Measurement> result = new ArrayList<>();
        if (csv == null) {
            return result;
        }

        csv = csv.replace("\uFEFF", "");
        for (String line : csv.split("\\r?\\n")) {
            ArrayList<String> fields = new ArrayList<>();
            StringBuilder field = new StringBuilder();
            boolean quoted = false;

            for (int i = 0; i < line.length(); i++) {
                char ch = line.charAt(i);
                if (ch == '"') {
                    if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = !quoted;
                    }
                } else if (ch == ',' && !quoted) {
                    fields.add(field.toString().trim());
                    field.setLength(0);
                } else {
                    field.append(ch);
                }
            }
            fields.add(field.toString().trim());

            if (fields.size() < 3) {
                continue;
            }

            String date = fields.get(1);
            String value = fields.get(2).replace(',', '.');
            if (!date.matches("\\d{2}\\.\\d{2}\\.\\d{4}") || value.isEmpty()) {
                continue;
            }

            try {
                float weight = Float.parseFloat(value);
                if (Float.isFinite(weight) && weight > 0) {
                    result.add(new Measurement(date, weight));
                }
            } catch (NumberFormatException ignored) {
                // Пропускаем строки без числового значения веса.
            }
        }
        return result;
    }

    static Bitmap draw(String csv, boolean stale, String error) {
        Bitmap bitmap = Bitmap.createBitmap(800, 1000, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xff101c25);

        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xffffffff);
        paint.setTextSize(43);
        canvas.drawText("Утренний вес", 40, 75, paint);

        ArrayList<Measurement> all = parse(csv);
        if (all.isEmpty()) {
            paint.setTextSize(27);
            canvas.drawText("Нет данных", 40, 150, paint);
            paint.setTextSize(21);
            drawStatus(canvas, paint, error, 195);
            drawStatus(canvas, paint, "Нажми для обновления", 950);
            return bitmap;
        }

        Measurement latest = all.get(all.size() - 1);
        paint.setTextSize(66);
        canvas.drawText(String.format(Locale.US, "%.1f кг", latest.weight),
                40, 170, paint);

        int start = Math.max(0, all.size() - 14);
        int n = all.size() - start;
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (int i = start; i < all.size(); i++) {
            min = Math.min(min, all.get(i).weight);
            max = Math.max(max, all.get(i).weight);
        }

        float lo = (float) Math.floor(min) - 1;
        float hi = (float) Math.ceil(max) + 1;
        float step = 700f / n;
        for (int j = 0; j < n; j++) {
            Measurement m = all.get(start + j);
            float x = 50 + j * step;
            float y = 820 - 560 * (m.weight - lo) / (hi - lo);
            int day = Integer.parseInt(m.date.substring(0, 2));

            paint.setColor(day % 2 == 0 ? 0xff50d6c5 : 0xff238b91);
            canvas.drawRoundRect(x, y, x + step * 0.72f, 820, 6, 6, paint);

            paint.setColor(0xffffffff);
            paint.setTextSize(Math.min(25, step * 0.42f));
            canvas.drawText(String.format(Locale.US, "%.1f", m.weight), x, y - 12, paint);
            canvas.drawText(m.date.substring(0, 5), x, 855, paint);
        }

        paint.setColor(0xffa9c3ce);
        paint.setTextSize(25);
        drawStatus(canvas, paint,
                stale ? "Сохранённые данные • " + error : "Нажми для обновления",
                950);
        return bitmap;
    }

    private static void drawStatus(Canvas canvas, Paint paint, String text, float y) {
        int length = paint.breakText(text, true, 720f, null);
        canvas.drawText(text.substring(0, length), 40, y, paint);
    }
}
