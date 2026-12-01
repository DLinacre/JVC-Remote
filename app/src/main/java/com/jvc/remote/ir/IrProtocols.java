package com.jvc.remote.ir;

/** Dispatches to the correct encoder for a profile. Never guesses. */
public final class IrProtocols {

    private IrProtocols() {}

    /** Encodes an action using the custom/address byte captured for that key. */
    public static int[] encode(IrProfile profile, String action) {
        Integer command = profile.command(action);
        if (command == null) {
            throw new IllegalArgumentException(
                    "Action '" + action + "' is not mapped in profile " + profile.id);
        }
        return encode(profile.protocol, profile.addressFor(action), command);
    }

    /** Encodes a command with the profile's default address (protocol-level helper). */
    public static int[] encode(IrProfile profile, int command) {
        return encode(profile.protocol, profile.address, command);
    }

    static int[] encode(IrProfile.Protocol protocol, int address, int command) {
        switch (protocol) {
            case JVC_16BIT:
                return JvcProtocol.encode(address, command);
            case RC5:
                return Rc5Protocol.encode(address, command);
            case SAMSUNG32:
                return Samsung32Protocol.encode(address, command);
            default:
                throw new IllegalArgumentException("Unknown protocol: " + protocol);
        }
    }

    public static String protocolName(IrProfile profile) {
        switch (profile.protocol) {
            case JVC_16BIT: return JvcProtocol.NAME;
            case RC5:       return Rc5Protocol.NAME;
            case SAMSUNG32: return Samsung32Protocol.NAME;
            default:        return String.valueOf(profile.protocol);
        }
    }
}
