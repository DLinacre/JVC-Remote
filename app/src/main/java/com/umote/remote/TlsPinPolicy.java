package com.umote.remote;

/**
 * Pure decision table for Android TV certificate pins, kept separate from the
 * Android/SSL plumbing so the fail-closed rules can be tested exhaustively.
 */
final class TlsPinPolicy {

    enum Decision {
        ACCEPT,
        ACCEPT_PENDING_PIN,
        ACCEPT_AND_PIN,
        REJECT_UNPAIRED,
        REJECT_CHANGED
    }

    private TlsPinPolicy() { }

    static Decision evaluate(String pinned, String pairingPin, String actual,
                             int port, int apiPort, boolean pairingHandshake) {
        if (actual == null || actual.isEmpty()) return Decision.REJECT_UNPAIRED;
        if (pairingHandshake) {
            if (pinned != null && !pinned.equalsIgnoreCase(actual)) {
                return Decision.REJECT_CHANGED;
            }
            return Decision.ACCEPT_PENDING_PIN;
        }
        if (pinned != null) {
            return pinned.equalsIgnoreCase(actual) ? Decision.ACCEPT : Decision.REJECT_CHANGED;
        }
        if (port == apiPort && pairingPin != null && pairingPin.equalsIgnoreCase(actual)) {
            return Decision.ACCEPT_AND_PIN;
        }
        return Decision.REJECT_UNPAIRED;
    }

    static String message(Decision decision, String host) {
        if (decision == Decision.REJECT_CHANGED) {
            return "TV certificate changed. Forget " + host + ", then pair it again.";
        }
        if (decision == Decision.REJECT_UNPAIRED) {
            return "TV is not paired with this phone. Tap LINK TV and enter the "
                    + "pairing code shown on the TV.";
        }
        return null;
    }
}
