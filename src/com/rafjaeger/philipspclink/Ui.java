package com.rafjaeger.philipspclink;

import android.app.UiModeManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * Look and controls of the app (FWM micro system style: aluminium or graphite
 * panels, chrome buttons, blue LCD). Every control is focusable and shows a
 * thick bright outline when selected with a TV remote.
 */
final class Ui {
    final Context context;
    final boolean tv;
    final boolean dark;
    final float density;
    final int accent;

    // Palette
    final int background;
    final int panel;
    final int panelEdge;
    final int text;
    final int muted;
    final int buttonTop;
    final int buttonBottom;
    final int buttonText;

    Ui(Context context, AppSettings settings) {
        this.context = context;
        this.density = context.getResources().getDisplayMetrics().density;
        UiModeManager ui = (UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
        boolean tvMode = ui != null && ui.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
        boolean noTouch = !context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
        this.tv = tvMode || noTouch;
        this.dark = settings.theme() == 1;
        this.accent = AppSettings.LCD_GLOW[settings.lcdColor()];
        if (dark) {
            background = 0xFF14171C;
            panel = 0xFF20252C;
            panelEdge = 0xFF333A44;
            text = 0xFFE9EEF5;
            muted = 0xFF9AA4B2;
            buttonTop = 0xFF3B424D;
            buttonBottom = 0xFF262B33;
            buttonText = 0xFFF2F5FA;
        } else {
            background = 0xFFD9DDE3;
            panel = 0xFFEEF1F5;
            panelEdge = 0xFFB9C0CA;
            text = 0xFF1C2128;
            muted = 0xFF5E6772;
            buttonTop = 0xFFFDFEFF;
            buttonBottom = 0xFFC9CFD8;
            buttonText = 0xFF1C2128;
        }
    }

    int dp(float v) {
        return Math.round(v * density);
    }

    /** Text sizes: bigger on TVs (seen from the sofa). */
    float sp(float phone) {
        return tv ? phone * 1.25f : phone;
    }

    private GradientDrawable rounded(int top, int bottom, int stroke, int strokeColor, float radius) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {top, bottom});
        d.setCornerRadius(dp(radius));
        if (stroke > 0) d.setStroke(dp(stroke), strokeColor);
        return d;
    }

    /** Chrome button with pressed, selected and (TV) focused looks. */
    Drawable buttonBackground(boolean primary) {
        int top = primary ? blend(accent, 0xFF0B3A66, 0.45f) : buttonTop;
        int bottom = primary ? blend(accent, 0xFF071B33, 0.75f) : buttonBottom;
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[] {android.R.attr.state_focused}, rounded(top, bottom, 3, accent, 12));
        s.addState(new int[] {android.R.attr.state_pressed}, rounded(bottom, top, 1, panelEdge, 12));
        s.addState(new int[] {android.R.attr.state_selected}, rounded(blend(accent, top, 0.55f), blend(accent, bottom, 0.7f), 2, accent, 12));
        s.addState(new int[] {}, rounded(top, bottom, 1, panelEdge, 12));
        return s;
    }

    Drawable panelBackground() {
        return rounded(panel, blend(panel, background, 0.4f), 1, panelEdge, 16);
    }

    /** Brushed aluminium header. */
    Drawable headerBackground() {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            dark ? new int[] {0xFF4A515C, 0xFF2C3139, 0xFF3A414B} : new int[] {0xFFF4F6F9, 0xFFC4CAD3, 0xFFE2E6EC});
        d.setCornerRadius(dp(16));
        d.setStroke(dp(1), panelEdge);
        return d;
    }

    static int blend(int a, int b, float t) {
        return Color.argb(255,
            (int) (Color.red(a) * (1 - t) + Color.red(b) * t),
            (int) (Color.green(a) * (1 - t) + Color.green(b) * t),
            (int) (Color.blue(a) * (1 - t) + Color.blue(b) * t));
    }

    // ---------------------------------------------------------- widgets

    TextView title(String value) {
        TextView t = label(value, 22, text, true);
        t.setPadding(0, dp(4), 0, dp(8));
        return t;
    }

    TextView label(String value, float size, int color, boolean bold) {
        TextView t = new TextView(context);
        t.setText(value);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(size));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    TextView hint(String value) {
        TextView t = label(value, 14, muted, false);
        t.setPadding(0, dp(2), 0, dp(8));
        return t;
    }

    Button button(String value, boolean primary, View.OnClickListener action) {
        Button b = new Button(context);
        b.setText(value);
        b.setAllCaps(false);
        b.setTextColor(primary ? Color.WHITE : buttonText);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(16));
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(buttonBackground(primary));
        b.setMinHeight(dp(tv ? 56 : 48));
        b.setPadding(dp(16), dp(8), dp(16), dp(8));
        b.setFocusable(true);
        b.setSingleLine(false);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setOnClickListener(action);
        return b;
    }

    /** A row of choices where exactly one is selected (radio buttons for TV). */
    interface Choice {
        void chosen(int index);
    }

    LinearLayout choices(String[] names, int selected, int columns, Choice action) {
        LinearLayout grid = new LinearLayout(context);
        grid.setOrientation(LinearLayout.VERTICAL);
        Button[] all = new Button[names.length];
        LinearLayout row = null;
        for (int i = 0; i < names.length; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                grid.addView(row);
            }
            final int index = i;
            Button b = button(names[i], false, null);
            b.setSelected(i == selected);
            all[i] = b;
            b.setOnClickListener(v -> {
                for (Button other : all) other.setSelected(other == b);
                action.chosen(index);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            row.addView(b, lp);
        }
        // Pad the last row so buttons keep the same width.
        if (row != null) {
            for (int i = names.length % columns == 0 ? columns : names.length % columns; i < columns; i++) {
                View filler = new View(context);
                row.addView(filler, new LinearLayout.LayoutParams(0, 1, 1f));
            }
        }
        return grid;
    }

    /** On/off option as a full-width button showing its state. */
    Button toggle(String name, boolean on, Choice action) {
        Button b = button("", false, null);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        Runnable paint = () -> b.setText((b.isSelected() ? "◉  " : "○  ") + name + (b.isSelected() ? L.t("  (ligado)", "  (on)") : L.t("  (desligado)", "  (off)")));
        b.setSelected(on);
        paint.run();
        b.setOnClickListener(v -> {
            b.setSelected(!b.isSelected());
            paint.run();
            action.chosen(b.isSelected() ? 1 : 0);
        });
        return b;
    }

    /** Horizontal slider: left/right on a TV remote changes it. */
    SeekBar slider(int max, int value) {
        SeekBar s = new SeekBar(context);
        s.setMax(max);
        s.setProgress(value);
        s.setFocusable(true);
        s.setKeyProgressIncrement(1);
        s.setMinimumHeight(dp(tv ? 44 : 36));
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            s.setProgressTintList(ColorStateList.valueOf(accent));
            s.setThumbTintList(ColorStateList.valueOf(accent));
        }
        StateListDrawable focus = new StateListDrawable();
        int tint = Color.argb(46, Color.red(accent), Color.green(accent), Color.blue(accent));
        focus.addState(new int[] {android.R.attr.state_focused}, rounded(tint, tint, 2, accent, 10));
        focus.addState(new int[] {}, new GradientDrawable());
        s.setBackground(focus);
        return s;
    }

    LinearLayout section() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(panelBackground());
        box.setPadding(dp(16), dp(12), dp(16), dp(14));
        return box;
    }

    static LinearLayout.LayoutParams wide(int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = top;
        return lp;
    }
}
