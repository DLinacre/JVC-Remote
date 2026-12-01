package com.jvc.remote.ir;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One remote's independently sourced IR command map.
 *
 * A real JVC handset can use more than one custom code: the captured RMT-JR01,
 * for example, sends TV keys with custom code 0x03 and its VCR/media keys with
 * custom code 0x0F. {@link #commandAddresses} holds those per-key overrides, so
 * a key is always transmitted with the custom code it was captured with rather
 * than a guessed family-wide address.
 *
 * These evidence states are deliberately not claims that the app controlled a
 * real TV:
 *  - CAPTURED_IMPLEMENTED_TESTED: original-remote protocol data is captured and
 *    this app's encoder/map have unit tests.
 *  - SOURCED_IMPLEMENTED_TESTED: codes come from a named third-party remote
 *    database (LIRC), are implemented and unit-tested, but were not independently
 *    recaptured for this project.
 *  - PHYSICALLY_VERIFIED is the only state that means a named real TV responded.
 */
public final class IrProfile {

    public enum Protocol { JVC_16BIT, RC5, SAMSUNG32 }

    public enum Status {
        CAPTURED_IMPLEMENTED_TESTED,
        SOURCED_IMPLEMENTED_TESTED,
        PHYSICALLY_VERIFIED,
        UNVERIFIED,
        UNSUPPORTED;

        public String label() {
            switch (this) {
                case CAPTURED_IMPLEMENTED_TESTED:
                    return "protocol captured; app code unit-tested; TV not physically verified";
                case SOURCED_IMPLEMENTED_TESTED:
                    return "codes from a named remote database; app code unit-tested; not recaptured or physically verified";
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

        /** True when the map is strong enough for direct selection. */
        public boolean selectable() {
            return this == CAPTURED_IMPLEMENTED_TESTED
                    || this == SOURCED_IMPLEMENTED_TESTED
                    || this == PHYSICALLY_VERIFIED;
        }

        /** Automatic code search stays restricted to independently captured maps. */
        public boolean searchable() {
            return this == CAPTURED_IMPLEMENTED_TESTED
                    || this == PHYSICALLY_VERIFIED;
        }
    }

    public final String id;
    public final String label;
    public final Protocol protocol;
    public final int carrier;
    /** Default custom/address byte. A key may override it in {@link #commandAddresses}. */
    public final int address;
    /** Action → command byte (OBC/RC5 command/Samsung command). */
    public final Map<String, Integer> commands;
    /** Action → custom/address byte, only for keys that differ from {@link #address}. */
    public final Map<String, Integer> commandAddresses;
    /** Action → short provenance note shown in diagnostics and the extra-key list. */
    public final Map<String, String> commandEvidence;
    public final Status status;
    public final String source;
    public final String notes;
    /** Explicitly documented harmless command for setup/search; null means no automatic search. */
    public final String safeSearchAction;

    public IrProfile(String id, String label, Protocol protocol, int carrier, int address,
                     Map<String, Integer> commands, Map<String, Integer> commandAddresses,
                     Map<String, String> commandEvidence, Status status, String source, String notes,
                     String safeSearchAction) {
        this.id = id;
        this.label = label;
        this.protocol = protocol;
        this.carrier = carrier;
        this.address = address;
        this.commands = Collections.unmodifiableMap(new LinkedHashMap<>(commands));
        this.commandAddresses = Collections.unmodifiableMap(
                new LinkedHashMap<>(commandAddresses == null
                        ? Collections.<String, Integer>emptyMap() : commandAddresses));
        this.commandEvidence = Collections.unmodifiableMap(
                new LinkedHashMap<>(commandEvidence == null
                        ? Collections.<String, String>emptyMap() : commandEvidence));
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

    /** Custom/system byte for a specific action, honouring captured multi-code remotes. */
    public int addressFor(String action) {
        Integer override = commandAddresses.get(action);
        return override != null ? override : address;
    }

    public String evidenceFor(String action) {
        String evidence = commandEvidence.get(action);
        return evidence != null ? evidence : status.label();
    }

    /** Number of distinct custom/address bytes used by this remote. */
    public int distinctAddressCount() {
        java.util.Set<Integer> addresses = new java.util.HashSet<>();
        addresses.add(address);
        addresses.addAll(commandAddresses.values());
        return addresses.size();
    }

    public boolean isSafeSearchCandidate() {
        return status.searchable()
                && safeSearchAction != null
                && supports(safeSearchAction);
    }

    /** Short one-liner for lists; never suggests physical verification from a capture. */
    public String listLabel() {
        return label + "  ·  " + status.label();
    }
}
