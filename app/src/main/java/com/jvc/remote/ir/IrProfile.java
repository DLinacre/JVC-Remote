package com.jvc.remote.ir;

import java.util.Map;

/**
 * One IR profile for a family of JVC-branded televisions.
 *
 * Verification status (mandatory honesty — never label an untested profile as confirmed):
 *  VERIFIED_HARDWARE  — protocol parameters come from a raw capture of a real
 *                       JVC remote (Flipper Zero database), not from theory.
 *  OFFICIAL_DOC       — comes from JVC's own published remote-codes document.
 *  COMMUNITY_VERIFIED — multiple independent community code tables agree
 *                       (irdb + captured dumps).
 *  UNVERIFIED         — plausible JVC-family variant, no evidence of a real
 *                       model in the field. Try only via FIND MY TV.
 */
public final class IrProfile {

    public enum Protocol { JVC_16BIT, RC5, SAMSUNG32 }

    public enum Status {
        VERIFIED_HARDWARE,
        OFFICIAL_DOC,
        COMMUNITY_VERIFIED,
        UNVERIFIED;

        public String label() {
            switch (this) {
                case VERIFIED_HARDWARE: return "hardware-captured";
                case OFFICIAL_DOC: return "official JVC document";
                case COMMUNITY_VERIFIED: return "community code tables";
                case UNVERIFIED: return "unverified — try via code search";
                default: return "unknown";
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

    public IrProfile(String id, String label, Protocol protocol, int carrier, int address,
                     Map<String, Integer> commands, Status status, String source, String notes) {
        this.id = id;
        this.label = label;
        this.protocol = protocol;
        this.carrier = carrier;
        this.address = address;
        this.commands = commands;
        this.status = status;
        this.source = source;
        this.notes = notes;
    }

    public boolean supports(String action) {
        return commands.containsKey(action);
    }

    public Integer command(String action) {
        return commands.get(action);
    }

    /** Short one-liner for lists; keeps the model list readable. */
    public String listLabel() {
        return label + "  ·  " + status.label();
    }
}
