package com.rafjaeger.philipspclink;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;

import java.util.Locale;

/**
 * Keeps PC Link running while other apps (YouTube, Spotify...) are in front:
 * activates the stereo (FWM/FWC or MCM, 0471:0111 or 0471:0110), answers its
 * requests, keeps its display up to date and turns its buttons into media keys.
 * Stops by itself when the stereo is unplugged.
 */
public class PcLinkService extends Service implements SharedPreferences.OnSharedPreferenceChangeListener {
    static final String ACTION_STOP = "com.rafjaeger.philipspclink.STOP";
    /** A drop this soon after the Philips block was written is a restart. */
    private static final long RESTART_WINDOW_MS = 12000;
    private static final String CHANNEL = "pclink";
    private static final int NOTIFICATION_ID = 1;
    static volatile boolean running;

    private volatile boolean active;
    private AppSettings settings;
    private AndroidHost host;
    private DisplayComposer composer;
    private final Equalizer10 equalizer = new Equalizer10();
    private UsbLink link;
    private Thread worker;
    private int lastBits;

    static void start(Context context) {
        Intent intent = new Intent(context, PcLinkService.class);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
        else context.startService(intent);
    }

    static void stop(Context context) {
        context.startService(new Intent(context, PcLinkService.class).setAction(ACTION_STOP));
    }

    // ------------------------------------------------------------ lifecycle

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                UsbDevice d = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if (d != null && Profiles.find(d.getVendorId(), d.getProductId()) != null) {
                    LogBook.line(L.t("Radio desconectado.", "Stereo disconnected."));
                    checkRestart();
                    stopSelf();
                }
            } else if ("android.media.VOLUME_CHANGED_ACTION".equals(action)) {
                if (intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) == 3) showVolume();
            } else if ("android.media.STREAM_MUTE_CHANGED_ACTION".equals(action)) {
                showVolume();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        L.init(this);
        LogBook.resetTexts();
        LogBook.init(this);
        settings = new AppSettings(this);
        host = new AndroidHost(this);
        composer = new DisplayComposer(host);
        applyDisplaySettings();
        composer.onModeChange = mode -> settings.setDisplayMode(mode);
        settings.prefs().registerOnSharedPreferenceChangeListener(this);
        IntentFilter filter = new IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED);
        filter.addAction("android.media.VOLUME_CHANGED_ACTION");
        filter.addAction("android.media.STREAM_MUTE_CHANGED_ACTION");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        else registerReceiver(receiver, filter);
        MediaListener.sink = (app, title, body) -> {
            if (!settings.notifications()) return;
            String[] pages = settings.notificationBody() && !body.isEmpty()
                ? new String[] {app, title, body} : new String[] {app, title};
            composer.notifyPages(pages, PcLinkSession.now());
            LogBook.line(L.t("Notificacao no visor: ", "Notification on the display: ") + app);
        };
        applyEqualizer();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        goForeground();
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!active) {
            active = true;
            running = true;
            worker = new Thread(this::run, "pclink");
            worker.start();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        active = false;
        running = false;
        MediaListener.sink = null;
        settings.prefs().unregisterOnSharedPreferenceChangeListener(this);
        try {
            unregisterReceiver(receiver);
        } catch (Exception ignored) {
        }
        equalizer.release();
        if (link != null) link.close();
        LogBook.radioConnected = false;
        LogBook.pcLinkActive = false;
        LogBook.radioText = LogBook.plugHint();
        LogBook.display = "        ";
        LogBook.changed();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void goForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "PC Link", NotificationManager.IMPORTANCE_LOW));
            builder = new Notification.Builder(this, CHANNEL);
        } else {
            builder = new Notification.Builder(this);
        }
        int piFlags = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        Notification n = builder
            .setContentTitle(L.t("Radio Philips conectado", "Philips stereo connected"))
            .setContentText(L.t("PC Link ativo: musica no visor e botoes do radio", "PC Link on: song on the display and stereo buttons"))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), piFlags))
            .setOngoing(true)
            .build();
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            else startForeground(NOTIFICATION_ID, n);
        } catch (Exception e) {
            LogBook.line(L.t("Aviso: nao foi possivel ficar em segundo plano (", "Warning: could not stay in the background (") + e.getMessage() + ").");
        }
    }

    // ------------------------------------------------------------- settings

    private void applyDisplaySettings() {
        composer.setEffect(settings.effect());
        composer.setFreeText(settings.freeText());
        composer.noticesEnabled = settings.notices();
        if (!settings.displayMode().equals(composer.mode())) composer.setMode(settings.displayMode(), PcLinkSession.now(), false);
    }

    private void applyEqualizer() {
        boolean on = settings.eqEnabled();
        if (!on && !equalizer.available()) return;
        if (equalizer.apply(on, settings.eqGains(), settings.vbass())) {
            if (!on) equalizer.release();
        } else if (on) {
            LogBook.line(L.t("Equalizador indisponivel neste aparelho: ", "Equalizer not available on this device: ") + equalizer.error());
        }
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        if (key == null) return;
        if (key.startsWith("eq_")) {
            applyEqualizer();
        } else if ("display_mode".equals(key)) {
            if (!settings.displayMode().equals(composer.mode())) composer.setMode(settings.displayMode(), PcLinkSession.now(), true);
        } else {
            applyDisplaySettings();
        }
    }

    private void showVolume() {
        int[] v = host.volumeState();
        if (v == null) return;
        composer.notify(v[1] != 0 ? L.t("MUDO", "MUTE") : String.format(Locale.US, "VOL %3d%%", v[0]), PcLinkSession.now(), 1.8);
    }

    // ----------------------------------------------------------------- work

    private void run() {
        try {
            UsbManager usb = (UsbManager) getSystemService(Context.USB_SERVICE);
            UsbDevice device = null;
            Profiles.Profile profile = null;
            for (UsbDevice d : usb.getDeviceList().values()) {
                profile = Profiles.find(d.getVendorId(), d.getProductId());
                if (profile != null) {
                    device = d;
                    break;
                }
            }
            if (device == null || !usb.hasPermission(device)) {
                LogBook.radioText = device == null ? L.t("Radio Philips nao encontrado.", "Philips stereo not found.") : L.t("Falta permitir o acesso USB ao radio.", "USB access to the stereo is not allowed yet.");
                LogBook.changed();
                stopSelf();
                return;
            }
            UsbDeviceConnection connection = usb.openDevice(device);
            if (connection == null) {
                LogBook.radioText = L.t("Nao foi possivel abrir a conexao USB com o radio.", "Could not open the USB connection to the stereo.");
                LogBook.changed();
                stopSelf();
                return;
            }
            link = new UsbLink(device, connection, profile);
            LogBook.radioConnected = true;
            LogBook.radioName = profile.name + " (" + profile.label() + ")";
            LogBook.line(L.t("Radio encontrado: ", "Stereo found: ") + link.describe());
            host.checkOutput();

            UsbLink.Log log = LogBook::line;
            boolean mcm = "MCM".equals(settings.family());
            boolean safe = settings.safeMode();
            link.safeMode = safe;
            link.onRiskyWrite = () -> settings.setRiskyWriteAt(System.currentTimeMillis());
            if (safe) {
                // Any restart right after even the simple activation counts.
                settings.setRiskyWriteAt(System.currentTimeMillis());
                LogBook.line(L.t("Modo seguro: so a ativacao simples, sem gravar codigo no chip (o radio reiniciou antes). Para sair, troque o tipo de aparelho.",
                    "Safe mode: simple activation only, no code written to the chip (the stereo restarted before). To leave it, change the stereo type."));
                link.activateFwm(log);
            } else if (mcm) {
                link.activateMcm(log);
            } else {
                link.activateFwm(log);
                link.ensureMailbox(log);
            }
            boolean reports = link.claimControl(log);
            PcLinkSession session = new PcLinkSession(link, host, composer, new PcLinkSession.Options() {
                @Override
                public boolean showTitle() {
                    return settings.showTitle();
                }

                @Override
                public int width() {
                    return settings.width();
                }
            }, log);
            session.unitActive = true;
            session.refreshPending = true;
            LogBook.pcLinkActive = true;
            LogBook.radioText = L.t("Conectado e ativo (", "Connected and active (") + (mcm ? "MCM" : "FWM/FWC") + ").";
            LogBook.changed();
            SoundAgent soundAgent = mcm && !safe ? new SoundAgent() : null;

            Thread reader = new Thread(() -> readLoop(session, soundAgent), "pclink-reader");
            reader.start();
            long lastCheck = 0;
            while (active) {
                session.poll();
                Media media = host.media();
                String shown = session.currentDisplay(media).toUpperCase(Locale.ROOT);
                String playing = media.title.isEmpty() ? "" : media.title + (media.artist.isEmpty() ? "" : " - " + media.artist);
                if (!shown.equals(LogBook.display) || !playing.equals(LogBook.nowPlaying)
                    || LogBook.playing != "playing".equals(media.status)) {
                    LogBook.display = shown;
                    LogBook.nowPlaying = playing;
                    LogBook.playing = "playing".equals(media.status);
                    LogBook.changed();
                }
                if (SystemClock.uptimeMillis() - lastCheck > 10000) {
                    lastCheck = SystemClock.uptimeMillis();
                    host.checkOutput();
                }
                SystemClock.sleep(100);
            }
        } catch (Exception e) {
            LogBook.line(L.t("Falha no PC Link: ", "PC Link failure: ") + e.getMessage());
            LogBook.pcLinkActive = false;
            LogBook.radioText = L.t("Falha ao ativar o PC Link: ", "Could not activate PC Link: ") + e.getMessage();
            LogBook.changed();
            stopSelf();
        }
    }

    /** Stereo unplugged: right after the Philips block was written, it restarted. */
    private void checkRestart() {
        long at = settings.riskyWriteAt();
        settings.setRiskyWriteAt(0L);
        if (at <= 0 || System.currentTimeMillis() - at > RESTART_WINDOW_MS) return;
        if (!settings.safeMode()) {
            settings.setSafeMode(true);
            LogBook.line(L.t("O radio reiniciou logo depois de receber o codigo do driver Philips. Para nao ficar reiniciando, o app passa a usar o modo seguro (so a ativacao simples).",
                "The stereo restarted right after receiving the Philips driver code. So it does not keep restarting, the app now uses safe mode (simple activation only)."));
        } else {
            settings.setRestartPaused(true);
            LogBook.line(L.t("O radio reiniciou de novo. A ativacao automatica foi pausada; toque em Conectar para tentar.",
                "The stereo restarted again. Automatic activation is paused; press Connect to try."));
        }
    }

    private void readLoop(PcLinkSession session, SoundAgent soundAgent) {
        while (active) {
            byte[] report = link.readReport(200);
            if (report == null) continue;
            try {
                if (soundAgent != null && SoundAgent.isSoundAgentRequest(report)) {
                    LogBook.line(soundAgent.handle(link, report));
                } else if (PcLinkSession.isPcLinkRequest(report)) {
                    String message = session.handleRequest(report);
                    if (message != null) LogBook.line(message);
                } else if ((report[0] & 0xFF) != 0x80) {
                    buttons(report[0] & 0x7F, (report[0] & 0x80) != 0);
                }
            } catch (Exception e) {
                LogBook.line("Falha ao responder " + UsbLink.toHex(report, report.length) + ": " + e.getMessage());
            }
        }
    }

    /** Plain HID media buttons (bits 0-6), on their rising edge. */
    private void buttons(int bits, boolean unknown) {
        if (unknown || !settings.buttonsEnabled()) {
            lastBits = 0;
            return;
        }
        int pressed = bits & ~lastBits;
        lastBits = bits;
        if ((pressed & 0x01) != 0) host.mediaKey("play_pause");
        if ((pressed & 0x02) != 0) host.mediaKey("stop");
        if ((pressed & 0x04) != 0) host.mediaKey("next");
        if ((pressed & 0x08) != 0) host.mediaKey("previous");
        if ((pressed & 0x10) != 0) host.toggleMute();
        if ((pressed & 0x20) != 0) host.volumeStep(1);
        if ((pressed & 0x40) != 0) host.volumeStep(-1);
    }
}
