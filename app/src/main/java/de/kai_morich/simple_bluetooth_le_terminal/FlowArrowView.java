package de.kai_morich.simple_bluetooth_le_terminal;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

/**
 * A big block arrow showing which way energy flows: up into the battery while charging,
 * down out of the battery while discharging, a flat bar when idle.
 */
public class FlowArrowView extends View {

    public enum Direction { UP, DOWN, NONE }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private Direction direction = Direction.NONE;

    public FlowArrowView(Context context) { this(context, null); }

    public FlowArrowView(Context context, AttributeSet attrs) {
        super(context, attrs);
        paint.setColor(0xFF757575);
        paint.setStyle(Paint.Style.FILL);
    }

    public void set(Direction direction, int color) {
        this.direction = direction;
        paint.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float cx = w / 2;
        float shaft = Math.min(w * 0.36f, h * 0.4f);
        float head = Math.min(w * 0.9f, h * 0.9f);
        float headH = Math.min(h * 0.45f, head * 0.6f);
        path.reset();
        if (direction == Direction.NONE) {
            float bar = shaft * 0.5f;
            canvas.drawRoundRect(cx - head / 2, h / 2 - bar / 2, cx + head / 2, h / 2 + bar / 2, bar / 2, bar / 2, paint);
            return;
        }
        // arrow pointing up, flipped for DOWN
        path.moveTo(cx, 0);
        path.lineTo(cx + head / 2, headH);
        path.lineTo(cx + shaft / 2, headH);
        path.lineTo(cx + shaft / 2, h);
        path.lineTo(cx - shaft / 2, h);
        path.lineTo(cx - shaft / 2, headH);
        path.lineTo(cx - head / 2, headH);
        path.close();
        if (direction == Direction.DOWN) {
            canvas.save();
            canvas.scale(1, -1, cx, h / 2);
            canvas.drawPath(path, paint);
            canvas.restore();
        } else {
            canvas.drawPath(path, paint);
        }
    }
}
