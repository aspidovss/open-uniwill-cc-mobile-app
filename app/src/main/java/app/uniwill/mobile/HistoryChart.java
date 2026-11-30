package app.uniwill.mobile;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import org.json.JSONArray;
import org.json.JSONObject;

final class HistoryChart extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private JSONArray points = new JSONArray();
    private long seconds;
    private double end;

    HistoryChart(Context context) {
        super(context);
        setContentDescription(getContext().getString(R.string.chart_description));
    }

    boolean update(JSONArray points, long seconds) {
        this.points = points;
        this.seconds = seconds;
        end = System.currentTimeMillis() / 1000d;
        boolean valid = false;
        for (int i = 0; i < points.length(); i++) {
            JSONObject point = points.optJSONObject(i);
            if (point != null && Double.isFinite(point.optDouble("t"))) {
                valid |= Double.isFinite(point.optDouble("ct")) || Double.isFinite(point.optDouble("gt"));
            }
        }
        invalidate();
        return valid;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float size = getResources().getDisplayMetrics().density;
        float left = 41 * size, top = 13 * size, right = getWidth() - 6 * size, bottom = getHeight() - 23 * size;
        if (right <= left || bottom <= top) return;
        paint.setTextSize(12 * size);
        paint.setStyle(Paint.Style.FILL);
        for (int temp = 0; temp <= 100; temp += 25) {
            float y = bottom - (bottom - top) * temp / 100;
            paint.setColor(MainActivity.LINE);
            canvas.drawLine(left, y, right, y, paint);
            paint.setColor(MainActivity.MUTED);
            canvas.drawText(temp + "°", 2 * size, y + 3 * size, paint);
        }
        if (seconds == 0) return;
        String label = "−" + MainActivity.timeRange(getContext(), (int) seconds);
        canvas.drawText(label, left, getHeight() - 4 * size, paint);
        String now = getContext().getString(R.string.chart_now);
        canvas.drawText(now, right - paint.measureText(now), getHeight() - 4 * size, paint);
        canvas.save();
        canvas.clipRect(left, top, right + size, bottom + size);
        series(canvas, "ct", MainActivity.ACCENT, left, top, right, bottom, size);
        series(canvas, "gt", MainActivity.AMBER, left, top, right, bottom, size);
        canvas.restore();
    }

    private void series(Canvas canvas, String key, int color, float left, float top, float right, float bottom, float scale) {
        Path path = new Path();
        double prev = Double.NaN;
        paint.setColor(color);
        paint.setStrokeWidth(2 * scale);
        for (int i = 0; i < points.length(); i++) {
            JSONObject point = points.optJSONObject(i);
            double value = point == null ? Double.NaN : point.optDouble(key);
            double time = point == null ? Double.NaN : point.optDouble("t");
            if (!Double.isFinite(value) || !Double.isFinite(time)) {
                prev = Double.NaN;
                continue;
            }
            float x = right + (right - left) * (float) ((time - end) / seconds);
            float y = bottom - (bottom - top) * (float) Math.max(0, Math.min(1, value / 100));
            if (!Double.isFinite(prev) || time - prev > Math.max(12, seconds / 300d * 3)) {
                path.moveTo(x, y);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(x, y, 2 * scale, paint);
            } else {
                path.lineTo(x, y);
            }
            prev = time;
        }
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
