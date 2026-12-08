package de.kai_morich.simple_bluetooth_le_terminal;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.ContextCompat;

import java.util.Locale;

/**
 * Draws the 4-cell LFP pack as a battery: four cell boxes side by side, filled up to the
 * state of charge, each with its own voltage. Cells outside the normal range are colored.
 */
public class BatteryView extends View {

    private static final float CELL_LOW = 3.1f;   // default VoltWarn
    private static final float CELL_HIGH = 3.55f; // close to VoltHigh

    private final Paint shell = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint empty = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint nub = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cellBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    private float[] cells;
    private int soc = -1;

    public BatteryView(Context context) { this(context, null); }

    public BatteryView(Context context, AttributeSet attrs) {
        super(context, attrs);
        shell.setColor(0xFF9E9E9E);
        shell.setStyle(Paint.Style.STROKE);
        shell.setStrokeWidth(dp(3));
        empty.setColor(0xFF2B2B2B);
        text.setColor(0xFFFFFFFF);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setColor(0xB3FFFFFF);
        label.setTextAlign(Paint.Align.CENTER);
        nub.setColor(shell.getColor());
        cellBg.setColor(0xFF3A3A3A);
    }

    public void set(float[] cells, int soc) {
        this.cells = cells == null ? null : cells.clone();
        this.soc = soc;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float nubH = dp(10);
        float pad = dp(6);
        float strokeHalf = shell.getStrokeWidth() / 2;

        // terminals on top
        float nubW = w * 0.12f;
        r.set(w * 0.18f, 0, w * 0.18f + nubW, nubH + dp(4));
        canvas.drawRoundRect(r, dp(3), dp(3), nub);
        r.set(w * 0.82f - nubW, 0, w * 0.82f, nubH + dp(4));
        canvas.drawRoundRect(r, dp(3), dp(3), nub);
        label.setTextSize(sp(14));
        label.setColor(0xFF2B2B2B);
        canvas.drawText("−", w * 0.18f + nubW / 2, nubH, label);
        canvas.drawText("+", w * 0.82f - nubW / 2, nubH, label);

        // casing
        r.set(strokeHalf, nubH + strokeHalf, w - strokeHalf, h - strokeHalf);
        canvas.drawRoundRect(r, dp(14), dp(14), empty);
        canvas.drawRoundRect(r, dp(14), dp(14), shell);

        float left = pad + shell.getStrokeWidth();
        float top = nubH + pad + shell.getStrokeWidth();
        float right = w - pad - shell.getStrokeWidth();
        float bottom = h - pad - shell.getStrokeWidth();
        float gap = dp(6);
        float cw = (right - left - 3 * gap) / 4;
        float ch = bottom - top;

        float level = soc < 0 ? 0 : Math.max(0, Math.min(100, soc)) / 100f;
        int base = color(soc < 20 ? R.color.monitorBad : soc < 40 ? R.color.monitorWarn : R.color.monitorGood);

        text.setTextSize(sp(cw > dp(70) ? 20 : 16));
        label.setTextSize(sp(12));
        label.setColor(0xB3FFFFFF);
        for (int i = 0; i < 4; i++) {
            float x = left + i * (cw + gap);
            r.set(x, top, x + cw, bottom);
            canvas.drawRoundRect(r, dp(8), dp(8), cellBg);

            float v = cells == null ? 0 : cells[i];
            int c = base;
            if (cells != null && v < CELL_LOW) c = color(R.color.monitorBad);
            else if (cells != null && v > CELL_HIGH) c = color(R.color.monitorWarn);
            fill.setColor(c);
            if (level > 0) {
                canvas.save();
                canvas.clipRect(x, bottom - ch * level, x + cw, bottom);
                canvas.drawRoundRect(r, dp(8), dp(8), fill);
                canvas.restore();
            }

            float cx = x + cw / 2;
            canvas.drawText("Cell " + (i + 1), cx, top + dp(18), label);
            String vt = cells == null ? "–" : String.format(Locale.US, "%.3f", v);
            canvas.drawText(vt, cx, top + ch / 2 + text.getTextSize() / 3, text);
            canvas.drawText("V", cx, top + ch / 2 + text.getTextSize() / 3 + dp(18), label);
        }
    }

    private int color(int res) { return ContextCompat.getColor(getContext(), res); }
    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    private float sp(float v) { return v * getResources().getDisplayMetrics().density * getResources().getConfiguration().fontScale; }
}
