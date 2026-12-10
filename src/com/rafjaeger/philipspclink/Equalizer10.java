package com.rafjaeger.philipspclink;

import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.os.Build;

/**
 * Sound Agent style 10-band equalizer (same bands, presets and VBass as the
 * Windows app). Android 9+ uses DynamicsProcessing on the global output mix;
 * older systems fall back to the system Equalizer with its own bands.
 * Some TV boxes block global effects: then available() is false.
 */
final class Equalizer10 {
    static final int[] BANDS_HZ = {31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000};
    static final String[] BAND_LABELS = {"31", "62", "125", "250", "500", "1K", "2K", "4K", "8K", "16K"};
    static final float MIN_DB = -12f;
    static final float MAX_DB = 12f;
    static final float VBASS_MAX_DB = 9f;

    /** Saved preset keys (also the Portuguese names). */
    static final String[] PRESET_NAMES = {"Normal", "Rock", "Pop", "Jazz", "Classic", "Graves", "Vocal"};

    static String[] presetLabels() {
        return L.pick(PRESET_NAMES, new String[] {"Normal", "Rock", "Pop", "Jazz", "Classical", "Bass", "Vocal"},
            new String[] {"Normal", "Rock", "Pop", "Jazz", "Clásica", "Graves", "Vocal"});
    }
    static final float[][] PRESETS = {
        {0, 0, 0, 0, 0, 0, 0, 0, 0, 0},
        {5, 4, 3, 1, -1, -1, 1, 3, 4, 5},
        {-1, 1, 3, 4, 3, 0, -1, -1, 1, 2},
        {3, 2, 1, 2, -1, -1, 0, 1, 2, 3},
        {4, 3, 2, 1, 0, 0, 0, 1, 2, 3},
        {7, 6, 4, 2, 0, 0, 0, 0, 0, 0},
        {-2, -1, 0, 2, 4, 4, 3, 1, 0, -1},
    };

    private DynamicsProcessing dynamics;
    private Equalizer legacy;
    private String error = "";

    static float[] preset(String name) {
        for (int i = 0; i < PRESET_NAMES.length; i++) {
            if (PRESET_NAMES[i].equals(name)) return PRESETS[i].clone();
        }
        return null;
    }

    boolean available() {
        return dynamics != null || legacy != null;
    }

    String error() {
        return error;
    }

    /** Effective gains: user curve plus VBass on the lowest bands. */
    static float[] effective(float[] gains, int vbass) {
        float[] out = new float[BANDS_HZ.length];
        float boost = VBASS_MAX_DB * vbass / 100f;
        for (int i = 0; i < out.length; i++) {
            float g = i < gains.length ? gains[i] : 0f;
            if (i == 0) g += boost;
            else if (i == 1) g += boost * 0.8f;
            else if (i == 2) g += boost * 0.35f;
            out[i] = Math.max(MIN_DB, Math.min(MAX_DB + VBASS_MAX_DB, g));
        }
        return out;
    }

    /** Opens the effect (if needed) and applies the curve; false when not possible. */
    boolean apply(boolean enabled, float[] gains, int vbass) {
        float[] g = effective(gains, vbass);
        float peak = 0;
        for (float v : g) peak = Math.max(peak, v);
        try {
            if (Build.VERSION.SDK_INT >= 28) return applyDynamics(enabled, g, peak);
            return applyLegacy(enabled, g);
        } catch (Throwable t) {
            error = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            release();
            return false;
        }
    }

    private boolean applyDynamics(boolean enabled, float[] g, float peak) {
        if (dynamics == null) {
            DynamicsProcessing.Config config = new DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                true, BANDS_HZ.length, false, 0, false, 0, true).build();
            dynamics = new DynamicsProcessing(0, 0, config);
        }
        for (int ch = 0; ch < 2; ch++) {
            DynamicsProcessing.Eq eq = new DynamicsProcessing.Eq(true, true, BANDS_HZ.length);
            for (int i = 0; i < BANDS_HZ.length; i++) {
                // Each band ends halfway (geometrically) to the next center.
                float cutoff = i + 1 < BANDS_HZ.length
                    ? (float) Math.sqrt(BANDS_HZ[i] * (double) BANDS_HZ[i + 1]) : 20000f;
                eq.setBand(i, new DynamicsProcessing.EqBand(true, cutoff, g[i]));
            }
            dynamics.setPreEqByChannelIndex(ch, eq);
            // Headroom so boosted bands never clip, like Sound Agent's preamp.
            dynamics.setInputGainbyChannel(ch, -peak);
        }
        dynamics.setEnabled(enabled);
        return true;
    }

    private boolean applyLegacy(boolean enabled, float[] g) {
        if (legacy == null) legacy = new Equalizer(0, 0);
        short bands = legacy.getNumberOfBands();
        short[] range = legacy.getBandLevelRange();
        for (short b = 0; b < bands; b++) {
            int center = legacy.getCenterFreq(b) / 1000; // mHz -> Hz
            int nearest = 0;
            for (int i = 1; i < BANDS_HZ.length; i++) {
                if (Math.abs(Math.log(BANDS_HZ[i] / (double) Math.max(1, center)))
                    < Math.abs(Math.log(BANDS_HZ[nearest] / (double) Math.max(1, center)))) nearest = i;
            }
            int level = Math.round(g[nearest] * 100); // millibels
            legacy.setBandLevel(b, (short) Math.max(range[0], Math.min(range[1], level)));
        }
        legacy.setEnabled(enabled);
        return true;
    }

    void release() {
        try {
            if (dynamics != null) dynamics.release();
        } catch (Throwable ignored) {
        }
        try {
            if (legacy != null) legacy.release();
        } catch (Throwable ignored) {
        }
        dynamics = null;
        legacy = null;
    }
}
