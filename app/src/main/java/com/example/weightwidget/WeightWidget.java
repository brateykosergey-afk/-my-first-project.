paint.setTextSize(66);
        canvas.drawText(
                String.format(Locale.US, "%.1f кг", latest.weight),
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
            float y = 820 - 560 *
                    (m.weight - lo) / (hi - lo);

            int day = Integer.parseInt(
                    m.date.substring(0, 2));

            paint.setColor(day % 2 == 0
                    ? 0xff50d6c5 : 0xff238b91);

            canvas.drawRoundRect(
                    x, y, x + step * 0.72f,
                    820, 6, 6, paint);

            paint.setColor(0xffffffff);
            paint.setTextSize(Math.min(25, step * 0.42f));

            canvas.drawText(
                    String.format(Locale.US, "%.1f", m.weight),
                    x, y - 12, paint);

            canvas.drawText(
                    m.date.substring(0, 5),
                    x, 855, paint);
        }

        paint.setColor(0xffa9c3ce);
        paint.setTextSize(25);

        canvas.drawText(
                stale
                        ? "Сохранённые данные • нет связи"
                        : "Google Sheets • нажми для обновления",
                40, 950, paint);

        return bitmap;
    }
}
