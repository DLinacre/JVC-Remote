package com.jvc.remote;

/**
 * Candidate IR code families for JVC-branded TVs.
 *
 * Different JVC TV generations accept different "custom codes" in the classic
 * JVC 16-bit IR protocol (38 kHz carrier, LSB first). The official JVC
 * remote-code document lists custom code 0x03 for analogue sets and 0x0F for
 * digital-era sets; older/legacy sets in the field answer to the low codes.
 *
 * Instead of shipping a giant universal-remote database (and guessing), the
 * app tries a small, ordered list of the known JVC families. This mirrors how
 * the leading universal-remote apps work (device brand → candidate list →
 * "does the TV respond?" wizard), except we ship only the JVC family so the
 * user always lands on a working combination in a few taps, with no network
 * and no model number required.
 */
final class IrProfiles {

    private IrProfiles() {}

    static final class Candidate {
        /** Short human label shown in the wizard. */
        final String label;
        /** Custom code (address byte) to put in the JVC 16-bit frame. */
        final int device;

        Candidate(String label, int device) {
            this.label = label;
            this.device = device;
        }
    }

    /** Ordered by likelihood — most JVC TVs answer to 0x03, then 0x0F. */
    static final Candidate[] ALL = {
            new Candidate("JVC TV · standard (custom code 3)", 0x03),
            new Candidate("JVC TV · digital era (custom code 15)", 0x0F),
            new Candidate("JVC TV · legacy (custom code 1)", 0x01),
            new Candidate("JVC TV · legacy (custom code 2)", 0x02),
            new Candidate("JVC TV · legacy (custom code 4)", 0x04),
    };

    static int normalize(int index) {
        if (index < 0 || index >= ALL.length) {
            return 0;
        }
        return index;
    }

    static String label(int index) {
        return ALL[normalize(index)].label;
    }

    static int device(int index) {
        return ALL[normalize(index)].device;
    }

    static int count() {
        return ALL.length;
    }
}
