package com.umote.remote;

/**
 * Validates text input before transmission and describes protocol-specific
 * character and length constraints honestly so the UI never clears failed
 * text or silently drops unsupported characters.
 */
public final class TextInputValidator {

    public static final int MAX_LEN_ATV = 500;
    public static final int MAX_LEN_ROKU = 64;
    public static final int MAX_LEN_FIRE_TV = 200;
    public static final int MAX_LEN_SAMSUNG = 256;
    public static final int MAX_LEN_LG = 500;
    public static final int MAX_LEN_SONY = 256;

    private static final String FIRE_TV_FORBIDDEN = "`\\\"$;|&<>(){}[]*?~!#";

    public static final class ValidationResult {
        public final boolean valid;
        public final String message;

        private ValidationResult(boolean valid, String message) {
            this.valid = valid;
            this.message = message;
        }

        public static ValidationResult ok() {
            return new ValidationResult(true, "");
        }

        public static ValidationResult error(String message) {
            return new ValidationResult(false, message);
        }
    }

    private TextInputValidator() { }

    public static ValidationResult validate(String protocol, String text) {
        if (text == null || text.isEmpty()) {
            return ValidationResult.error("Enter text to send first");
        }
        String cleanProto = protocol == null ? "" : protocol.trim().toLowerCase(java.util.Locale.ROOT);

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                return ValidationResult.error(
                        "Control characters (newlines/tabs) cannot be sent as text; use the OK/Enter button");
            }
        }

        switch (cleanProto) {
            case "atv":
                if (text.length() > MAX_LEN_ATV) {
                    return ValidationResult.error(
                            "Text is too long for Android TV (" + text.length() + "/" + MAX_LEN_ATV + " chars max)");
                }
                return ValidationResult.ok();

            case "roku":
                if (text.length() > MAX_LEN_ROKU) {
                    return ValidationResult.error(
                            "Text is too long for Roku ECP (" + text.length() + "/" + MAX_LEN_ROKU + " chars max)");
                }
                for (int i = 0; i < text.length(); i++) {
                    char c = text.charAt(i);
                    if (RokuClient.literalKey(c) == null) {
                        return ValidationResult.error(
                                "Roku ECP literal text only supports printable ASCII characters (unsupported: '" + c + "')");
                    }
                }
                return ValidationResult.ok();

            case "firetv":
                if (text.length() > MAX_LEN_FIRE_TV) {
                    return ValidationResult.error(
                            "Text is too long for Fire TV ADB (" + text.length() + "/" + MAX_LEN_FIRE_TV + " chars max)");
                }
                for (int i = 0; i < text.length(); i++) {
                    char c = text.charAt(i);
                    if (c < 0x20 || c > 0x7e) {
                        return ValidationResult.error(
                                "Fire TV ADB only supports printable ASCII characters (unsupported: '" + c + "')");
                    }
                    if (FIRE_TV_FORBIDDEN.indexOf(c) >= 0) {
                        return ValidationResult.error(
                                "Fire TV ADB shell input does not allow special character '" + c + "'");
                    }
                }
                return ValidationResult.ok();

            case "samsung":
                if (text.length() > MAX_LEN_SAMSUNG) {
                    return ValidationResult.error(
                            "Text is too long for Samsung Tizen (" + text.length() + "/" + MAX_LEN_SAMSUNG + " chars max)");
                }
                return ValidationResult.ok();

            case "lg":
                if (text.length() > MAX_LEN_LG) {
                    return ValidationResult.error(
                            "Text is too long for LG webOS (" + text.length() + "/" + MAX_LEN_LG + " chars max)");
                }
                return ValidationResult.ok();

            case "sony":
                if (text.length() > MAX_LEN_SONY) {
                    return ValidationResult.error(
                            "Text is too long for Sony BRAVIA (" + text.length() + "/" + MAX_LEN_SONY + " chars max)");
                }
                return ValidationResult.ok();

            case "vestel":
                return ValidationResult.error(
                        "Vestel SmartCenter TVs do not expose a network text-entry API");

            case "ir":
                return ValidationResult.error(
                        "Infrared remotes do not support keyboard text entry");

            default:
                return ValidationResult.error(
                        "Text entry is not supported for this television mode");
        }
    }

    /** Human-readable hint shown in the keyboard/text input bar for the active protocol. */
    public static String constraintHint(String protocol) {
        String cleanProto = protocol == null ? "" : protocol.trim().toLowerCase(java.util.Locale.ROOT);
        switch (cleanProto) {
            case "atv":
                return "Android TV text (UTF-8, max " + MAX_LEN_ATV + " chars)";
            case "roku":
                return "Roku text (no emoji, max " + MAX_LEN_ROKU + " chars)";
            case "firetv":
                return "Fire TV text (ASCII letters/digits, max " + MAX_LEN_FIRE_TV + " chars)";
            case "samsung":
                return "Samsung Tizen text (UTF-8, max " + MAX_LEN_SAMSUNG + " chars)";
            case "lg":
                return "LG webOS text (UTF-8, max " + MAX_LEN_LG + " chars)";
            case "sony":
                return "Sony BRAVIA text (requires PSK, max " + MAX_LEN_SONY + " chars)";
            default:
                return "Text entry unavailable in this mode";
        }
    }
}
