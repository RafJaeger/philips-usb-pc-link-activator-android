package com.rafjaeger.philipspclink;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.os.SystemClock;

import java.io.IOException;

/**
 * Low level access to the Philips USB PC Link chip (Micronas UAC3553B), the
 * same transfers as the Windows app: vendor writes (0x40/0x04) and reads
 * (0xC0/0x05) of chip memory, the reply mailbox, and the HID reports of the
 * control interface. Vendor requests go to the device, so they work while
 * Android's own USB audio driver keeps the audio interfaces.
 */
final class UsbLink {
    static final int MAX_FRAME_BYTES = 0x28;
    private static final int TIMEOUT_MS = 1000;

    /** Setup block the original Philips filter driver wrote at every start
     *  (0471:0111 only): it installs the A544 reply mailbox. */
    private static final int[] SETUP_ADDRESSES = {0xA4EF, 0xA4F0, 0xA556, 0xA0DE, 0xA0DD, 0xA087, 0xA086, 0xB08C};
    private static final byte[][] SETUP_DATA = {
        hex("01"),
        hex("FF"),
        hex("80 81 e8 12 b0 e1 02 21 90 1a e9 44 a5 98 1f 28 "
            + "c8 43 a5 c8 f2 a4 e0 30 c8 a1 b0 e8 44 a5 c8 f4 "
            + "a4 bc 84 a5 e8 43 a5 98 05 e0 20 c8 a1 b0 89 88 "
            + "b9 80 81 e8 c0 a4 98 03 c8 ee a4 e8 44 a5 98 15 "
            + "e8 43 a5 90 10 e8 f2 a4 e9 44 a5 01 01 01 79 90 "
            + "04 28 c8 44 a5 89 88 ba"),
        hex("56 A5"),
        hex("BC"),
        hex("87 A5"),
        hex("BC"),
        new byte[0], // a real zero-length transfer
    };

    interface Log {
        void line(String text);
    }

    final UsbDevice device;
    final UsbDeviceConnection connection;
    final Profiles.Profile profile;
    private final Object lock = new Object();
    private UsbInterface controlInterface;
    private UsbEndpoint reportEndpoint;

    UsbLink(UsbDevice device, UsbDeviceConnection connection, Profiles.Profile profile) {
        this.device = device;
        this.connection = connection;
        this.profile = profile;
    }

    static byte[] hex(String text) {
        String clean = text.replace(" ", "");
        byte[] out = new byte[clean.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(clean.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    static String toHex(byte[] data, int length) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format("%02x", data[i] & 0xFF));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ memory

    void write(int address, byte[] data) throws IOException {
        int length = data == null ? 0 : data.length;
        int sent;
        synchronized (lock) {
            sent = connection.controlTransfer(0x40, 0x04, 0, address, length == 0 ? null : data, length, TIMEOUT_MS);
        }
        if (sent != length) {
            throw new IOException(String.format(L.t("escrita incompleta em 0x%04X (%d de %d)", "incomplete write at 0x%04X (%d of %d)"), address, sent, length));
        }
    }

    byte[] read(int address, int length) throws IOException {
        byte[] buffer = new byte[length];
        int got;
        synchronized (lock) {
            got = connection.controlTransfer(0xC0, 0x05, 0, address, buffer, length, TIMEOUT_MS);
        }
        if (got != length) {
            throw new IOException(String.format(L.t("leitura incompleta em 0x%04X (%d de %d)", "incomplete read at 0x%04X (%d of %d)"), address, got, length));
        }
        return buffer;
    }

    // ----------------------------------------------------------- mailbox

    boolean mailboxInstalled() {
        try {
            byte[] hook = read(0xA0DE, 2);
            byte[] code = read(0xA556, 4);
            byte[] want = SETUP_DATA[2];
            return (hook[0] & 0xFF) == 0x56 && (hook[1] & 0xFF) == 0xA5
                && code[0] == want[0] && code[1] == want[1] && code[2] == want[2] && code[3] == want[3];
        } catch (IOException e) {
            return false;
        }
    }

    /** Safe mode: the Philips block is never written and the A544 mailbox is not used. */
    boolean safeMode;
    /** Called right before the Philips block (code + hooks) goes into the chip. */
    Runnable onRiskyWrite;

    void installMailbox(Log log) throws IOException {
        if (profile.legacyTransport()) return; // never write 0111 code into a 0110 chip
        if (safeMode) throw new IOException(L.t("modo seguro: o bloco do driver Philips nao e gravado", "safe mode: the Philips driver block is not written"));
        if (onRiskyWrite != null) onRiskyWrite.run();
        for (int i = 0; i < SETUP_DATA.length; i++) {
            write(SETUP_ADDRESSES[i], SETUP_DATA[i]);
            SystemClock.sleep(20);
        }
        log.line(L.t("Canal de respostas instalado no chip (bloco do driver Philips original).", "Reply channel installed on the chip (original Philips driver block)."));
    }

    void ensureMailbox(Log log) throws IOException {
        if (profile.legacyTransport() || mailboxInstalled()) return;
        installMailbox(log);
    }

    /** One reply/notice frame; returns how many confirmation reads were needed. */
    int sendFrame(byte[] packet, boolean strictLength) throws IOException {
        if (packet.length == 0 || packet.length > MAX_FRAME_BYTES) throw new IOException(L.t("quadro com tamanho invalido", "invalid frame size"));
        if (strictLength && (packet[0] & 0xFF) + 1 != packet.length) throw new IOException(L.t("quadro com tamanho invalido", "invalid frame size"));
        if (safeMode && !profile.legacyTransport()) throw new IOException(L.t("modo seguro: canal de respostas desligado", "safe mode: reply channel off"));
        return profile.legacyTransport() ? sendLegacy(packet) : sendMailbox(packet);
    }

    /** 0471:0111: A4F4 = frame, A544 = first byte, wait until A544 = 0. */
    private int sendMailbox(byte[] packet) throws IOException {
        write(0xA4F4, packet);
        write(0xA544, new byte[] {packet[0]});
        long deadline = SystemClock.uptimeMillis() + 1250;
        int polls = 0;
        while (true) {
            int state = read(0xA544, 1)[0] & 0xFF;
            polls++;
            if (state == 0) return polls;
            if (SystemClock.uptimeMillis() > deadline) {
                throw new IOException(String.format(L.t("o radio nao confirmou o quadro (A544=0x%02X)", "the stereo did not confirm the frame (A544=0x%02X)"), state));
            }
            SystemClock.sleep(10);
        }
    }

    /** 0471:0110 (PhilipsRemote's original path): A4F4 = frame, A4F2 = 0,
     *  B0A0 = C0, wait until A4F2 reaches the frame size. (geracerejo) */
    private int sendLegacy(byte[] packet) throws IOException {
        write(0xA4F4, packet);
        write(0xA4F2, new byte[] {0x00});
        write(0xB0A0, new byte[] {(byte) 0xC0});
        long deadline = SystemClock.uptimeMillis() + 1250;
        int polls = 0;
        while (true) {
            int done = read(0xA4F2, 1)[0] & 0xFF;
            polls++;
            if (done >= (packet[0] & 0xFF) || done >= packet.length) return polls;
            if (SystemClock.uptimeMillis() > deadline) {
                throw new IOException(String.format(L.t("o radio nao confirmou o quadro (A4F2=0x%02X)", "the stereo did not confirm the frame (A4F2=0x%02X)"), done));
            }
            SystemClock.sleep(10);
        }
    }

    /** UacbGetHidBuffer: A4EE is byte 0, A4C1 the remaining bytes. */
    byte[] readHidMailbox(int length) throws IOException {
        byte[] first = read(0xA4EE, 1);
        if (length == 1) return first;
        byte[] rest = read(0xA4C1, length - 1);
        byte[] out = new byte[length];
        out[0] = first[0];
        System.arraycopy(rest, 0, out, 1, rest.length);
        return out;
    }

    // -------------------------------------------------------- activation

    /** FWM / FWC: the standard PC Link activation (A4EF = 01, A4F0 = FF). */
    void activateFwm(Log log) throws IOException {
        write(0xA4EF, new byte[] {0x01});
        SystemClock.sleep(30);
        write(0xA4F0, new byte[] {(byte) 0xFF});
        log.line(L.t("PC Link ativado (FWM/FWC).", "PC Link activated (FWM/FWC)."));
    }

    /** MCM: the Philips Sound Agent 2 start-up (0471:0111 only). */
    void activateMcm(Log log) throws IOException {
        if (profile.legacyTransport()) {
            throw new IOException(L.t("o modo MCM (Sound Agent) e do chip 0471:0111; este aparelho e ", "MCM mode (Sound Agent) is for the 0471:0111 chip; this unit is ") + profile.label()
                + L.t(". Escolha FWM/FWC.", ". Choose FWM/FWC."));
        }
        // Rewriting the block while the chip's hooks already jump into it
        // would change running code; the Philips filter wrote it once.
        if (mailboxInstalled()) log.line(L.t("Bloco do driver Philips ja presente no chip; nao foi regravado.", "Philips driver block already in the chip; not written again."));
        else installMailbox(log);
        int[] states = new int[2];
        for (int attempt = 0; attempt < 2; attempt++) {
            write(0xA4EF, new byte[] {0x01});
            write(0xA4F0, new byte[] {0x02});
            states[attempt] = read(0xA4C1, 1)[0] & 0xFF;
            SystemClock.sleep(20);
        }
        int polls = sendFrame(new byte[] {0x02, (byte) 0xB0, 0x01}, true);
        write(0xA535, new byte[] {0x01});
        log.line(String.format(L.t("PC Link ativado (MCM Sound Agent): A4C1=%02X/%02X, B0 confirmado em %d leitura(s).", "PC Link activated (MCM Sound Agent): A4C1=%02X/%02X, B0 confirmed after %d read(s)."),
            states[0], states[1], polls));
    }

    // ----------------------------------------------------------- reports

    /** Take the control interface from Android's HID driver so its reports reach the app. */
    boolean claimControl(Log log) {
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface intf = device.getInterface(i);
            if (intf.getId() != profile.controlInterface) continue;
            for (int e = 0; e < intf.getEndpointCount(); e++) {
                UsbEndpoint ep = intf.getEndpoint(e);
                if (ep.getDirection() == UsbConstants.USB_DIR_IN) reportEndpoint = ep;
            }
            if (reportEndpoint == null) continue;
            if (!connection.claimInterface(intf, true)) {
                log.line(L.t("Nao foi possivel assumir a interface de controle ", "Could not take the control interface ") + profile.controlInterface + ".");
                return false;
            }
            controlInterface = intf;
            return true;
        }
        log.line(L.t("Interface de controle ", "Control interface ") + profile.controlInterface + L.t(" nao encontrada.", " not found."));
        return false;
    }

    /** Next HID report, or null after the timeout. */
    byte[] readReport(int timeoutMs) {
        UsbEndpoint ep = reportEndpoint;
        if (ep == null) return null;
        // Exactly one packet: the reports are 2 bytes = the packet size, and a
        // bigger buffer makes Linux wait for more packets until the timeout and
        // then drop what arrived (the stereo's requests were never seen).
        byte[] buffer = new byte[Math.max(1, ep.getMaxPacketSize())];
        int got = connection.bulkTransfer(ep, buffer, buffer.length, timeoutMs);
        if (got <= 0) return null;
        byte[] out = new byte[got];
        System.arraycopy(buffer, 0, out, 0, got);
        return out;
    }

    void close() {
        try {
            if (controlInterface != null) connection.releaseInterface(controlInterface);
        } catch (Exception ignored) {
        }
        connection.close();
    }

    String describe() {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("%s %s (%s / %s)", profile.label(), profile.name,
            device.getManufacturerName(), device.getProductName()));
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface intf = device.getInterface(i);
            sb.append(String.format("%n  interface %d alt %d classe %d endpoints %d",
                intf.getId(), intf.getAlternateSetting(), intf.getInterfaceClass(), intf.getEndpointCount()));
        }
        return sb.toString();
    }
}
