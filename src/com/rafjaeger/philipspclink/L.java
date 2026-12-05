package com.rafjaeger.philipspclink;

import android.content.Context;

import java.util.Locale;

/**
 * App language: Portuguese or English. "auto" follows the device: Portuguese
 * when the system is in Portuguese, English for every other language.
 */
final class L {
    static final String[] CODES = {"auto", "pt", "en"};
    private static volatile boolean english;

    private L() {
    }

    static void init(Context context) {
        String choice = new AppSettings(context).language();
        if ("pt".equals(choice)) english = false;
        else if ("en".equals(choice)) english = true;
        else english = !Locale.getDefault().getLanguage().equals("pt");
    }

    static boolean english() {
        return english;
    }

    /** The Portuguese or the English text, by the current language. */
    static String t(String pt, String en) {
        return english ? en : pt;
    }

    static String[] names() {
        return new String[] {t("Automatico (do aparelho)", "Automatic (device)"), "Portugues", "English"};
    }
}
