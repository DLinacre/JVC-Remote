package com.umote.remote;

import android.content.Context;
import android.content.SharedPreferences;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Security;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Manages the self-signed client certificate used by the Android TV Remote v2
 * protocol and the TLS certificate pin store for local televisions.
 *
 * Security & Migration (v2.3.0):
 *  - In 2.2.1 and earlier, the RSA-2048 private key was stored as a plaintext
 *    PEM file ({@code atv_client.key}).
 *  - In 2.3.0+, the PKCS#8 private key is wrapped using a non-exportable
 *    AndroidKeyStore AES-256-GCM key ({@link KeyProtector}) and stored in
 *    {@code atv_client.key.enc} with authenticated associated data bound to the
 *    certificate's SHA-256 fingerprint.
 *  - Existing installations with {@code atv_client.crt} and {@code atv_client.key}
 *    are migrated in-place without changing the certificate or RSA keypair,
 *    preserving all paired Android TVs and certificate pins.
 *  - The plaintext {@code atv_client.key} is zero-filled and unlinked only
 *    after {@code atv_client.key.enc} has been written and verified by a
 *    round-trip unwrap. New installations never write a plaintext key file.
 */
public final class CertStore {

    static final String CERT_FILE = "atv_client.crt";
    static final String LEGACY_KEY_FILE = "atv_client.key";
    static final String ENCRYPTED_KEY_FILE = "atv_client.key.enc";
    private static final String KEYSTORE_PASSWORD = "umote-pairing";
    private static final String PIN_PREFS = "umote_tls_pins";
    private static final String AAD_PURPOSE = "atv-client-key";

    /** Storage abstraction for TLS certificate pins so JVM tests need no SharedPreferences mock. */
    public interface PinStorage {
        String get(String key);
        void put(String key, String value);
        void remove(String key);
    }

    private final File certFile;
    private final File legacyKeyFile;
    private final File encryptedKeyFile;
    private final KeyProtector keyProtector;
    private final PinStorage pinStorage;
    /** Pairing certificates are held here until the TV confirms the pairing code/prompt. */
    private final Map<String, String> pendingPins = new ConcurrentHashMap<>();

    private volatile X509Certificate certificate;
    private volatile PrivateKey privateKey;

    public CertStore(Context context) {
        this(context.getFilesDir(),
                new KeyProtector.AndroidKeystoreProtector(),
                createSharedPrefsPinStorage(context));
    }

    public CertStore(File directory, KeyProtector keyProtector, PinStorage pinStorage) {
        if (directory == null || keyProtector == null || pinStorage == null) {
            throw new IllegalArgumentException("directory, keyProtector and pinStorage are required");
        }
        this.certFile = new File(directory, CERT_FILE);
        this.legacyKeyFile = new File(directory, LEGACY_KEY_FILE);
        this.encryptedKeyFile = new File(directory, ENCRYPTED_KEY_FILE);
        this.keyProtector = keyProtector;
        this.pinStorage = pinStorage;
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    private static PinStorage createSharedPrefsPinStorage(Context context) {
        final SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PIN_PREFS, Context.MODE_PRIVATE);
        return new PinStorage() {
            @Override
            public String get(String key) {
                return prefs.getString(key, null);
            }

            @Override
            public void put(String key, String value) {
                prefs.edit().putString(key, value).apply();
            }

            @Override
            public void remove(String key) {
                prefs.edit().remove(key).apply();
            }
        };
    }

    public static PinStorage inMemoryPinStorage() {
        final Map<String, String> map = new ConcurrentHashMap<>();
        return new PinStorage() {
            @Override
            public String get(String key) {
                return map.get(key);
            }

            @Override
            public void put(String key, String value) {
                map.put(key, value);
            }

            @Override
            public void remove(String key) {
                map.remove(key);
            }
        };
    }

    public boolean hasCertificate() {
        return certFile.isFile() && (encryptedKeyFile.isFile() || legacyKeyFile.isFile());
    }

    public boolean isKeystoreMigrated() {
        return certFile.isFile() && encryptedKeyFile.isFile() && !legacyKeyFile.exists();
    }

    public boolean hasLegacyPlaintextKeyOnDisk() {
        return legacyKeyFile.exists();
    }

    /**
     * Load the certificate + key, migrating a legacy PEM key if present, or
     * generating a new Keystore-protected identity on a fresh install.
     *
     * Never overwrites an existing certificate or clears pins when an error
     * occurs during loading or migration.
     */
    public synchronized void ensure() throws Exception {
        if (certificate != null && privateKey != null) {
            if (legacyKeyFile.exists() && encryptedKeyFile.isFile()) {
                KeyProtector.wipeAndDelete(legacyKeyFile);
            }
            return;
        }
        // Clean up any leftover temp file from an interrupted atomic write.
        File leftoverTmp = new File(encryptedKeyFile.getParentFile(), encryptedKeyFile.getName() + ".tmp");
        if (leftoverTmp.exists()) {
            KeyProtector.wipeAndDelete(leftoverTmp);
        }

        boolean hasCert = certFile.isFile();
        boolean hasEnc = encryptedKeyFile.isFile();
        boolean hasLegacy = legacyKeyFile.isFile();

        if (hasCert && hasEnc) {
            try {
                loadEncrypted();
                // If an earlier migration wrote atv_client.key.enc and crashed
                // before unlinking atv_client.key, finish wiping the plaintext file now.
                if (hasLegacy) {
                    KeyProtector.wipeAndDelete(legacyKeyFile);
                }
                return;
            } catch (Exception encError) {
                // If both files exist and the encrypted file was damaged during an
                // interrupted migration, recover from the still-present legacy key.
                if (hasLegacy) {
                    migrateFromLegacy();
                    return;
                }
                throw new IOException("Stored Android TV encrypted client key is corrupted", encError);
            }
        }

        if (hasCert && hasLegacy) {
            migrateFromLegacy();
            return;
        }

        if (hasCert || hasEnc || hasLegacy) {
            throw new IOException("Incomplete Android TV client identity on disk; refusing to overwrite automatically");
        }

        generateEncrypted();
    }

    /**
     * Explicit recovery path when storage is unrecoverably corrupted and no
     * legacy key remains. Removes the damaged files and generates a new
     * Keystore-protected identity.
     */
    public synchronized void recoverFromCorruption() throws Exception {
        certificate = null;
        privateKey = null;
        KeyProtector.wipeAndDelete(legacyKeyFile);
        KeyProtector.wipeAndDelete(encryptedKeyFile);
        KeyProtector.wipeAndDelete(certFile);
        generateEncrypted();
    }

    public X509Certificate getCertificate() throws Exception {
        ensure();
        return certificate;
    }

    public PrivateKey getPrivateKey() throws Exception {
        ensure();
        return privateKey;
    }

    public String clientCertificateFingerprint() {
        try {
            ensure();
            return fingerprint(certificate);
        } catch (Exception e) {
            return "unavailable";
        }
    }

    /** RSA public modulus. */
    static BigInteger modulusOf(X509Certificate cert) {
        return ((RSAPublicKey) cert.getPublicKey()).getModulus();
    }

    static BigInteger exponentOf(X509Certificate cert) {
        return ((RSAPublicKey) cert.getPublicKey()).getPublicExponent();
    }

    /**
     * SHA-256 of the peer certificate, lower-case hex. This is the pin used for
     * the TV. A changed certificate is never accepted silently after the first
     * successful pairing.
     */
    public static String fingerprint(X509Certificate cert) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte b : digest) hex.append(String.format(Locale.US, "%02x", b));
        return hex.toString();
    }

    public String pinnedFingerprint(String host, int port) {
        return pinStorage.get(pinKey(host, port));
    }

    /** Establish a pin once. Existing pins are never silently replaced. */
    public boolean pin(String host, int port, String fingerprint) {
        if (host == null || fingerprint == null || fingerprint.isEmpty()) return false;
        String key = pinKey(host, port);
        String existing = pinStorage.get(key);
        if (existing != null) return existing.equalsIgnoreCase(fingerprint);
        pinStorage.put(key, fingerprint);
        return true;
    }

    public void discardPendingPin(String host, int port) {
        pendingPins.remove(pinKey(host, port));
    }

    /** Called only after the TV has accepted pairing (code or on-screen prompt). */
    public synchronized void commitPendingPin(String host, int port) {
        String pending = pendingPins.remove(pinKey(host, port));
        if (pending != null) {
            pinStorage.put(pinKey(host, port), pending);
        }
    }

    /** Clear both the pairing and remote-service pins for a TV. */
    public void clearPin(String host) {
        if (host == null) return;
        int[] ports = new int[]{
                AndroidTvClient.PAIR_PORT, AndroidTvClient.API_PORT,
                8002, 3001
        };
        for (int p : ports) {
            pendingPins.remove(pinKey(host, p));
            pinStorage.remove(pinKey(host, p));
        }
    }

    private static String pinKey(String host, int port) {
        return (host == null ? "" : host.trim().toLowerCase(Locale.ROOT)) + ":" + port;
    }

    /**
     * SSLContext presenting our client certificate and enforcing a pinned peer
     * certificate for {@code host} (used by Android TV Remote v2 on 6466/6467).
     */
    public SSLContext createSslContext(String host, int port, PinMode mode) throws Exception {
        ensure();

        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setKeyEntry("atv", privateKey, KEYSTORE_PASSWORD.toCharArray(),
                new X509Certificate[]{certificate});

        KeyManagerFactory kmf = KeyManagerFactory.getInstance(
                KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, KEYSTORE_PASSWORD.toCharArray());

        X509TrustManager pinned = createPinnedTrustManager(
                host, port, AndroidTvClient.PAIR_PORT, AndroidTvClient.API_PORT, mode);

        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(kmf.getKeyManagers(), new TrustManager[]{pinned}, null);
        return ssl;
    }

    /**
     * SSLContext enforcing strict certificate pinning for server-authenticated
     * TLS TV services (Samsung Tizen WSS on 8002, LG webOS WSS on 3001).
     *
     * Never disables TLS verification: during pairing ({@link PinMode#PAIRING})
     * the TV's certificate fingerprint is held as a pending candidate and is
     * committed only when the user approves pairing on the TV. Subsequent
     * connections require the pinned certificate and fail closed if it changes.
     */
    public SSLContext createServerPinnedSslContext(String host, int port, PinMode mode) throws Exception {
        X509TrustManager pinned = createPinnedTrustManager(host, port, port, port, mode);
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(null, new TrustManager[]{pinned}, null);
        return ssl;
    }

    private X509TrustManager createPinnedTrustManager(
            final String host, final int port, final int pairPort, final int apiPort,
            final PinMode mode) {
        return new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType)
                    throws CertificateException {
                throw new CertificateException("Client certificates are not accepted");
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType)
                    throws CertificateException {
                if (chain == null || chain.length == 0 || chain[0] == null) {
                    throw new CertificateException("TV did not present a certificate");
                }
                String actual;
                try {
                    actual = fingerprint(chain[0]);
                } catch (Exception e) {
                    throw new CertificateException("Could not read TV certificate", e);
                }
                String expected = pinnedFingerprint(host, port);
                String pairingPin = pinnedFingerprint(host, pairPort);
                TlsPinPolicy.Decision decision = TlsPinPolicy.evaluate(
                        expected, pairingPin, actual, port, apiPort,
                        mode == PinMode.PAIRING);
                switch (decision) {
                    case ACCEPT_PENDING_PIN:
                        pendingPins.put(pinKey(host, port), actual);
                        return;
                    case ACCEPT_AND_PIN:
                        pin(host, port, actual);
                        return;
                    case ACCEPT:
                        return;
                    default:
                        throw new CertificateException(
                                TlsPinPolicy.message(decision, host));
                }
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };
    }

    public enum PinMode { REQUIRE_PIN, PAIRING }

    // ---------------- internals ----------------

    private void generateEncrypted() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048, new SecureRandom());
        KeyPair keyPair = kpg.generateKeyPair();

        X500Name name = new X500Name("CN=atvremote");
        long now = System.currentTimeMillis();
        Date notBefore = new Date(now - 60_000L);
        Date notAfter = new Date(now + 36500L * 24 * 3600 * 1000L); // ~100 years

        X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                name,
                BigInteger.valueOf(1000),
                notBefore,
                notAfter,
                name,
                keyPair.getPublic());

        builder.addExtension(
                org.bouncycastle.asn1.x509.Extension.basicConstraints,
                false,
                new org.bouncycastle.asn1.x509.BasicConstraints(true));

        org.bouncycastle.asn1.x509.GeneralNames sans = new org.bouncycastle.asn1.x509.GeneralNames(
                new org.bouncycastle.asn1.x509.GeneralName(
                        org.bouncycastle.asn1.x509.GeneralName.dNSName, "atvremote"));
        builder.addExtension(
                org.bouncycastle.asn1.x509.Extension.subjectAlternativeName,
                false,
                sans);

        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA")
                .build(keyPair.getPrivate());
        X509Certificate cert = new JcaX509CertificateConverter().getCertificate(builder.build(signer));

        byte[] pkcs8 = keyPair.getPrivate().getEncoded();
        byte[] aad = KeyProtector.aadFor(AAD_PURPOSE, fingerprint(cert));
        byte[] wrappedKey = keyProtector.wrap(pkcs8, aad);

        writePem(certFile, "CERTIFICATE", cert.getEncoded());
        KeyProtector.writeAtomic(encryptedKeyFile, wrappedKey);
        Arrays.fill(pkcs8, (byte) 0);

        this.certificate = cert;
        this.privateKey = keyPair.getPrivate();
    }

    private void migrateFromLegacy() throws Exception {
        byte[] certDer = readPem(certFile);
        byte[] keyDer = readPem(legacyKeyFile);
        try {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            X509Certificate cert = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(certDer));

            KeyFactory kf = KeyFactory.getInstance("RSA");
            PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(keyDer));
            verifyKeyMatchesCertificate(cert, priv);

            byte[] aad = KeyProtector.aadFor(AAD_PURPOSE, fingerprint(cert));
            byte[] wrapped = keyProtector.wrap(keyDer, aad);
            KeyProtector.writeAtomic(encryptedKeyFile, wrapped);

            // Verify round-trip unwrap from disk before deleting the legacy PEM file.
            byte[] onDisk = KeyProtector.readAll(encryptedKeyFile);
            byte[] unwrapped = keyProtector.unwrap(onDisk, aad);
            if (!Arrays.equals(keyDer, unwrapped)) {
                KeyProtector.wipeAndDelete(encryptedKeyFile);
                throw new GeneralSecurityException("Round-trip key verification failed during migration");
            }
            Arrays.fill(unwrapped, (byte) 0);

            KeyProtector.wipeAndDelete(legacyKeyFile);
            this.certificate = cert;
            this.privateKey = priv;
        } finally {
            Arrays.fill(keyDer, (byte) 0);
        }
    }

    private void loadEncrypted() throws Exception {
        byte[] certDer = readPem(certFile);
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        X509Certificate cert = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(certDer));

        byte[] aad = KeyProtector.aadFor(AAD_PURPOSE, fingerprint(cert));
        byte[] wrapped = KeyProtector.readAll(encryptedKeyFile);
        byte[] keyDer = keyProtector.unwrap(wrapped, aad);
        try {
            KeyFactory kf = KeyFactory.getInstance("RSA");
            PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(keyDer));
            verifyKeyMatchesCertificate(cert, priv);
            this.certificate = cert;
            this.privateKey = priv;
        } finally {
            Arrays.fill(keyDer, (byte) 0);
        }
    }

    private static void verifyKeyMatchesCertificate(X509Certificate cert, PrivateKey key)
            throws GeneralSecurityException {
        if (!(cert.getPublicKey() instanceof RSAPublicKey) || !(key instanceof RSAPrivateKey)) {
            throw new GeneralSecurityException("Android TV client identity must be RSA");
        }
        BigInteger pubMod = ((RSAPublicKey) cert.getPublicKey()).getModulus();
        BigInteger privMod = ((RSAPrivateKey) key).getModulus();
        if (!pubMod.equals(privMod)) {
            throw new GeneralSecurityException("Private key modulus does not match client certificate");
        }
    }

    static void writePem(File file, String type, byte[] der) throws IOException {
        String base64 = base64Encode(der);
        StringBuilder sb = new StringBuilder();
        sb.append("-----BEGIN ").append(type).append("-----\n");
        for (int i = 0; i < base64.length(); i += 64) {
            sb.append(base64, i, Math.min(i + 64, base64.length())).append('\n');
        }
        sb.append("-----END ").append(type).append("-----\n");
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            fos.flush();
        }
        KeyProtector.setOwnerOnlyPermissions(file);
    }

    static byte[] readPem(File file) throws IOException {
        byte[] raw = KeyProtector.readAll(file);
        String pem = new String(raw, StandardCharsets.UTF_8);
        StringBuilder b64 = new StringBuilder();
        for (String line : pem.split("\\r?\\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("-----")) {
                continue;
            }
            b64.append(t);
        }
        return base64Decode(b64.toString());
    }

    private static final char[] B64_ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    static String base64Encode(byte[] data) {
        StringBuilder out = new StringBuilder((data.length + 2) / 3 * 4);
        for (int i = 0; i < data.length; i += 3) {
            int b0 = data[i] & 0xff;
            int b1 = i + 1 < data.length ? data[i + 1] & 0xff : 0;
            int b2 = i + 2 < data.length ? data[i + 2] & 0xff : 0;
            out.append(B64_ALPHABET[b0 >>> 2]);
            out.append(B64_ALPHABET[((b0 & 0x03) << 4) | (b1 >>> 4)]);
            out.append(i + 1 < data.length ? B64_ALPHABET[((b1 & 0x0f) << 2) | (b2 >>> 6)] : '=');
            out.append(i + 2 < data.length ? B64_ALPHABET[b2 & 0x3f] : '=');
        }
        return out.toString();
    }

    static byte[] base64Decode(String input) throws IOException {
        int[] table = new int[128];
        Arrays.fill(table, -1);
        for (int i = 0; i < B64_ALPHABET.length; i++) {
            table[B64_ALPHABET[i]] = i;
        }
        table['='] = -2;
        ByteArrayOutputStream out = new ByteArrayOutputStream(input.length() * 3 / 4);
        int buffer = 0;
        int bits = 0;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c <= ' ') continue;
            if (c >= 128 || table[c] == -1) {
                throw new IOException("Invalid Base64 character in PEM file");
            }
            if (table[c] == -2) break;
            buffer = (buffer << 6) | table[c];
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write((buffer >>> bits) & 0xff);
            }
        }
        return out.toByteArray();
    }
}
