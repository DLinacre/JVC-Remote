package com.umote.remote;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Locale;

/**
 * Keystore-backed encrypted credential store for pairing tokens and Pre-Shared
 * Keys (Samsung Tizen WebSocket tokens, LG webOS SSAP client-keys, and Sony
 * BRAVIA IP Control PSKs).
 *
 * Credentials are encrypted with {@link KeyProtector} (AES-256-GCM in
 * AndroidKeyStore) with authenticated associated data binding each secret to
 * its controller kind and normalised host. Secrets are never written in
 * plaintext to SharedPreferences or logs.
 */
public final class SecureTokenStore {

    private final File storageDir;
    private final KeyProtector protector;

    public SecureTokenStore(Context context) {
        this(resolveNoBackupDir(context), new KeyProtector.AndroidKeystoreProtector());
    }

    public SecureTokenStore(File storageDir, KeyProtector protector) {
        if (storageDir == null || protector == null) {
            throw new IllegalArgumentException("storageDir and protector are required");
        }
        this.storageDir = new File(storageDir, "tokens");
        this.protector = protector;
    }

    private static File resolveNoBackupDir(Context context) {
        Context app = context.getApplicationContext();
        File noBackup = app.getNoBackupFilesDir();
        return noBackup != null ? noBackup : app.getFilesDir();
    }

    public synchronized boolean saveSecret(String kind, String host, String secret) {
        String cleanKind = normaliseKind(kind);
        String cleanHost = LocalNetwork.normaliseHost(host);
        if (cleanKind.isEmpty() || cleanHost.isEmpty()) return false;
        File file = secretFile(cleanKind, cleanHost);
        if (secret == null || secret.isEmpty()) {
            KeyProtector.wipeAndDelete(file);
            return true;
        }
        try {
            byte[] aad = KeyProtector.aadFor("token:" + cleanKind, cleanHost);
            byte[] wrapped = protector.wrap(secret.getBytes(StandardCharsets.UTF_8), aad);
            KeyProtector.writeAtomic(file, wrapped);
            return true;
        } catch (GeneralSecurityException | IOException e) {
            return false;
        }
    }

    public synchronized String loadSecret(String kind, String host) {
        String cleanKind = normaliseKind(kind);
        String cleanHost = LocalNetwork.normaliseHost(host);
        if (cleanKind.isEmpty() || cleanHost.isEmpty()) return null;
        File file = secretFile(cleanKind, cleanHost);
        if (!file.isFile()) return null;
        try {
            byte[] wrapped = KeyProtector.readAll(file);
            byte[] aad = KeyProtector.aadFor("token:" + cleanKind, cleanHost);
            byte[] plain = protector.unwrap(wrapped, aad);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IOException e) {
            return null;
        }
    }

    public synchronized boolean hasSecret(String kind, String host) {
        String value = loadSecret(kind, host);
        return value != null && !value.isEmpty();
    }

    public synchronized void clearSecret(String kind, String host) {
        String cleanKind = normaliseKind(kind);
        String cleanHost = LocalNetwork.normaliseHost(host);
        if (cleanKind.isEmpty() || cleanHost.isEmpty()) return;
        KeyProtector.wipeAndDelete(secretFile(cleanKind, cleanHost));
    }

    private File secretFile(String cleanKind, String cleanHost) {
        String safeHost = cleanHost.replace(':', '_').replace('.', '_').replaceAll("[^a-z0-9_-]", "");
        return new File(storageDir, cleanKind + "_" + safeHost + ".enc");
    }

    private static String normaliseKind(String kind) {
        return kind == null ? "" : kind.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
    }
}
