package com.rafjaeger.philipspclink;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;

/** TV boxes are often switched on with the stereo already plugged in. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        AppSettings settings = new AppSettings(context);
        if (!settings.autoActivate() || settings.restartPaused()) return;
        UsbManager usb = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        if (usb == null) return;
        for (UsbDevice d : usb.getDeviceList().values()) {
            if (Profiles.find(d.getVendorId(), d.getProductId()) != null && usb.hasPermission(d)) {
                try {
                    PcLinkService.start(context);
                } catch (Exception ignored) {
                    // Some systems refuse starting services at boot; the USB
                    // attach intent will open the app instead.
                }
                return;
            }
        }
    }
}
