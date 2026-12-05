package com.rafjaeger.philipspclink;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.TrafficStats;
import android.os.BatteryManager;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;

import java.util.List;

/** Android side of PC Link: playing media, media keys, volume, stats and the USB output. */
final class AndroidHost implements PcLinkSession.Host, DisplayComposer.Stats {
    private final Context context;
    private final AudioManager audio;
    private volatile Media media = Media.NONE;
    private long mediaReadAt;
    private long statsAt;
    private long lastRx = -1, lastTx = -1;
    private double down, up;
    private int memory;
    private int battery = -1;

    AndroidHost(Context context) {
        this.context = context.getApplicationContext();
        this.audio = (AudioManager) this.context.getSystemService(Context.AUDIO_SERVICE);
    }

    // ---------------------------------------------------------- media access

    static boolean hasMediaAccess(Context context) {
        String enabled = Settings.Secure.getString(context.getContentResolver(), "enabled_notification_listeners");
        return enabled != null && enabled.contains(context.getPackageName());
    }

    @Override
    public Media media() {
        long now = SystemClock.uptimeMillis();
        if (now - mediaReadAt >= 700) {
            mediaReadAt = now;
            media = readMedia();
        }
        return media;
    }

    private Media readMedia() {
        try {
            MediaSessionManager msm = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
            List<MediaController> list = msm.getActiveSessions(new ComponentName(context, MediaListener.class));
            LogBook.needsMediaAccess = false;
            MediaController chosen = null;
            for (MediaController c : list) {
                PlaybackState ps = c.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                    chosen = c;
                    break;
                }
            }
            if (chosen == null && !list.isEmpty()) chosen = list.get(0);
            if (chosen == null) {
                note(L.t("Leitura da musica: nenhum player ativo (", "Song reading: no active player (") + list.size() + L.t(" sessoes).", " sessions)."));
                return Media.NONE;
            }
            MediaMetadata md = chosen.getMetadata();
            PlaybackState ps = chosen.getPlaybackState();
            String state = "none";
            long position = -1;
            if (ps != null) {
                switch (ps.getState()) {
                    case PlaybackState.STATE_PLAYING: state = "playing"; break;
                    case PlaybackState.STATE_PAUSED: state = "paused"; break;
                    case PlaybackState.STATE_STOPPED: state = "stopped"; break;
                    default: state = "none";
                }
                if (ps.getPosition() >= 0) {
                    long pos = ps.getPosition();
                    if (ps.getState() == PlaybackState.STATE_PLAYING && ps.getLastPositionUpdateTime() > 0) {
                        pos += (long) ((SystemClock.elapsedRealtime() - ps.getLastPositionUpdateTime()) * ps.getPlaybackSpeed());
                    }
                    position = pos / 1000;
                }
            }
            String title = md == null ? "" : md.getString(MediaMetadata.METADATA_KEY_TITLE);
            String artist = md == null ? "" : md.getString(MediaMetadata.METADATA_KEY_ARTIST);
            if ((artist == null || artist.isEmpty()) && md != null) artist = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
            String album = md == null ? "" : md.getString(MediaMetadata.METADATA_KEY_ALBUM);
            if ((title == null || title.isEmpty()) && md != null) title = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            note(L.t("Leitura da musica: ", "Song reading: ") + chosen.getPackageName() + " (" + state + ")"
                + (title == null || title.isEmpty() ? L.t(" sem titulo", " no title") : ""));
            return new Media(title, artist, album, state, position);
        } catch (SecurityException e) {
            LogBook.needsMediaAccess = true;
            note(L.t("Leitura da musica: sem permissao (", "Song reading: no permission (") + e.getMessage() + ").");
            return Media.NONE;
        } catch (Exception e) {
            note(L.t("Leitura da musica falhou: ", "Song reading failed: ") + e);
            return Media.NONE;
        }
    }

    private String lastNote = "";

    /** Logs the media reading state only when it changes. */
    private void note(String text) {
        if (!text.equals(lastNote)) {
            lastNote = text;
            LogBook.line(text);
        }
    }

    // ------------------------------------------------------------ keys/volume

    @Override
    public void mediaKey(String action) {
        int code;
        switch (action) {
            case "play": code = KeyEvent.KEYCODE_MEDIA_PLAY; break;
            case "pause": code = KeyEvent.KEYCODE_MEDIA_PAUSE; break;
            case "play_pause": code = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE; break;
            case "stop": code = KeyEvent.KEYCODE_MEDIA_STOP; break;
            case "next": code = KeyEvent.KEYCODE_MEDIA_NEXT; break;
            case "previous": code = KeyEvent.KEYCODE_MEDIA_PREVIOUS; break;
            case "fast_forward": code = KeyEvent.KEYCODE_MEDIA_FAST_FORWARD; break;
            case "rewind": code = KeyEvent.KEYCODE_MEDIA_REWIND; break;
            default: return;
        }
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    @Override
    public void volumeStep(int direction) {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
            direction > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
    }

    @Override
    public void toggleMute() {
        if (Build.VERSION.SDK_INT >= 23) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI);
        }
    }

    @Override
    public void setVolumePercent(int percent) {
        int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(max * percent / 100f), AudioManager.FLAG_SHOW_UI);
    }

    @Override
    public int[] volumeState() {
        int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        boolean muted = Build.VERSION.SDK_INT >= 23 && audio.isStreamMute(AudioManager.STREAM_MUSIC);
        return new int[] {max == 0 ? 0 : Math.round(cur * 100f / max), muted ? 1 : 0};
    }

    // ------------------------------------------------------------------ stats

    private void sampleStats() {
        long now = SystemClock.uptimeMillis();
        if (now - statsAt < 1000) return;
        long span = statsAt == 0 ? 0 : now - statsAt;
        statsAt = now;
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            memory = mi.totalMem > 0 ? (int) Math.round(100.0 * (mi.totalMem - mi.availMem) / mi.totalMem) : 0;
        } catch (Exception ignored) {
        }
        try {
            Intent b = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            boolean present = b != null && b.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false);
            int level = b == null ? -1 : b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = b == null ? -1 : b.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            battery = present && level >= 0 && scale > 0 ? Math.round(level * 100f / scale) : -1;
        } catch (Exception ignored) {
            battery = -1;
        }
        long rx = TrafficStats.getTotalRxBytes();
        long tx = TrafficStats.getTotalTxBytes();
        if (lastRx >= 0 && span > 0 && rx >= 0 && tx >= 0) {
            down = Math.max(0, rx - lastRx) * 1000.0 / span;
            up = Math.max(0, tx - lastTx) * 1000.0 / span;
        }
        lastRx = rx;
        lastTx = tx;
    }

    @Override
    public int memoryPercent() {
        sampleStats();
        return memory;
    }

    @Override
    public int batteryPercent() {
        sampleStats();
        return battery;
    }

    @Override
    public double downBytesPerS() {
        sampleStats();
        return down;
    }

    @Override
    public double upBytesPerS() {
        sampleStats();
        return up;
    }

    // ------------------------------------------------------------ USB output

    AudioDeviceInfo usbOutput() {
        if (Build.VERSION.SDK_INT < 23) return null;
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int t = d.getType();
            if (t == AudioDeviceInfo.TYPE_USB_DEVICE || t == AudioDeviceInfo.TYPE_USB_HEADSET
                || t == AudioDeviceInfo.TYPE_USB_ACCESSORY) {
                return d;
            }
        }
        return null;
    }

    /** Updates the sound status; true when Android sees the stereo as an output. */
    boolean checkOutput() {
        if (Build.VERSION.SDK_INT < 23) {
            LogBook.soundOutput = false;
            LogBook.soundText = L.t("Android antigo: use \"Testar som\" para conferir.", "Old Android: use \"Test sound\" to check.");
            LogBook.changed();
            return false;
        }
        AudioDeviceInfo usb = usbOutput();
        LogBook.soundOutput = usb != null;
        LogBook.soundText = usb != null
            ? L.t("O som sai pelo radio (", "Sound goes to the stereo (") + usb.getProductName() + ")."
            : L.t("O Android ainda nao reconheceu o radio como saida de som.", "Android has not recognized the stereo as a sound output yet.");
        LogBook.changed();
        return usb != null;
    }

    /** Two short tones sent straight to the stereo (or to the default output). */
    void playTestTone() {
        if (Build.VERSION.SDK_INT < 23) return;
        int rate = 48000;
        int frames = rate * 2;
        short[] pcm = new short[frames * 2];
        for (int i = 0; i < frames; i++) {
            double freq = i < rate ? 440 : 660;
            double fade = Math.min(1.0, Math.min(i, frames - i) / 2400.0);
            short s = (short) (Math.sin(2 * Math.PI * freq * i / rate) * 9000 * fade);
            pcm[2 * i] = s;
            pcm[2 * i + 1] = s;
        }
        AudioTrack track = new AudioTrack.Builder()
            .setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.length * 2)
            .build();
        try {
            track.write(pcm, 0, pcm.length);
            AudioDeviceInfo usb = usbOutput();
            if (usb != null) track.setPreferredDevice(usb);
            track.play();
            SystemClock.sleep(400);
            if (Build.VERSION.SDK_INT >= 24) {
                AudioDeviceInfo routed = track.getRoutedDevice();
                LogBook.line(L.t("Som de teste tocando em: ", "Test sound playing on: ") + (routed == null ? L.t("desconhecido", "unknown") : routed.getProductName()));
            }
            SystemClock.sleep(2000);
            track.stop();
        } finally {
            track.release();
        }
    }
}
