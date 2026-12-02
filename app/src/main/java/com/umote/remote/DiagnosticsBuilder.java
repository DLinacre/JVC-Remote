package com.umote.remote;

import java.util.regex.Pattern;

/**
 * Sanitises and formats diagnostic output so Pre-Shared Keys, pairing tokens,
 * client-keys, and private keys are never leaked in logs, UI dialogs, or
 * clipboard exports.
 */
public final class DiagnosticsBuilder {

    private static final Pattern JSON_TOKEN_PATTERN = Pattern.compile(
            "(?i)(\"(?:token|client-key|x-auth-psk|psk|secret|password)\"\\s*:\\s*\")([^\"]+)(\")");
    private static final Pattern HEADER_PSK_PATTERN = Pattern.compile(
            "(?i)(X-Auth-PSK\\s*:\\s*)(\\S+)");
    private static final Pattern QUERY_TOKEN_PATTERN = Pattern.compile(
            "(?i)([?&]token=)([^&\\s\"']+)");
    private static final Pattern PEM_KEY_PATTERN = Pattern.compile(
            "(?s)-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----.*?-----END [A-Z0-9 ]*PRIVATE KEY-----");

    private DiagnosticsBuilder() { }

    /**
     * Redacts any known secret values as well as token/PSK headers, JSON fields,
     * query parameters, and PEM private keys from a diagnostic string.
     */
    public static String redactSecrets(String input, String... knownSecrets) {
        if (input == null || input.isEmpty()) return "";
        String out = input;
        if (knownSecrets != null) {
            for (String secret : knownSecrets) {
                if (secret != null && !secret.trim().isEmpty()) {
                    out = out.replace(secret.trim(), "[REDACTED]");
                }
            }
        }
        out = JSON_TOKEN_PATTERN.matcher(out).replaceAll("$1[REDACTED]$3");
        out = HEADER_PSK_PATTERN.matcher(out).replaceAll("$1[REDACTED]");
        out = QUERY_TOKEN_PATTERN.matcher(out).replaceAll("$1[REDACTED]");
        out = PEM_KEY_PATTERN.matcher(out).replaceAll("[REDACTED PRIVATE KEY]");
        return out;
    }
}
