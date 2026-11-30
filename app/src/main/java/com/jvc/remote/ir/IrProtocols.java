package com.jvc.remote.ir;

/** Dispatches to the correct encoder for a profile. Never guesses. */
public final class IrProtocols {

    private IrProtocols() {}

    public static int[] encode(IrProfile profile, int command) {
        switch (profile.protocol) {
            case JVC_16BIT:
                return JvcProtocol.encode(profile.address, command);
            case RC5:
                return Rc5Protocol.encode(profile.address, command);
            case SAMSUNG32:
                return Samsung32Protocol.encode(profile.address, command);
            default:
                throw new IllegalArgumentException("Unknown protocol: " + profile.protocol);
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
