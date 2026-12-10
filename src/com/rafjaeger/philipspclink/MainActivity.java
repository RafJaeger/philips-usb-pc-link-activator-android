package com.rafjaeger.philipspclink;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

/** The app screen: same pages as the Windows app, for touch and TV remotes. */
public class MainActivity extends Activity implements LogBook.Listener {
    private static final String ACTION_PERMISSION = "com.rafjaeger.philipspclink.USB_PERMISSION";
    private static String[] pages() {
        return L.pick(new String[] {"Inicio", "Visor", "Som", "Ajustes", "Sobre"},
            new String[] {"Home", "Display", "Sound", "Settings", "About"},
            new String[] {"Inicio", "Pantalla", "Sonido", "Ajustes", "Acerca de"});
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private AppSettings settings;
    private Ui look;
    private AndroidHost host;
    private UsbManager usbManager;
    private LcdView lcd;
    private TextView nowPlaying;
    private TextView statusLine;
    private View statusLed;
    private FrameLayout content;
    private final Button[] nav = new Button[5];
    private int page;
    private boolean permissionAsked;
    // Home page live texts
    private TextView radioStep, linkStep, soundStep, musicStep;
    private Button accessButton;
    private TextView logView;
    private int shownLogLength = -1;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refresh();
            ui.postDelayed(this, 250);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LogBook.init(this);
        L.init(this);
        LogBook.resetTexts();
        settings = new AppSettings(this);
        look = new Ui(this, settings);
        host = new AndroidHost(this);
        usbManager = (UsbManager) getSystemService(Context.USB_SERVICE);
        page = state != null ? state.getInt("page", 0) : 0;
        build();
        IntentFilter filter = new IntentFilter(ACTION_PERMISSION);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(permissionReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            requestPermissions(new String[] {"android.permission.POST_NOTIFICATIONS"}, 1);
        } else {
            registerReceiver(permissionReceiver, filter);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("page", page);
    }

    @Override
    protected void onResume() {
        super.onResume();
        LogBook.addListener(this);
        new Thread(host::checkOutput).start();
        if (settings.autoActivate()) connect(false);
        ui.post(ticker);
    }

    @Override
    protected void onPause() {
        LogBook.removeListener(this);
        ui.removeCallbacks(ticker);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(permissionReceiver);
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction())) {
            LogBook.line(L.t("Radio conectado.", "Stereo connected."));
            permissionAsked = false;
            connect(true);
        }
    }

    @Override
    public void changed() {
        ui.post(this::refresh);
    }

    // ------------------------------------------------------------------ USB

    private UsbDevice philips() {
        for (UsbDevice d : usbManager.getDeviceList().values()) {
            if (Profiles.find(d.getVendorId(), d.getProductId()) != null) return d;
        }
        return null;
    }

    private void connect(boolean userAsked) {
        if (userAsked) {
            settings.setRestartPaused(false);
        } else if (settings.restartPaused()) {
            LogBook.radioText = L.t("Ativacao automatica pausada: o radio reiniciou. Toque em Conectar para tentar.",
                "Automatic activation paused: the stereo restarted. Press Connect to try.");
            LogBook.changed();
            return;
        }
        UsbDevice d = philips();
        if (d == null) {
            LogBook.radioText = LogBook.plugHint();
            LogBook.changed();
            return;
        }
        if (!usbManager.hasPermission(d)) {
            if (permissionAsked && !userAsked) return;
            permissionAsked = true;
            LogBook.radioText = L.t("Radio encontrado: aceite o acesso USB na tela.", "Stereo found: accept the USB access on the screen.");
            LogBook.changed();
            Intent intent = new Intent(ACTION_PERMISSION).setPackage(getPackageName());
            int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
            usbManager.requestPermission(d, PendingIntent.getBroadcast(this, 0, intent, flags));
            return;
        }
        if (!PcLinkService.running) PcLinkService.start(this);
    }

    private final BroadcastReceiver permissionReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
            LogBook.line(granted ? L.t("Acesso USB permitido.", "USB access allowed.") : L.t("Acesso USB negado.", "USB access denied."));
            if (granted) {
                connect(false);
            } else {
                LogBook.radioText = L.t("O acesso USB foi negado. Toque em Conectar para tentar de novo.", "USB access was denied. Press Connect to try again.");
                LogBook.changed();
            }
        }
    };

    private void reconnect() {
        PcLinkService.stop(this);
        ui.postDelayed(() -> connect(true), 900);
    }

    // ------------------------------------------------------------------- UI

    private boolean wide() {
        return look.tv || getResources().getDisplayMetrics().widthPixels > getResources().getDisplayMetrics().heightPixels;
    }

    private void build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(look.background);
        int pad = look.dp(look.tv ? 28 : 12);
        root.setPadding(pad, pad, pad, pad);

        // Header: name and the status LED, like the front of a micro system.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackground(look.headerBackground());
        header.setPadding(look.dp(16), look.dp(10), look.dp(16), look.dp(10));
        TextView brand = look.label("PHILIPS", 20, look.text, true);
        brand.setLetterSpacing(0.25f);
        header.addView(brand);
        TextView model = look.label("   USB PC LINK", 14, look.muted, true);
        model.setLetterSpacing(0.12f);
        header.addView(model, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        statusLed = new View(this);
        header.addView(statusLed, new LinearLayout.LayoutParams(look.dp(12), look.dp(12)));
        statusLine = look.label("", 13, look.muted, true);
        statusLine.setPadding(look.dp(8), 0, 0, 0);
        header.addView(statusLine);
        root.addView(header, Ui.wide(0));

        // The stereo's display, mirrored.
        lcd = new LcdView(this);
        lcd.setColor(look.accent);
        lcd.setCells(settings.width());
        LinearLayout.LayoutParams lcdLp = Ui.wide(look.dp(10));
        root.addView(lcd, lcdLp);
        nowPlaying = look.label("", 14, look.muted, false);
        nowPlaying.setGravity(Gravity.CENTER_HORIZONTAL);
        nowPlaying.setSingleLine(true);
        nowPlaying.setPadding(0, look.dp(4), 0, look.dp(6));
        root.addView(nowPlaying, Ui.wide(0));

        // Navigation and pages.
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(wide() ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        LinearLayout navBox = new LinearLayout(this);
        navBox.setOrientation(wide() ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        String[] pageNames = pages();
        for (int i = 0; i < pageNames.length; i++) {
            final int index = i;
            Button b = look.button(pageNames[i], false, v -> showPage(index));
            nav[i] = b;
            LinearLayout.LayoutParams lp = wide()
                ? new LinearLayout.LayoutParams(look.dp(look.tv ? 210 : 170), ViewGroup.LayoutParams.WRAP_CONTENT)
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(look.dp(3), look.dp(3), look.dp(3), look.dp(3));
            navBox.addView(b, lp);
        }
        if (wide()) {
            body.addView(navBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            HorizontalScrollView navScroll = new HorizontalScrollView(this);
            navScroll.setHorizontalScrollBarEnabled(false);
            navScroll.addView(navBox);
            body.addView(navScroll, Ui.wide(0));
        }
        content = new FrameLayout(this);
        LinearLayout.LayoutParams contentLp = wide()
            ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        contentLp.setMargins(look.dp(8), look.dp(6), 0, 0);
        body.addView(content, contentLp);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        showPage(page);
        nav[page].requestFocus();
    }

    private void showPage(int index) {
        page = index;
        for (int i = 0; i < nav.length; i++) nav[i].setSelected(i == index);
        content.removeAllViews();
        radioStep = linkStep = soundStep = musicStep = null;
        accessButton = null;
        logView = null;
        shownLogLength = -1;
        LinearLayout pageBox = new LinearLayout(this);
        pageBox.setOrientation(LinearLayout.VERTICAL);
        switch (index) {
            case 0: buildHome(pageBox); break;
            case 1: buildDisplay(pageBox); break;
            case 2: buildSound(pageBox); break;
            case 3: buildSettings(pageBox); break;
            default: buildAbout(pageBox); break;
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(pageBox);
        content.addView(scroll);
        refresh();
    }

    private void add(LinearLayout parent, View child, int topDp) {
        parent.addView(child, Ui.wide(look.dp(topDp)));
    }

    private LinearLayout row(LinearLayout parent, int topDp) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        add(parent, r, topDp);
        return r;
    }

    private void inRow(LinearLayout row, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(look.dp(4), look.dp(4), look.dp(4), look.dp(4));
        row.addView(v, lp);
    }

    private TextView step(LinearLayout parent, String name) {
        LinearLayout box = look.section();
        box.addView(look.label(name, 15, look.muted, true));
        TextView value = look.label("", 17, look.text, true);
        box.addView(value);
        add(parent, box, 8);
        return value;
    }

    // ---------------------------------------------------------------- pages

    private void buildHome(LinearLayout p) {
        p.addView(look.title(L.t("Inicio", "Home")));
        radioStep = step(p, L.t("1. Radio", "1. Stereo"));
        linkStep = step(p, "2. PC Link");
        soundStep = step(p, L.t("3. Som pelo radio", "3. Sound through the stereo"));
        musicStep = step(p, L.t("4. Musica no visor", "4. Song on the display"));
        LinearLayout r = row(p, 10);
        inRow(r, look.button(L.t("Conectar agora", "Connect now"), true, v -> reconnect()));
        inRow(r, look.button(L.t("Testar som", "Test sound"), false, v -> new Thread(() -> {
            host.checkOutput();
            host.playTestTone();
        }).start()));
        LinearLayout r2 = row(p, 0);
        accessButton = look.button(L.t("Permitir mostrar a musica", "Allow showing the song"), false, v -> openMediaAccess());
        inRow(r2, accessButton);
        inRow(r2, look.button(L.t("Desligar PC Link", "Turn PC Link off"), false, v -> PcLinkService.stop(this)));
        p.addView(look.hint(L.t("Pode fechar o app: o PC Link continua funcionando enquanto o radio estiver ligado. Os dois botoes de playlist do radio trocam o que o visor mostra.", "You can close the app: PC Link keeps working while the stereo is plugged in. The stereo's two playlist buttons change what the display shows.")));
    }

    private void buildDisplay(LinearLayout p) {
        p.addView(look.title(L.t("Visor", "Display")));
        add(p, look.toggle(L.t("Mostrar a musica e os modos no visor", "Show the song and the modes on the display"), settings.showTitle(), on -> settings.setShowTitle(on == 1)), 4);

        LinearLayout modes = look.section();
        modes.addView(look.label(L.t("O que o visor mostra", "What the display shows"), 16, look.text, true));
        modes.addView(look.hint(L.t("Os dois botoes de playlist do radio tambem trocam o modo.", "The stereo's two playlist buttons also change the mode.")));
        modes.addView(look.choices(DisplayComposer.modeNames(), DisplayComposer.modeIndex(settings.displayMode()), 2,
            i -> settings.setDisplayMode(DisplayComposer.MODES[i])));
        add(p, modes, 10);

        LinearLayout effects = look.section();
        effects.addView(look.label(L.t("Efeito da musica", "Song effect"), 16, look.text, true));
        int effect = 0;
        for (int i = 0; i < DisplayComposer.EFFECTS.length; i++) if (DisplayComposer.EFFECTS[i].equals(settings.effect())) effect = i;
        effects.addView(look.choices(DisplayComposer.effectNames(), effect, 3, i -> settings.setEffect(DisplayComposer.EFFECTS[i])));
        add(p, effects, 10);

        LinearLayout text = look.section();
        text.addView(look.label(L.t("Texto livre", "Free text"), 16, look.text, true));
        text.addView(look.hint(L.t("Aparece no modo \"Texto livre\". Acentos sao trocados por letras simples.", "Shown in the \"Free text\" mode. Accented letters become plain letters.")));
        EditText field = new EditText(this);
        field.setText(settings.freeText());
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT);
        field.setTextColor(look.text);
        field.setHintTextColor(look.muted);
        field.setHint(L.t("Ex.: BOA NOITE", "E.g. GOOD NIGHT"));
        field.setTextSize(TypedValue.COMPLEX_UNIT_SP, look.sp(17));
        text.addView(field);
        LinearLayout tr = row(text, 4);
        inRow(tr, look.button(L.t("Salvar e mostrar", "Save and show"), true, v -> {
            settings.setFreeText(field.getText().toString());
            settings.setDisplayMode("text");
        }));
        add(p, text, 10);

        LinearLayout width = look.section();
        width.addView(look.label(L.t("Tamanho do visor", "Display size"), 16, look.text, true));
        width.addView(look.hint(L.t("FWM589 e a maioria dos modelos: 8 caracteres.", "FWM589 and most models: 8 characters.")));
        int[] sizes = {8, 12, 16};
        int sel = 0;
        for (int i = 0; i < sizes.length; i++) if (sizes[i] == settings.width()) sel = i;
        width.addView(look.choices(new String[] {"8", "12", "16"}, sel, 3, i -> {
            settings.setWidth(sizes[i]);
            lcd.setCells(sizes[i]);
        }));
        add(p, width, 10);

        LinearLayout notices = look.section();
        notices.addView(look.label(L.t("Avisos e notificacoes", "Notices and notifications"), 16, look.text, true));
        add(notices, look.toggle(L.t("Avisos no visor (VOL, MUDO, PLAY, PAUSA)", "Notices on the display (VOL, MUTE, PLAY, PAUSE)"), settings.notices(), on -> settings.setNotices(on == 1)), 4);
        add(notices, look.toggle(L.t("Notificacoes do celular/TV no visor", "Phone/TV notifications on the display"), settings.notifications(), on -> settings.setNotifications(on == 1)), 4);
        add(notices, look.toggle(L.t("Mostrar tambem o texto das mensagens", "Also show the message text"), settings.notificationBody(), on -> settings.setNotificationBody(on == 1)), 4);
        notices.addView(look.hint(L.t("As notificacoes usam a mesma permissao de \"mostrar a musica\".", "Notifications use the same permission as \"show the song\".")));
        add(p, notices, 10);
    }

    private void buildSound(LinearLayout p) {
        p.addView(look.title(L.t("Som", "Sound")));
        add(p, look.toggle(L.t("Equalizador (estilo Sound Agent)", "Equalizer (Sound Agent style)"), settings.eqEnabled(), on -> settings.setEqEnabled(on == 1)), 4);
        LinearLayout presets = look.section();
        presets.addView(look.label(L.t("Predefinicoes", "Presets"), 16, look.text, true));
        int sel = -1;
        for (int i = 0; i < Equalizer10.PRESET_NAMES.length; i++) if (Equalizer10.PRESET_NAMES[i].equals(settings.eqPreset())) sel = i;
        SeekBar[] bands = new SeekBar[Equalizer10.BANDS_HZ.length];
        TextView[] values = new TextView[bands.length];
        presets.addView(look.choices(Equalizer10.presetLabels(), sel, look.tv ? 7 : 4, i -> {
            float[] g = Equalizer10.PRESETS[i].clone();
            settings.setEqPreset(Equalizer10.PRESET_NAMES[i]);
            settings.setEqGains(g);
            for (int b = 0; b < bands.length; b++) bands[b].setProgress(Math.round((g[b] - Equalizer10.MIN_DB) * 2));
        }));
        add(p, presets, 10);

        LinearLayout eq = look.section();
        eq.addView(look.label(L.t("10 bandas (-12 a +12 dB)", "10 bands (-12 to +12 dB)"), 16, look.text, true));
        eq.addView(look.hint(look.tv ? L.t("Use as setas para cima/baixo para escolher a banda e esquerda/direita para ajustar.", "Use up/down to choose a band and left/right to adjust it.")
            : L.t("Arraste cada barra.", "Drag each bar.")));
        float[] gains = settings.eqGains();
        for (int i = 0; i < bands.length; i++) {
            final int band = i;
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = look.label(Equalizer10.BAND_LABELS[i] + " Hz", 14, look.muted, true);
            r.addView(name, new LinearLayout.LayoutParams(look.dp(look.tv ? 90 : 70), ViewGroup.LayoutParams.WRAP_CONTENT));
            SeekBar s = look.slider(48, Math.round((gains[i] - Equalizer10.MIN_DB) * 2));
            bands[i] = s;
            r.addView(s, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView value = look.label("", 14, look.text, true);
            values[i] = value;
            value.setGravity(Gravity.END);
            r.addView(value, new LinearLayout.LayoutParams(look.dp(70), ViewGroup.LayoutParams.WRAP_CONTENT));
            value.setText(db(gains[i]));
            s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                    float[] g = settings.eqGains();
                    g[band] = progress / 2f + Equalizer10.MIN_DB;
                    values[band].setText(db(g[band]));
                    if (fromUser) {
                        settings.setEqPreset("Personalizado");
                        settings.setEqGains(g);
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar bar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar bar) {
                }
            });
            add(eq, r, 2);
        }
        add(p, eq, 10);

        LinearLayout vb = look.section();
        vb.addView(look.label(L.t("VBass (reforco de graves)", "VBass (bass boost)"), 16, look.text, true));
        SeekBar vbass = look.slider(100, settings.vbass());
        TextView vbValue = look.label(settings.vbass() + "%", 14, look.text, true);
        vbass.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                vbValue.setText(progress + "%");
                if (fromUser) settings.setVbass(progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
        vb.addView(vbass);
        vb.addView(vbValue);
        add(p, vb, 10);
        p.addView(look.hint(L.t("O equalizador age no som do Android antes de ir para o radio. Algumas TV box nao permitem; nesse caso o registro (Ajustes > Registro) mostra o motivo.", "The equalizer works on Android's sound before it reaches the stereo. Some TV boxes do not allow it; then the log (Settings > Log) shows why.")));
    }

    private static String db(float v) {
        return String.format(Locale.US, "%+.1f dB", v);
    }

    private void buildSettings(LinearLayout p) {
        p.addView(look.title(L.t("Ajustes", "Settings")));
        LinearLayout language = look.section();
        language.addView(look.label("Idioma / Language", 16, look.text, true));
        int lang = 0;
        for (int i = 0; i < L.CODES.length; i++) if (L.CODES[i].equals(settings.language())) lang = i;
        language.addView(look.choices(L.names(), lang, 2, i -> {
            settings.setLanguage(L.CODES[i]);
            L.init(this);
            LogBook.radioText = LogBook.radioConnected ? LogBook.radioText : LogBook.plugHint();
            recreate();
        }));
        add(p, language, 4);
        LinearLayout family = look.section();
        family.addView(look.label(L.t("Tipo de aparelho", "Stereo type"), 16, look.text, true));
        family.addView(look.hint(L.t("FWM e FWC (inclusive FW-C577 0110): ativacao padrao. MCM: inicializacao do Sound Agent 2.", "FWM and FWC (including FW-C577 0110): standard activation. MCM: Sound Agent 2 start-up.")));
        family.addView(look.choices(new String[] {"FWM / FWC", "MCM"}, "MCM".equals(settings.family()) ? 1 : 0, 2, i -> {
            settings.setFamily(i == 1 ? "MCM" : "FWM");
            if (PcLinkService.running) reconnect();
        }));
        add(p, family, 4);

        LinearLayout behavior = look.section();
        behavior.addView(look.label(L.t("Funcionamento", "Behaviour"), 16, look.text, true));
        add(behavior, look.toggle(L.t("Ativar o PC Link sozinho ao ligar o radio", "Activate PC Link when the stereo is plugged in"), settings.autoActivate(), on -> settings.setAutoActivate(on == 1)), 4);
        add(behavior, look.toggle(L.t("Botoes do radio comandam o player", "Stereo buttons control the player"), settings.buttonsEnabled(), on -> settings.setButtonsEnabled(on == 1)), 4);
        LinearLayout br = row(behavior, 4);
        inRow(br, look.button(L.t("Permitir mostrar a musica", "Allow showing the song"), false, v -> openMediaAccess()));
        add(p, behavior, 10);

        LinearLayout colors = look.section();
        colors.addView(look.label(L.t("Cor do visor", "Display colour"), 16, look.text, true));
        colors.addView(look.choices(AppSettings.lcdColorNames(), settings.lcdColor(), look.tv ? 6 : 3, i -> {
            settings.setLcdColor(i);
            recreate();
        }));
        colors.addView(look.label(L.t("Tema", "Theme"), 16, look.text, true));
        colors.addView(look.choices(AppSettings.themeNames(), settings.theme(), 2, i -> {
            settings.setTheme(i);
            recreate();
        }));
        add(p, colors, 10);

        LinearLayout log = look.section();
        log.addView(look.label(L.t("Registro", "Log"), 16, look.text, true));
        log.addView(look.hint(L.t("Tudo o que o app fez. Arquivo: ", "Everything the app did. File: ") + LogBook.path()));
        logView = look.label("", 12, look.text, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setFocusable(true);
        log.addView(logView);
        add(p, log, 10);
    }

    private void buildAbout(LinearLayout p) {
        p.addView(look.title(L.t("Sobre", "About")));
        LinearLayout box = look.section();
        String version = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        box.addView(look.label(L.t("Philips USB PC Link para Android ", "Philips USB PC Link for Android ") + version, 17, look.text, true));
        box.addView(look.hint(L.t("Ativa o USB PC Link dos micro systems Philips (FWM, FWC e MCM) e mostra a musica no visor, como o app para Windows. Funciona em celular (cabo OTG), TV box e smart TV com USB.", "Activates the USB PC Link of Philips micro systems (FWM, FWC and MCM) and shows the song on the display, like the Windows app. Works on phones (OTG cable), TV boxes and smart TVs with USB.")));
        box.addView(look.label(L.t("Como usar", "How to use"), 16, look.text, true));
        box.addView(look.hint(L.t("1. Ligue o radio na USB e coloque em PC LINK.\n2. Aceite o acesso USB.\n3. Toque \"Permitir mostrar a musica\" e ative o Philips PC Link.\n4. Toque musica em qualquer app.", "1. Plug the stereo in by USB and select PC LINK.\n2. Accept the USB access.\n3. Press \"Allow showing the song\" and enable Philips PC Link.\n4. Play music in any app.")));
        box.addView(look.label(L.t("Creditos", "Credits"), 16, look.text, true));
        box.addView(look.hint(L.t("Rafael Jaeger (RafJaeger): ideia, testes e o app para Windows.\ngeracerejo: suporte ao FW-C577 0471:0110.\nProjeto: github.com/RafJaeger/philips-usb-pc-link-activator-android", "Rafael Jaeger (RafJaeger): idea, testing and the Windows app.\ngeracerejo: FW-C577 0471:0110 support.\nProject: github.com/RafJaeger/philips-usb-pc-link-activator-android")));
        add(p, box, 4);
        add(p, look.button(L.t("Abrir as configuracoes de som do Android", "Open Android sound settings"), false, v -> {
            try {
                startActivity(new Intent(Settings.ACTION_SOUND_SETTINGS));
            } catch (Exception ignored) {
            }
        }), 10);
    }

    private void openMediaAccess() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (Exception e) {
            LogBook.line(L.t("Esta TV nao tem a tela de acesso a notificacoes. Pelo computador (adb): ", "This TV has no notification access screen. From a computer (adb): ") + "adb shell cmd notification allow_listener " + getPackageName() + "/" + MediaListener.class.getName());
        }
    }

    // -------------------------------------------------------------- refresh

    private void refresh() {
        if (lcd == null) return;
        boolean active = LogBook.pcLinkActive;
        lcd.setText(active ? LogBook.display : (LogBook.radioConnected ? L.t(" ATIVANDO", " STARTING") : "  PHILIPS"));
        lcd.setIndicator(0, LogBook.radioConnected);
        lcd.setIndicator(1, active);
        lcd.setIndicator(2, LogBook.playing);
        lcd.setIndicator(3, settings.eqEnabled());
        nowPlaying.setText(LogBook.nowPlaying.isEmpty() ? " " : "♪  " + LogBook.nowPlaying);
        GradientDrawable led = new GradientDrawable();
        led.setShape(GradientDrawable.OVAL);
        led.setColor(active ? 0xFF3DDC84 : LogBook.radioConnected ? 0xFFFFB300 : 0xFF6B7280);
        statusLed.setBackground(led);
        statusLine.setText(active ? L.t("CONECTADO", "CONNECTED") : LogBook.radioConnected ? L.t("PREPARANDO", "STARTING") : L.t("DESCONECTADO", "DISCONNECTED"));
        boolean access = AndroidHost.hasMediaAccess(this);
        if (radioStep != null) {
            radioStep.setText((LogBook.radioConnected ? "✔  " : "•  ") + LogBook.radioText
                + (LogBook.radioName.isEmpty() || !LogBook.radioConnected ? "" : "\n" + LogBook.radioName));
            linkStep.setText(active ? "✔  " + L.t("Ativo. O visor mostra o que esta tocando.", "Active. The display shows what is playing.")
                : "•  " + L.t("Aguardando o radio.", "Waiting for the stereo."));
            soundStep.setText((LogBook.soundOutput ? "✔  " : "•  ") + LogBook.soundText);
            musicStep.setText(access
                ? "✔  " + L.t("Permitido: musica e notificacoes aparecem no visor.", "Allowed: songs and notifications appear on the display.")
                : "•  " + L.t("Falta permitir: toque em \"Permitir mostrar a musica\" e ative o Philips PC Link. Se estiver"
                    + " bloqueado: Configuracoes > Aplicativos > Philips PC Link > menu > Permitir configuracoes restritas.",
                    "Not allowed yet: press \"Allow showing the song\" and enable Philips PC Link. If it is blocked:"
                    + " Settings > Apps > Philips PC Link > menu > Allow restricted settings."));
            accessButton.setVisibility(access ? View.GONE : View.VISIBLE);
        }
        if (logView != null) {
            String all = LogBook.text();
            if (all.length() != shownLogLength) {
                shownLogLength = all.length();
                int cut = Math.max(0, all.length() - 6000);
                logView.setText(all.substring(cut));
            }
        }
    }
}
