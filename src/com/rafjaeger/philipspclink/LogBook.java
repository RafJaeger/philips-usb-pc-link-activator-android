package com.rafjaeger.philipspclink;

import android.content.Context;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Shared state and log between the service and the screen; also kept in a file. */
final class LogBook {
    interface Listener {
        void changed();
    }

    private static final List<String> LINES = new ArrayList<>();
    private static File file;
    private static final List<Listener> LISTENERS = new ArrayList<>();

    // Live status shown on the screen.
    static volatile boolean radioConnected;
    static volatile boolean pcLinkActive;
    static volatile String radioName = "";
    static volatile String radioText = "Ligue o radio pelo cabo USB (OTG) e coloque em PC LINK.";
    static volatile boolean soundOutput;
    static volatile String soundText = "Saida de som: verificando...";
    static volatile String display = "        ";
    static volatile String nowPlaying = "";
    static volatile boolean playing;
    static volatile boolean needsMediaAccess;

    private LogBook() {
    }

    static synchronized void init(Context context) {
        if (file != null) return;
        File dir = context.getExternalFilesDir(null);
        file = new File(dir != null ? dir : context.getFilesDir(), "philips-pclink-log.txt");
        if (file.length() > 512 * 1024) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    static String path() {
        return file == null ? "" : file.getAbsolutePath();
    }

    static void line(String text) {
        String line = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + "  " + text;
        synchronized (LogBook.class) {
            LINES.add(line);
            if (LINES.size() > 400) LINES.remove(0);
            if (file != null) {
                try (FileWriter w = new FileWriter(file, true)) {
                    w.write(line + "\n");
                } catch (Exception ignored) {
                }
            }
        }
        changed();
    }

    static synchronized String text() {
        StringBuilder sb = new StringBuilder();
        for (String l : LINES) sb.append(l).append('\n');
        return sb.toString();
    }

    static void changed() {
        List<Listener> copy;
        synchronized (LogBook.class) {
            copy = new ArrayList<>(LISTENERS);
        }
        for (Listener l : copy) l.changed();
    }

    static synchronized void addListener(Listener l) {
        if (!LISTENERS.contains(l)) LISTENERS.add(l);
    }

    static synchronized void removeListener(Listener l) {
        LISTENERS.remove(l);
    }
}
