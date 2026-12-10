package com.rafjaeger.philipspclink;

import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * What the stereo display shows: modes, effects and notices
 * (port of display_modes.py from the Windows app).
 *
 * Modes (cycled with the stereo's two playlist buttons or from the app):
 *   music   title and artist of the playing media, as separate pages
 *   clock   HH:MM:SS
 *   system  memory use and battery of this Android device
 *   net     internet download and upload speed
 *   text    free text typed in the app (only offered when not empty)
 *   auto    all of them in turn
 * Only the music and a long free text scroll; everything else stays still.
 */
final class DisplayComposer {
    static final String[] MODES = {"music", "clock", "system", "net", "text", "auto"};
    static final String[] EFFECTS = {"scroll", "bounce", "type"};

    static String[] modeNames() {
        return L.pick(new String[] {"Musica", "Relogio", "Aparelho (memoria/bateria)", "Internet (download/upload)",
                "Texto livre", "Auto (alternar)"},
            new String[] {"Music", "Clock", "Device (memory/battery)", "Internet (download/upload)", "Free text", "Auto (rotate)"},
            new String[] {"Música", "Reloj", "Dispositivo (memoria/batería)", "Internet (bajada/subida)", "Texto libre",
                "Auto (alternar)"});
    }

    /** Mode names shown on the stereo display when the mode changes. */
    private static String[] modeLabels() {
        return L.pick(new String[] {"MUSICA", "RELOGIO", "SISTEMA", "INTERNET", "TEXTO", "AUTO"},
            new String[] {"MUSIC", "CLOCK", "SYSTEM", "INTERNET", "TEXT", "AUTO"},
            new String[] {"MUSICA", "RELOJ", "SISTEMA", "INTERNET", "TEXTO", "AUTO"});
    }

    static String[] effectNames() {
        return L.pick(new String[] {"Rolar", "Quicar", "Digitar"}, new String[] {"Scroll", "Bounce", "Type"},
            new String[] {"Desplazar", "Rebotar", "Escribir"});
    }

    static final int MAX_TEXT_CHARS = 16;  // a FWM589 freezes above 16 characters
    static final int SAFE_WIDTH = 8;       // every PC Link display shows at least 8

    private static final double STEP_S = 0.33;
    private static final double HOLD_S = 1.6;
    private static final double TYPE_STEP_S = 0.12;
    private static final double LABEL_S = 1.3;
    private static final double NOTICE_S = 2.0;
    private static final double PAGE_S = 3.5;
    private static final double END_HOLD_S = 1.2;
    private static final double TITLE_S = 6.0;
    private static final double TITLE_HOLD_S = 2.5;
    private static final double TITLE_END_S = 2.0;
    private static final double APP_NAME_S = 2.0;
    private static final String GAP = "   ";

    /** Memory / battery / network figures of this device. */
    interface Stats {
        int memoryPercent();
        int batteryPercent(); // -1 when there is no battery (TV boxes)
        double downBytesPerS();
        double upBytesPerS();
    }

    private static final class Timing {
        final double still;
        final double hold;
        final double end;

        Timing(double still, double hold, double end) {
            this.still = still;
            this.hold = hold;
            this.end = end;
        }
    }

    private static final Timing PAGE_TIMING = new Timing(PAGE_S, HOLD_S, END_HOLD_S);
    private static final Timing TITLE_TIMING = new Timing(TITLE_S, TITLE_HOLD_S, TITLE_END_S);
    private static final Timing APP_TIMING = new Timing(APP_NAME_S, HOLD_S, END_HOLD_S);

    private final Stats stats;
    private String mode = "music";
    private String effect = "scroll";
    private String freeText = "";
    double autoSeconds = 8.0;
    volatile boolean noticesEnabled = true;
    private int width = 8;

    private String noticeText;
    private String[] noticePages;
    private double noticeUntil;
    private double noticeStarted;
    private String contentKey;
    private double contentStarted;
    private String lastStatus;
    interface ModeListener {
        void changed(String mode);
    }
    volatile ModeListener onModeChange;

    DisplayComposer(Stats stats) {
        this.stats = stats;
    }

    // ------------------------------------------------------------- text

    /** ASCII for the unit's display: no accents, no quotes, single spaces. */
    static String displayText(String value, int limit) {
        if (value == null) return "";
        String text = Normalizer.normalize(value, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        StringBuilder sb = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (c >= 0x20 && c < 0x7F && c != '"') sb.append(c);
            else if (Character.isWhitespace(c)) sb.append(' ');
        }
        String clean = sb.toString().trim().replaceAll("\\s+", " ");
        return clean.length() > limit ? clean.substring(0, limit).trim() : clean;
    }

    private static String spaces(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(' ');
        return sb.toString();
    }

    private static String padRight(String text, int width) {
        return text.length() >= width ? text : text + spaces(width - text.length());
    }

    /** Center a short text; short texts stay inside the first 8 characters. */
    static String fit(String text, int width) {
        if (text.length() > width) text = text.substring(0, width);
        int area = width > SAFE_WIDTH && text.length() <= SAFE_WIDTH ? SAFE_WIDTH : width;
        int pad = area - text.length();
        return padRight(spaces(pad / 2) + text + spaces(pad - pad / 2), width);
    }

    static String scrollWindow(String text, int width, double elapsed, double hold) {
        if (text.length() <= width) return fit(text, width);
        String loop = text + GAP;
        double cycle = hold + loop.length() * STEP_S;
        double t = elapsed % cycle;
        int offset = t < hold ? 0 : Math.min(loop.length() - 1, (int) ((t - hold) / STEP_S) + 1);
        return (loop + loop).substring(offset, offset + width);
    }

    static String bounceWindow(String text, int width, double elapsed, double hold) {
        if (text.length() <= width) return fit(text, width);
        int span = text.length() - width;
        double leg = span * STEP_S;
        double cycle = 2 * hold + 2 * leg;
        double t = elapsed % cycle;
        int offset;
        if (t < hold) offset = 0;
        else if (t < hold + leg) offset = Math.min(span, (int) ((t - hold) / STEP_S) + 1);
        else if (t < 2 * hold + leg) offset = span;
        else offset = Math.max(0, span - (int) ((t - 2 * hold - leg) / STEP_S) - 1);
        return text.substring(offset, offset + width);
    }

    static String typeWindow(String text, int width, double elapsed) {
        int visible = Math.min(text.length(), width);
        int typed = (int) (elapsed / TYPE_STEP_S) + 1;
        if (typed < visible) {
            if (text.length() > width) return padRight(text.substring(0, typed), width);
            String centered = fit(text, width);
            int start = centered.indexOf(text.isEmpty() ? " " : text.substring(0, 1));
            if (start < 0) start = 0;
            return padRight(centered.substring(0, Math.min(centered.length(), start + typed)), width);
        }
        if (text.length() <= width) return fit(text, width);
        return scrollWindow(text, width, elapsed - visible * TYPE_STEP_S, HOLD_S);
    }

    private static double pageDuration(String text, int width, String effect, Timing timing) {
        if (text.length() <= width) {
            return timing.still + ("type".equals(effect) ? Math.min(text.length(), width) * TYPE_STEP_S : 0.0);
        }
        int span = text.length() - width;
        double duration = timing.hold + span * STEP_S + timing.end;
        if ("bounce".equals(effect)) duration += span * STEP_S + timing.hold;
        if ("type".equals(effect)) duration += width * TYPE_STEP_S;
        return duration;
    }

    private static String pageWindow(String text, int width, double elapsed, String effect, Timing timing) {
        if ("type".equals(effect)) {
            double typedS = Math.min(text.length(), width) * TYPE_STEP_S;
            if (elapsed < typedS) return typeWindow(text, width, elapsed);
            elapsed -= typedS;
        }
        if (text.length() <= width) return fit(text, width);
        if ("bounce".equals(effect)) return bounceWindow(text, width, elapsed, timing.hold);
        int span = text.length() - width;
        int offset = elapsed < timing.hold ? 0 : Math.min(span, (int) ((elapsed - timing.hold) / STEP_S) + 1);
        return text.substring(offset, offset + width);
    }

    private static List<String> nonEmpty(String[] pages) {
        List<String> out = new ArrayList<>();
        for (String p : pages) if (p != null && !p.isEmpty()) out.add(p);
        return out;
    }

    static double pagesDuration(String[] pages, int width, String effect) {
        List<String> list = nonEmpty(pages);
        double total = 0;
        for (int i = 0; i < list.size(); i++) total += pageDuration(list.get(i), width, effect, i == 0 ? TITLE_TIMING : PAGE_TIMING);
        return total;
    }

    static String pagesWindow(String[] pages, int width, double elapsed, String effect) {
        List<String> list = nonEmpty(pages);
        if (list.isEmpty()) return fit("", width);
        if (list.size() == 1 && list.get(0).length() <= width) {
            return "type".equals(effect) ? pageWindow(list.get(0), width, elapsed, effect, TITLE_TIMING) : fit(list.get(0), width);
        }
        double total = pagesDuration(pages, width, effect);
        double t = elapsed % total;
        for (int i = 0; i < list.size(); i++) {
            Timing timing = i == 0 ? TITLE_TIMING : PAGE_TIMING;
            double d = pageDuration(list.get(i), width, effect, timing);
            if (t < d) return pageWindow(list.get(i), width, t, effect, timing);
            t -= d;
        }
        return pageWindow(list.get(list.size() - 1), width, 0, effect, PAGE_TIMING);
    }

    static double notificationDuration(String[] pages, int width) {
        double total = 0;
        for (int i = 0; i < pages.length; i++) total += pageDuration(pages[i], width, "scroll", i == 0 ? APP_TIMING : PAGE_TIMING);
        return total;
    }

    static String notificationWindow(String[] pages, int width, double elapsed) {
        for (int i = 0; i < pages.length; i++) {
            Timing timing = i == 0 ? APP_TIMING : PAGE_TIMING;
            double d = pageDuration(pages[i], width, "scroll", timing);
            if (elapsed < d) return pageWindow(pages[i], width, elapsed, "scroll", timing);
            elapsed -= d;
        }
        String last = pages[pages.length - 1];
        return pageWindow(last, width, pageDuration(last, width, "scroll", PAGE_TIMING), "scroll", PAGE_TIMING);
    }

    static String formatRate(double bytesPerS) {
        double v = Math.max(0, bytesPerS);
        if (v < 1000) return v >= 100 ? String.format(Locale.US, "%.1fK", v / 1000) : "0K";
        if (v < 1_000_000) return String.format(Locale.US, "%.0fK", v / 1000);
        if (v < 10_000_000) return String.format(Locale.US, "%.1fM", v / 1_000_000);
        return String.format(Locale.US, "%.0fM", v / 1_000_000);
    }

    // ------------------------------------------------------- settings

    synchronized String mode() {
        return mode;
    }

    synchronized String effect() {
        return effect;
    }

    synchronized List<String> availableModes() {
        List<String> modes = new ArrayList<>();
        modes.add("music");
        modes.add("clock");
        modes.add("system");
        modes.add("net");
        if (!displayText(freeText, 80).isEmpty()) modes.add("text");
        modes.add("auto");
        return modes;
    }

    static int modeIndex(String mode) {
        for (int i = 0; i < MODES.length; i++) if (MODES[i].equals(mode)) return i;
        return 0;
    }

    void setMode(String newMode, double now, boolean announce) {
        boolean changed;
        synchronized (this) {
            if (modeIndex(newMode) == 0 && !"music".equals(newMode)) newMode = "music";
            if ("text".equals(newMode) && displayText(freeText, 80).isEmpty()) newMode = "music";
            changed = !newMode.equals(mode);
            mode = newMode;
            contentKey = null;
            if (announce) show(modeLabels()[modeIndex(newMode)], now, LABEL_S);
            else noticeText = null;
        }
        ModeListener l = onModeChange;
        if (changed && l != null) l.changed(newMode);
    }

    String stepMode(int direction, double now) {
        String next;
        synchronized (this) {
            List<String> modes = availableModes();
            int index = modes.indexOf(mode);
            if (index < 0) index = direction > 0 ? -1 : 0;
            next = modes.get(((index + direction) % modes.size() + modes.size()) % modes.size());
        }
        setMode(next, now, true);
        return next;
    }

    synchronized void setEffect(String e) {
        effect = "bounce".equals(e) || "type".equals(e) ? e : "scroll";
        contentKey = null;
    }

    synchronized void setFreeText(String text) {
        freeText = text == null ? "" : text;
        if ("text".equals(mode) && displayText(freeText, 80).isEmpty()) mode = "music";
        contentKey = null;
    }

    // -------------------------------------------------------- notices

    void notify(String text, double now, double seconds) {
        if (noticesEnabled) show(text, now, seconds);
    }

    synchronized void notifyPages(String[] pages, double now) {
        List<String> clean = new ArrayList<>();
        for (String p : pages) {
            String c = displayText(p, 80);
            if (!c.isEmpty()) clean.add(c);
        }
        if (clean.isEmpty()) return;
        clean.set(0, clean.get(0).toUpperCase(Locale.ROOT));
        noticePages = clean.toArray(new String[0]);
        noticeText = noticePages[0];
        noticeStarted = now;
        noticeUntil = now + notificationDuration(noticePages, width);
    }

    private synchronized void show(String text, double now, double seconds) {
        String clean = displayText(text, 80).toUpperCase(Locale.ROOT);
        if (clean.isEmpty()) return;
        noticeText = clean;
        noticePages = null;
        noticeStarted = now;
        noticeUntil = now + seconds;
    }

    /** PLAY / PAUSA when the player changes state. */
    void observeMedia(Media media, double now) {
        String previous;
        synchronized (this) {
            previous = lastStatus;
            lastStatus = media.status;
        }
        if (previous == null || previous.equals(media.status)) return;
        if ("paused".equals(media.status)) notify(L.t("PAUSA", "PAUSE"), now, 1.6);
        else if ("playing".equals(media.status) && ("paused".equals(previous) || "stopped".equals(previous))) {
            notify("PLAY", now, 1.2);
        }
    }

    // --------------------------------------------------------- window

    private String[] content(Media media, double now, boolean[] live, String[] key) {
        String m = mode;
        if ("auto".equals(m)) {
            List<String> names = new ArrayList<>();
            List<Double> durations = new ArrayList<>();
            if (!media.title.isEmpty() || !media.artist.isEmpty()) {
                names.add("music");
                durations.add(Math.max(autoSeconds, pagesDuration(
                    new String[] {displayText(media.title, 80), displayText(media.artist, 80)}, width, effect)));
            }
            for (String n : new String[] {"clock", "system", "net"}) {
                names.add(n);
                durations.add(Math.max(2.0, autoSeconds));
            }
            double total = 0;
            for (double d : durations) total += d;
            double t = now % total;
            m = names.get(names.size() - 1);
            for (int i = 0; i < names.size(); i++) {
                if (t < durations.get(i)) {
                    m = names.get(i);
                    break;
                }
                t -= durations.get(i);
            }
        }
        if ("music".equals(m)) {
            String title = displayText(media.title, 80);
            String artist = displayText(media.artist, 80);
            if (!title.isEmpty() || !artist.isEmpty()) {
                key[0] = "music:" + title + "|" + artist;
                return new String[] {title, artist};
            }
            m = "clock";
        }
        live[0] = true;
        if ("clock".equals(m)) {
            key[0] = "clock";
            return new String[] {new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date())};
        }
        if ("system".equals(m)) {
            key[0] = "system";
            int ram = stats.memoryPercent();
            int bat = stats.batteryPercent();
            if (width >= 16) {
                return new String[] {bat >= 0 ? String.format(Locale.US, "RAM %2d%% BAT %2d%%", ram, bat)
                    : String.format(Locale.US, "RAM %3d%%", ram)};
            }
            boolean second = bat >= 0 && ((int) (now / PAGE_S)) % 2 == 1;
            return new String[] {second ? String.format(Locale.US, "BAT %3d%%", bat) : String.format(Locale.US, "RAM %3d%%", ram)};
        }
        if ("net".equals(m)) {
            key[0] = "net";
            String down = formatRate(stats.downBytesPerS());
            String up = formatRate(stats.upBytesPerS());
            if (width >= 16) return new String[] {"DL " + down + " UP " + up};
            boolean showUp = ((int) (now / PAGE_S)) % 2 == 1;
            return new String[] {String.format(Locale.US, showUp ? "UP %5s" : "DL %5s", showUp ? up : down)};
        }
        live[0] = false;
        if ("text".equals(m)) {
            String text = displayText(freeText, 80);
            if (!text.isEmpty()) {
                key[0] = "text:" + text;
                return new String[] {text};
            }
        }
        key[0] = "idle";
        return new String[] {"PC LINK"};
    }

    /** The window of characters the stereo should show right now. */
    synchronized String window(double now, Media media, int requestedWidth) {
        width = Math.max(1, Math.min(MAX_TEXT_CHARS, requestedWidth));
        if (noticeText != null) {
            if (now < noticeUntil) {
                if (noticePages != null) return notificationWindow(noticePages, width, now - noticeStarted);
                return fit(noticeText, width);
            }
            noticeText = null;
            noticePages = null;
            contentKey = null;
        }
        boolean[] live = {false};
        String[] key = {""};
        String[] pages = content(media, now, live, key);
        if (!key[0].equals(contentKey)) {
            contentKey = key[0];
            contentStarted = now;
        }
        if (live[0]) return fit(pages[0], width);
        return pagesWindow(pages, width, now - contentStarted, effect);
    }
}
