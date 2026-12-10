package com.rafjaeger.philipspclink;

import android.content.Context;

import java.util.Locale;

/**
 * App language: Portuguese, English or Spanish. "auto" follows the device:
 * Portuguese or Spanish when the system is in one of them, English for every
 * other language. Spanish texts live in Es, keyed by the Portuguese text.
 */
final class L {
    static final String[] CODES = {"auto", "pt", "en", "es"};
    private static volatile String language = "pt";

    private L() {
    }

    static void init(Context context) {
        String choice = new AppSettings(context).language();
        if ("pt".equals(choice) || "en".equals(choice) || "es".equals(choice)) {
            language = choice;
        } else {
            String device = Locale.getDefault().getLanguage();
            language = "pt".equals(device) || "es".equals(device) ? device : "en";
        }
    }

    static boolean english() {
        return "en".equals(language);
    }

    static boolean spanish() {
        return "es".equals(language);
    }

    /** The text in the current language. Spanish comes from Es (Portuguese if missing). */
    static String t(String pt, String en) {
        if (english()) return en;
        if (spanish()) {
            String es = Es.TEXTS.get(pt);
            return es != null ? es : pt;
        }
        return pt;
    }

    /** One of three lists, by the current language. */
    static String[] pick(String[] pt, String[] en, String[] es) {
        return english() ? en : spanish() ? es : pt;
    }

    static String[] names() {
        return new String[] {t("Automatico (do aparelho)", "Automatic (device)"), "Português", "English", "Español"};
    }
}
