package com.umote.remote.ir;

/** Dispatches to the correct encoder for a profile. Never guesses. */
public final class IrProtocols {

    private IrProtocols() {}

    /** Encodes an action using the protocol/carrier/custom code captured for that key. */
    public static int[] encode(IrProfile profile, String action) {
        Integer command = profile.command(action);
        if (command == null) {
            throw new IllegalArgumentException(
                    "Action '" + action + "' is not mapped in profile " + profile.id);
        }
        IrProfile.Protocol protocol = profile.protocolFor(action);
        if (protocol == IrProfile.Protocol.RAW) {
            return RawProtocol.encode(profile.timingsFor(action));
        }
        return encode(protocol, profile.addressFor(action), command);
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
            case NEC:
                return NecProtocol.encode(address, command);
            case NECEXT:
                return NecProtocol.encodeExtended(address, command);
            case NEC42:
                return NecProtocol.encode42(address, command);
            case NEC42EXT:
                return NecProtocol.encode42Extended(address, command);
            case SAMSUNG32_FLIPPER:
                return SamsungFlipperProtocol.encode(address, command);
            case RC5_FLIPPER:
                return Rc5FlipperProtocol.encode(address, command);
            case RC5X_FLIPPER:
                return Rc5FlipperProtocol.encodeX(address, command);
            case RC6:
                return Rc6Protocol.encode(address, command);
            case SIRC:
                return SircProtocol.encode(address, command);
            case SIRC15:
                return SircProtocol.encode15(address, command);
            case SIRC20:
                return SircProtocol.encode20(address, command);
            case KASEIKYO:
                return KaseikyoProtocol.encode(address, command);
            case RCA:
                return RcaProtocol.encode(address, command);
            case PIONEER:
                return PioneerProtocol.encode(address, command);
            case JVC_FLIPPER:
                return JvcFlipperProtocol.encode(address, command);
            case RAW:
                throw new IllegalArgumentException("Raw actions need their timing array");
            default:
                throw new IllegalArgumentException("Unknown protocol: " + protocol);
        }
    }

    /** Carrier for one action, honouring raw-map frequencies. */
    public static int carrierFor(IrProfile profile, String action) {
        return profile.carrierFor(action);
    }

    public static String protocolName(IrProfile profile) {
        return protocolName(profile.protocol);
    }

    public static String protocolName(IrProfile profile, String action) {
        return protocolName(profile.protocolFor(action));
    }

    static String protocolName(IrProfile.Protocol protocol) {
        switch (protocol) {
            case JVC_16BIT:          return JvcProtocol.NAME;
            case RC5:                return Rc5Protocol.NAME;
            case SAMSUNG32:          return Samsung32Protocol.NAME;
            case NEC:                return NecProtocol.NAME;
            case NECEXT:             return "NEC extended";
            case NEC42:              return "NEC42";
            case NEC42EXT:           return "NEC42 extended";
            case SAMSUNG32_FLIPPER:  return SamsungFlipperProtocol.NAME;
            case RC5_FLIPPER:        return Rc5FlipperProtocol.NAME;
            case RC5X_FLIPPER:       return "Philips RC5X (Flipper)";
            case RC6:                return Rc6Protocol.NAME;
            case SIRC:               return SircProtocol.NAME + " 12-bit";
            case SIRC15:             return SircProtocol.NAME + " 15-bit";
            case SIRC20:             return SircProtocol.NAME + " 20-bit";
            case KASEIKYO:           return KaseikyoProtocol.NAME;
            case RCA:                return RcaProtocol.NAME;
            case PIONEER:            return PioneerProtocol.NAME;
            case JVC_FLIPPER:        return JvcFlipperProtocol.NAME;
            case RAW:                return RawProtocol.NAME;
            default:                 return String.valueOf(protocol);
        }
    }
}
