package com.jvc.remote.ir;

import java.util.Map;

/**
 * One model/family's independently sourced IR command map.
 *
 * These evidence states are deliberately not claims that the app controlled a
 * real TV: CAPTURED_IMPLEMENTED_TESTED means original-remote protocol data is
 * captured and this app's encoder/map have unit tests. Only PHYSICALLY_VERIFIED
 * would mean a named real TV was controlled and observed working.
 */
public final class IrProfile {

    public enum Protocol { JVC_16BIT, RC5, SAMSUNG32 }

    public enum Status {
        CAPTURED_IMPLEMENTED_TESTED,
        PHYSICALLY_VERIFIED,
        UNVERIFIED,
        UNSUPPORTED;

        public String label() {
            switch (this) {
                case CAPTURED_IMPLEMENTED_TESTED:
                    return "protocol captured; app code unit-tested; TV not physically verified";
                case PHYSICALLY_VERIFIED:
                    return "physically verified on the recorded TV";
                case UNVERIFIED:
                    return "unverified — not eligible for automatic search";
                case UNSUPPORTED:
                    return "unsupported";
                default:
                    return "unknown evidence";
            }
        }
    }

    public final String id;
    public final String label;
    public final Protocol protocol;
    public final int carrier;
    /** JVC_16BIT/SAMSUNG32: custom/address byte. RC5: the 5-bit system. */
    public final int address;
    /** Action → command byte (OBC/RC5 command/Samsung command). */
    public final Map<String, Integer> commands;
    public final Status status;
    public final String source;
    public final String notes;
    /** Explicitly documented harmless command for setup/search; null means no automatic search. */
    public final String safeSearchAction;

    public IrProfile(String id, String label, Protocol protocol, int carrier, int address,
                     Map<String, Integer> commands, Status status, String source, String notes,
                     String safeSearchAction) {
        this.id = id;
        this.label = label;
        this.protocol = protocol;
        this.carrier = carrier;
        this.address = address;
        this.commands = commands;
        this.status = status;
        this.source = source;
        this.notes = notes;
        this.safeSearchAction = safeSearchAction;
    }

    public boolean supports(String action) {
        return commands.containsKey(action);
    }

    public Integer command(String action) {
        return commands.get(action);
    }

    public boolean isSafeSearchCandidate() {
        return status == Status.CAPTURED_IMPLEMENTED_TESTED
                && safeSearchAction != null
                && supports(safeSearchAction);
    }

    /** Short one-liner for lists; never suggests physical verification from a capture. */
    public String listLabel() {
        return label + "  ·  " + status.label();
    }
}
