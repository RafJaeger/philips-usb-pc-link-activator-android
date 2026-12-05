package com.rafjaeger.philipspclink;

import android.os.SystemClock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * The PhilipsRemote (MusicMatch) PC Link protocol, ported from the Windows app
 * (pc_link_protocol.py): answers the stereo's "80 xx" requests and tells it to
 * fetch the display text again ("02 A1 02") whenever the shown window changes.
 */
final class PcLinkSession {
    static final int OK = 0x82;
    static final int FAIL = 0x81;
    static final long MIN_EVENT_MS = 300;   // a FWM589 follows ~3 changes per second
    private static final int EVENT_CHANGES = 0xA1;
    private static final int EVENT_PLAYER_STATE = 0xA2;

    /** What the Android side provides. */
    interface Host {
        Media media();
        void mediaKey(String action);
        void volumeStep(int direction);
        void toggleMute();
        void setVolumePercent(int percent);
        int[] volumeState(); // {percent, muted 0/1} or null
    }

    /** Display options that can change at any time from the screen. */
    interface Options {
        boolean showTitle();
        int width();
    }

    private final UsbLink usb;
    private final Host host;
    private final DisplayComposer composer;
    private final Options options;
    private final UsbLink.Log log;

    volatile boolean unitActive;
    volatile boolean eventsEnabled = true;
    volatile boolean refreshPending;
    private String lastWindow;
    private long lastEventAt;
    private Integer lastPlayerState;
    private int playerStateSent;
    private int failures;
    private long pausedUntil;
    private String lastLine;
    private final boolean[] seen = new boolean[256];

    PcLinkSession(UsbLink usb, Host host, DisplayComposer composer, Options options, UsbLink.Log log) {
        this.usb = usb;
        this.host = host;
        this.composer = composer;
        this.options = options;
        this.log = log;
    }

    static double now() {
        return SystemClock.uptimeMillis() / 1000.0;
    }

    // ------------------------------------------------------------- text

    /** [n+2, command, 82, text]; one trailing space because the FWM589 never
     *  shows the last byte of the text; at most 16 characters (more freezes it). */
    static byte[] textFrame(int command, String value, boolean exact) {
        String text = exact ? (value == null ? "" : value) : DisplayComposer.displayText(value, DisplayComposer.MAX_TEXT_CHARS);
        if (text.length() > DisplayComposer.MAX_TEXT_CHARS) text = text.substring(0, DisplayComposer.MAX_TEXT_CHARS);
        if (text.isEmpty() || (!exact && text.trim().isEmpty())) return new byte[] {0x02, (byte) command, (byte) FAIL};
        if (!text.endsWith(" ")) text = text.substring(0, Math.min(text.length(), DisplayComposer.MAX_TEXT_CHARS - 1)) + " ";
        byte[] ascii = text.getBytes(StandardCharsets.US_ASCII);
        byte[] frame = new byte[ascii.length + 3];
        frame[0] = (byte) (ascii.length + 2);
        frame[1] = (byte) command;
        frame[2] = (byte) OK;
        System.arraycopy(ascii, 0, frame, 3, ascii.length);
        return frame;
    }

    static int bcd(long value) {
        int v = (int) Math.max(0, Math.min(99, value));
        return ((v / 10) << 4) | (v % 10);
    }

    /** The window the stereo should show right now (also mirrored on screen). */
    String currentDisplay(Media media) {
        if (!options.showTitle()) return DisplayComposer.fit("PC LINK", options.width());
        return composer.window(now(), media, options.width());
    }

    // ------------------------------------------------------ PC -> radio

    private void noteFailure(IOException e) {
        failures++;
        if (failures >= 3) {
            failures = 0;
            pausedUntil = SystemClock.uptimeMillis() + 30000;
            log.line(L.t("O radio nao confirmou respostas (", "The stereo did not confirm replies (") + e.getMessage() + L.t("); pausado por 30 s.", "); paused for 30 s."));
        } else {
            log.line(L.t("Falha ao responder ao radio: ", "Failed to answer the stereo: ") + e.getMessage());
        }
    }

    private boolean paused() {
        return SystemClock.uptimeMillis() < pausedUntil;
    }

    private void event(int code, int value, String detail) {
        try {
            usb.sendFrame(new byte[] {0x02, (byte) code, (byte) value}, true);
            failures = 0;
            if (detail != null) log.line(detail);
        } catch (IOException e) {
            noteFailure(e);
        }
    }

    /** Called every ~100 ms. */
    void poll() {
        if (!unitActive || !eventsEnabled || paused()) return;
        Media media = host.media();
        double now = now();
        composer.observeMedia(media, now);
        int state = playerState(media.status);
        if (lastPlayerState == null) {
            lastPlayerState = state;
        } else if (state != lastPlayerState) {
            lastPlayerState = state;
            playerStateSent = state;
            event(EVENT_PLAYER_STATE, state, null);
        }
        String line = DisplayComposer.displayText(media.title, 80);
        if (!media.artist.isEmpty()) line = line.isEmpty() ? DisplayComposer.displayText(media.artist, 80)
            : line + " - " + DisplayComposer.displayText(media.artist, 80);
        if (!line.equals(lastLine)) {
            if (lastLine != null && !line.isEmpty()) log.line(L.t("Musica no visor: ", "Song on the display: ") + line);
            lastLine = line;
        }
        String window = currentDisplay(media);
        long nowMs = SystemClock.uptimeMillis();
        boolean refresh = refreshPending;
        refreshPending = false;
        boolean changed = !window.equals(lastWindow);
        if (refresh || (changed && nowMs - lastEventAt >= MIN_EVENT_MS)) {
            lastWindow = window;
            lastEventAt = nowMs;
            event(EVENT_CHANGES, 0x02, refresh ? L.t("Visor atualizado.", "Display updated.") : null);
        }
    }

    private static int playerState(String status) {
        switch (status) {
            case "playing": return 0x01;
            case "paused": return 0x04;
            default: return 0x00;
        }
    }

    // ------------------------------------------------------ radio -> PC

    static boolean isPcLinkRequest(byte[] report) {
        return report.length >= 2 && (report[0] & 0xFF) == 0x80 && (report[1] & 0xFF) != 0x80
            && !SoundAgent.isSoundAgentRequest(report);
    }

    private byte[] params(int command, int length) throws IOException {
        byte[] buffer = usb.readHidMailbox(length);
        int first = buffer[0] & 0xFF;
        return first == 0 || first == command ? buffer : null;
    }

    /** Handles one "80 xx" request; returns a log line (or null for routine ones). */
    String handleRequest(byte[] report) {
        int command = report[1] & 0xFF;
        unitActive = true;
        if (!seen[command]) {
            seen[command] = true;
            log.line(String.format(Locale.US, L.t("Radio pediu 0x%02X pela primeira vez.", "Stereo asked for 0x%02X for the first time."), command));
        }
        if (paused()) return null;
        try {
            Object[] result = dispatch(command);
            String detail = (String) result[0];
            byte[] packet = (byte[]) result[1];
            boolean strict = (Boolean) result[2];
            if (packet == null) return detail.isEmpty() ? null : String.format("Radio: %s", detail);
            usb.sendFrame(packet, strict);
            failures = 0;
            return null;
        } catch (IOException e) {
            noteFailure(e);
            return null;
        }
    }

    private static Object[] r(String detail, byte[] packet) {
        return new Object[] {detail, packet, Boolean.TRUE};
    }

    private Object[] dispatch(int command) throws IOException {
        switch (command) {
            case 0x01: host.mediaKey("play"); return r("play", null);
            case 0x02: host.mediaKey("stop"); return r("stop", null);
            case 0x03: host.mediaKey("next"); return r(L.t("proxima", "next"), null);
            case 0x04: host.mediaKey("previous"); return r(L.t("anterior", "previous"), null);
            case 0x0A: host.mediaKey("pause"); return r(L.t("pausa", "pause"), null);
            case 0x12: host.mediaKey("fast_forward"); return r(L.t("avancar", "fast forward"), null);
            case 0x13: host.mediaKey("rewind"); return r(L.t("voltar", "rewind"), null);
            case 0x05: host.toggleMute(); return r(L.t("mudo", "mute"), null);
            case 0x06: host.volumeStep(1); return r("volume +", null);
            case 0x07: host.volumeStep(-1); return r("volume -", null);
            case 0x08: {
                byte[] p = params(command, 3);
                if (p == null || (p[1] & 0xFF) == 0x01) return r("", null);
                int percent = Math.round((p[2] & 0xFF) * 100f / 255f);
                host.setVolumePercent(percent);
                return r(L.t("volume em ", "volume at ") + percent + "%", null);
            }
            case 0x22: {
                byte[] p = params(command, 2);
                if (p == null) return r("", null);
                usb.write(0xA4F3, new byte[] {(byte) ((p[1] & 0xFF) > 0 ? 1 : 0)});
                return r("", null);
            }
            case 0x23: {
                byte[] p = params(command, 2);
                eventsEnabled = p == null || (p[1] & 0x01) != 0;
                return r("", null);
            }
            case 0x49: return r("", null);
            case 0x14: case 0x15: {
                String mode = composer.stepMode(command == 0x14 ? 1 : -1, now());
                refreshPending = true;
                return r(L.t("visor no modo ", "display mode ") + DisplayComposer.modeNames()[DisplayComposer.modeIndex(mode)], null);
            }
            case 0x18: case 0x19: case 0x1A: case 0x1C: case 0x43: case 0x44: case 0x45: case 0x46:
                return r("", new byte[] {0x02, (byte) command, (byte) FAIL});
            case 0x48: return r("", new byte[] {0x03, 0x48, (byte) FAIL, 0x00});
            case 0x40: case 0x52: {
                String window = currentDisplay(host.media());
                return r("", textFrame(command, window, true));
            }
            case 0x41: return r("", textFrame(0x41, options.showTitle() ? host.media().artist : "", false));
            case 0x42: return r("", textFrame(0x42, options.showTitle() ? host.media().album : "", false));
            case 0x47: {
                Media m = host.media();
                if (m.positionS < 0 || "none".equals(m.status)) return r("", new byte[] {0x02, 0x47, (byte) FAIL});
                long t = m.positionS;
                return r("", new byte[] {0x05, 0x47, (byte) OK, (byte) bcd(t / 3600), (byte) bcd(t / 60 % 60), (byte) bcd(t % 60)});
            }
            case 0x4A: return r("", new byte[] {0x02, 0x4A, (byte) OK});
            case 0x4B: return r("", new byte[] {0x02, 0x4B, (byte) 0x83});
            case 0x4C: {
                int[] v = host.volumeState();
                if (v == null) return r("", new byte[] {0x02, 0x4C, (byte) FAIL});
                int level = v[1] != 0 ? 0 : Math.round(Math.max(0, Math.min(100, v[0])) * 255f / 100f);
                return r("", new byte[] {0x04, 0x4C, (byte) OK, 0x00, (byte) level});
            }
            case 0x4D: return r("", new byte[] {0x06, 0x4D, (byte) OK, 0x08, 0x00, 0x01, 0x19});
            case 0x4E: return r("", textFrame(0x4E, "Android", false));
            case 0x4F: {
                byte[] v;
                try {
                    v = usb.read(0x1C4B, 4);
                } catch (IOException e) {
                    return r("", new byte[] {0x02, 0x4F, (byte) FAIL});
                }
                return r("", new byte[] {0x06, 0x4F, (byte) OK, v[0], v[1], v[2], v[3]});
            }
            case 0x50: {
                byte[] reply = new byte[0x28];
                reply[0] = 0x29;
                reply[1] = 0x50;
                reply[2] = (byte) OK;
                byte[] text = "random-data".getBytes(StandardCharsets.US_ASCII);
                System.arraycopy(text, 0, reply, 3, text.length);
                return new Object[] {"", reply, Boolean.FALSE};
            }
            case 0x51: {
                byte[] p = params(command, 2);
                if (p == null) return r("", null);
                int index = p[1] & 0xFF;
                int value = index == EVENT_PLAYER_STATE ? playerState(host.media().status) : 0;
                return r("", new byte[] {0x02, (byte) index, (byte) value});
            }
            default:
                return r(String.format(Locale.US, L.t("pedido 0x%02X sem resposta (igual ao original)", "request 0x%02X left unanswered (like the original)"), command), null);
        }
    }
}
