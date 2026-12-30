package com.example.flappybird;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.widget.TextView;

/** TextView with a crisp, unblurred #533846 drop shadow under white text. */
public final class PixelTextView extends TextView {
    private static final int SHADOW_COLOR = Color.rgb(83, 56, 70);

    public PixelTextView(Context context) {
        super(context);
    }

    public PixelTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public PixelTextView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (getCurrentTextColor() == Color.WHITE) {
            Paint paint = getPaint();
            int color = paint.getColor();
            int alpha = paint.getAlpha();
            paint.setColor(SHADOW_COLOR);
            float offset = 3f * getResources().getDisplayMetrics().density;
            canvas.save();
            canvas.translate(offset, offset);
            super.onDraw(canvas);
            canvas.restore();
            paint.setColor(color);
            paint.setAlpha(alpha);
        }
        super.onDraw(canvas);
    }
}
