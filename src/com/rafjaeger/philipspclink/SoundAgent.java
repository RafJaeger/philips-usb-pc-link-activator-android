package com.rafjaeger.philipspclink;

import java.io.IOException;

/**
 * MCM requests 0x60-0x6F, answered like Philips Sound Agent 2 does
 * (port of sound_agent.handle_mcm_notification in the Windows app).
 */
final class SoundAgent {
    private boolean effectsEnabled;
    private boolean uiVisible;
    private int parameterMask = 0x60;

    static boolean isSoundAgentRequest(byte[] report) {
        return report.length >= 2 && (report[0] & 0xFF) == 0x80 && (report[1] & 0xFF) >= 0x60 && (report[1] & 0xFF) <= 0x6F;
    }

    private byte[] b0State() {
        int flags = 0x01;
        if (effectsEnabled) flags |= 0x04;
        if (uiVisible) flags |= 0x02;
        return new byte[] {0x02, (byte) 0xB0, (byte) flags};
    }

    private static int mailboxLength(int command) {
        switch (command) {
            case 0x61: case 0x62: case 0x64: case 0x65: case 0x6F: return 2;
            case 0x63: case 0x66: return 3;
            default: return 0;
        }
    }

    /** Handles one MCM request; returns a log line. */
    String handle(UsbLink usb, byte[] report) throws IOException {
        int command = report[1] & 0xFF;
        int length = mailboxLength(command);
        byte[] mailbox = length > 0 ? usb.readHidMailbox(length) : new byte[0];
        byte[] packet = null;
        String detail = "";
        switch (command) {
            case 0x6B: packet = UsbLink.hex("03 6B A1 01"); break;
            case 0x6C: packet = UsbLink.hex("02 6C 82"); break;
            case 0x6D: packet = UsbLink.hex("06 6D 82 03 04 05 06"); break;
            case 0x64: case 0x67: packet = UsbLink.hex("02 64 81"); break;
            case 0x65: case 0x68: packet = UsbLink.hex("02 65 81"); break;
            case 0x69: packet = UsbLink.hex("02 69 81"); break;
            case 0x6A: packet = UsbLink.hex("02 6A 81"); break;
            case 0x61: {
                boolean visible = mailbox[1] != 0;
                detail = visible ? L.t("abrir interface", "open panel") : L.t("fechar interface", "close panel");
                if (visible != uiVisible) {
                    uiVisible = visible;
                    packet = b0State();
                }
                break;
            }
            case 0x62:
                effectsEnabled = mailbox[1] != 0;
                packet = b0State();
                detail = L.t("efeitos ", "effects ") + (effectsEnabled ? 1 : 0);
                break;
            case 0x63: {
                int parameter = mailbox[1] & 0x0F;
                detail = L.t("ajuste de efeito", "effect setting");
                if (parameter <= 7 && (parameterMask & (1 << parameter)) != 0) {
                    packet = parameter < 5
                        ? new byte[] {0x03, (byte) 0xB1, (byte) parameter, mailbox[2]}
                        : new byte[] {0x02, (byte) 0xB1, (byte) parameter};
                }
                break;
            }
            case 0x66: {
                int band = Math.min(mailbox[1] & 0x0F, 9);
                detail = L.t("ajuste de equalizador", "equalizer setting");
                if ((parameterMask & 0x80) != 0) packet = new byte[] {0x03, (byte) 0xB1, (byte) (band + 0x10), mailbox[2]};
                break;
            }
            case 0x6F:
                parameterMask = mailbox[1] & 0xFF;
                detail = String.format(L.t("mascara 0x%02X", "mask 0x%02X"), parameterMask);
                break;
            default:
                detail = L.t("reservado", "reserved");
        }
        if (command == 0x6B) usb.write(0xA535, new byte[] {0x01});
        if (packet == null) return String.format("Sound Agent 0x%02X %s", command, detail);
        int polls = usb.sendFrame(packet, true);
        return String.format(L.t("Sound Agent 0x%02X respondido com %s (%d leitura(s)) %s", "Sound Agent 0x%02X answered with %s (%d read(s)) %s"),
            command, UsbLink.toHex(packet, packet.length), polls, detail);
    }
}
