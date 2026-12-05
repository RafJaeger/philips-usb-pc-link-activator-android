package com.rafjaeger.philipspclink;

import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

/**
 * Back-lit dot-matrix display, a copy of the stereo's display: it shows the
 * exact window of characters the stereo is showing, plus small indicators.
 */
final class LcdView extends View {
    private static final String[] INDICATORS = {"USB", "PC LINK", "PLAY", "EQ"};

    private final Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bezel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotOn = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotOff = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private String text = "        ";
    private int cells = 8;
    private int color = AppSettings.LCD_GLOW[0];
    private final boolean[] lit = new boolean[INDICATORS.length];

    LcdView(Context context) {
        super(context);
        setLayerType(LAYER_TYPE_SOFTWARE, null); // the glow needs a blur mask
        label.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        setContentDescription(L.t("Visor do radio", "Stereo display"));
    }

    void setColor(int argb) {
        color = argb;
        invalidate();
    }

    void setCells(int count) {
        cells = Math.max(4, Math.min(16, count));
        requestLayout();
        invalidate();
    }

    void setText(String value) {
        String t = value == null ? "" : value.toUpperCase(java.util.Locale.ROOT);
        if (!t.equals(text)) {
            text = t;
            invalidate();
        }
    }

    void setIndicator(int index, boolean on) {
        if (lit[index] != on) {
            lit[index] = on;
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        // Each character is 6 dots wide (5 + gap) and the matrix is 7 dots high.
        float dot = (w * 0.86f) / (cells * 6f);
        int h = (int) (dot * 7 + dot * 7.5f);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        float radius = h * 0.12f;
        // Bezel and the dark blue glass behind the dots.
        bezel.setShader(new LinearGradient(0, 0, 0, h, 0xFF3A3F47, 0xFF16191E, Shader.TileMode.CLAMP));
        rect.set(0, 0, w, h);
        canvas.drawRoundRect(rect, radius, radius, bezel);
        float inset = h * 0.07f;
        rect.set(inset, inset, w - inset, h - inset);
        int deep = Color.argb(255, Color.red(color) / 9, Color.green(color) / 9, Color.blue(color) / 7 + 8);
        int shine = Color.argb(255, Color.red(color) / 5, Color.green(color) / 5, Color.blue(color) / 4 + 12);
        glass.setShader(new LinearGradient(0, rect.top, 0, rect.bottom, shine, deep, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(rect, radius * 0.7f, radius * 0.7f, glass);

        // Indicators along the top edge.
        float labelSize = h * 0.11f;
        label.setTextSize(labelSize);
        float x = rect.left + h * 0.12f;
        for (int i = 0; i < INDICATORS.length; i++) {
            label.setColor(lit[i] ? color : Color.argb(60, Color.red(color), Color.green(color), Color.blue(color)));
            canvas.drawText(INDICATORS[i], x, rect.top + labelSize * 1.35f, label);
            x += label.measureText(INDICATORS[i]) + h * 0.16f;
        }

        // Dot matrix.
        float dot = (w * 0.86f) / (cells * 6f);
        float matrixW = dot * (cells * 6 - 1);
        float left = (w - matrixW) / 2f;
        float top = rect.top + (rect.height() - dot * 7) / 2f + labelSize * 0.45f;
        float r = dot * 0.36f;
        dotOn.setColor(color);
        dotGlow.setColor(color);
        dotGlow.setAlpha(110);
        dotGlow.setMaskFilter(new BlurMaskFilter(Math.max(1f, dot * 0.7f), BlurMaskFilter.Blur.NORMAL));
        dotOff.setColor(Color.argb(28, Color.red(color), Color.green(color), Color.blue(color)));
        for (int c = 0; c < cells; c++) {
            char ch = c < text.length() ? text.charAt(c) : ' ';
            for (int col = 0; col < 5; col++) {
                int bits = Font5x7.column(ch, col);
                float cx = left + (c * 6 + col) * dot + dot / 2f;
                for (int row = 0; row < 7; row++) {
                    float cy = top + row * dot + dot / 2f;
                    if ((bits & (1 << row)) != 0) {
                        canvas.drawCircle(cx, cy, r * 1.6f, dotGlow);
                        canvas.drawCircle(cx, cy, r, dotOn);
                    } else {
                        canvas.drawCircle(cx, cy, r, dotOff);
                    }
                }
            }
        }
    }
}
