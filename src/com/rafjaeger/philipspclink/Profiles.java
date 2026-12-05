package com.rafjaeger.philipspclink;

/** The two Philips USB PC Link chip variants (same list as the Windows app). */
final class Profiles {
    static final int VENDOR_ID = 0x0471;

    static final class Profile {
        final int productId;
        final int controlInterface;
        final String name;
        final String models;

        Profile(int productId, int controlInterface, String name, String models) {
            this.productId = productId;
            this.controlInterface = controlInterface;
            this.name = name;
            this.models = models;
        }

        /** 0471:0110 replies through A4F2/B0A0 and has no A544 mailbox hook. */
        boolean legacyTransport() {
            return productId == 0x0110;
        }

        String label() {
            return String.format("%04x:%04x", VENDOR_ID, productId);
        }
    }

    /** FWM / FWC / MCM: control on interface 3 (MI_03), A544 mailbox. */
    static final Profile P0111 = new Profile(0x0111, 3, "Philips Audio Set",
        "FWM589, FW-M779, FW-C577, FWM922, FWM992, MCM530, MCM570, MCM590, MCM595");
    /** FW-C577 units that enumerate as 0471:0110: control on interface 2 (MI_02).
     *  Profile and transport contributed by geracerejo (github.com/geracerejo). */
    static final Profile P0110 = new Profile(0x0110, 2, "Philips UAC3553B (0110)", "FW-C577 (0471:0110)");

    static final Profile[] ALL = {P0111, P0110};

    static Profile find(int vendorId, int productId) {
        if (vendorId != VENDOR_ID) return null;
        for (Profile p : ALL) {
            if (p.productId == productId) return p;
        }
        return null;
    }

    private Profiles() {
    }
}
