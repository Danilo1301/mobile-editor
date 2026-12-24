package dev.m3de.editor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/** Retângulo da seleção em caixa, desenhado sobre a área 3D. */
public final class BoxOverlay extends View {
    private final Paint fill = new Paint(), border = new Paint();
    private float x0, y0, x1, y1;
    private boolean visible;

    public BoxOverlay(Context context, AttributeSet attributes) {
        super(context, attributes);
        fill.setColor(0x33FF9A1A);
        border.setColor(0xFFFF9A1A);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(2);
    }

    void show(float ax, float ay, float bx, float by) {
        x0 = Math.min(ax, bx);
        y0 = Math.min(ay, by);
        x1 = Math.max(ax, bx);
        y1 = Math.max(ay, by);
        visible = true;
        invalidate();
    }

    void hide() {
        visible = false;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!visible) return;
        canvas.drawRect(x0, y0, x1, y1, fill);
        canvas.drawRect(x0, y0, x1, y1, border);
    }
}
