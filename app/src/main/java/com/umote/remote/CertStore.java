package com.umote.remote;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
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
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Date;
import java.util.Locale;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Manages the self-signed client certificate used by the Android TV Remote v2
 * protocol. A single long-lived RSA-2048 certificate is generated on first run
 * and stored in PEM files inside the app's private storage.
 */
final class CertStore {

    private static final String CERT_FILE = "atv_client.crt";
    private static final String KEY_FILE = "atv_client.key";
    private static final String KEYSTORE_PASSWORD = "umote-pairing";
    private static final String PIN_PREFS = "umote_tls_pins";

    private final File certFile;
    private final File keyFile;
    private final SharedPreferences pins;

    private volatile X509Certificate certificate;
    private volatile PrivateKey privateKey;

    CertStore(Context context) {
        File dir = context.getFilesDir();
        certFile = new File(dir, CERT_FILE);
        keyFile = new File(dir, KEY_FILE);
        pins = context.getApplicationContext().getSharedPreferences(PIN_PREFS, Context.MODE_PRIVATE);
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    boolean hasCertificate() {
        return certFile.exists() && keyFile.exists();
    }

    /** Load the certificate + key, generating them if needed. */
    synchronized void ensure() throws Exception {
        if (certificate != null && privateKey != null) {
            return;
        }
        if (certFile.exists() && keyFile.exists()) {
            load();
            return;
        }
        generate();
    }

    X509Certificate getCertificate() throws Exception {
        ensure();
        return certificate;
    }

    PrivateKey getPrivateKey() throws Exception {
        ensure();
        return privateKey;
    }

    /** RSA public exponent (65537). */
    static BigInteger modulusOf(X509Certificate cert) {
        return ((java.security.interfaces.RSAPublicKey) cert.getPublicKey()).getModulus();
    }

    static BigInteger exponentOf(X509Certificate cert) {
        return ((java.security.interfaces.RSAPublicKey) cert.getPublicKey()).getPublicExponent();
    }

    /**
     * SHA-256 of the peer certificate, lower-case hex. This is the pin used for
     * the TV. Android TV presents a self-signed certificate, so the certificate
     * itself is the identity: a changed certificate must never be accepted
     * silently after the first successful connection.
     */
    static String fingerprint(X509Certificate cert) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte b : digest) hex.append(String.format(Locale.US, "%02x", b));
        return hex.toString();
    }

    String pinnedFingerprint(String host, int port) {
        return pins.getString(pinKey(host, port), null);
    }

    void pin(String host, int port, String fingerprint) {
        if (host == null || fingerprint == null || fingerprint.isEmpty()) return;
        pins.edit().putString(pinKey(host, port), fingerprint).apply();
    }

    /** Clear both the pairing and remote-service pins for a TV. */
    void clearPin(String host) {
        if (host == null) return;
        pins.edit()
                .remove(pinKey(host, AndroidTvClient.PAIR_PORT))
                .remove(pinKey(host, AndroidTvClient.API_PORT))
                .apply();
    }

    private static String pinKey(String host, int port) {
        return (host == null ? "" : host.trim().toLowerCase(Locale.US)) + ":" + port;
    }

    /**
     * SSLContext presenting our client certificate and enforcing a pinned peer
     * certificate for {@code host}.
     *
     * The first connection is trust-on-first-use: the certificate fingerprint is
     * remembered. Every later connection must match exactly. {@code replacePin}
     * is used only for an explicit pairing request, which is how the user
     * recovers from a TV reset without weakening normal connections.
     */
    SSLContext createSslContext(String host, int port, boolean replacePin) throws Exception {
        ensure();

        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setKeyEntry("atv", privateKey, KEYSTORE_PASSWORD.toCharArray(),
                new X509Certificate[]{certificate});

        KeyManagerFactory kmf = KeyManagerFactory.getInstance(
                KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, KEYSTORE_PASSWORD.toCharArray());

        X509TrustManager pinned = new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType)
                    throws CertificateException {
                throw new CertificateException("Client certificates are not accepted");
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType)
                    throws CertificateException {
                if (chain == null || chain.length == 0) {
                    throw new CertificateException("TV did not present a certificate");
                }
                String actual;
                try {
                    actual = fingerprint(chain[0]);
                } catch (Exception e) {
                    throw new CertificateException("Could not read TV certificate", e);
                }
                String expected = pinnedFingerprint(host, port);
                if (expected == null && replacePin) {
                    // Only an explicit pairing handshake may establish the first pin.
                    pin(host, port, actual);
                    return;
                }
                if (expected == null) {
                    throw new CertificateException(
                            "TV is not paired with this phone. Tap LINK TV and enter the "
                                    + "pairing code shown on the TV.");
                }
                if (replacePin) {
                    pin(host, port, actual);
                    return;
                }
                if (!expected.equalsIgnoreCase(actual)) {
                    throw new CertificateException(
                            "TV certificate changed. Forget the TV and pair again.");
                }
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };

        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(kmf.getKeyManagers(), new TrustManager[]{pinned}, null);
        return ssl;
    }

    // ---------------- internals ----------------

    private void generate() throws Exception {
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

        writePem(certFile, "CERTIFICATE", cert.getEncoded());
        writePem(keyFile, "PRIVATE KEY", toPkcs8(keyPair.getPrivate()));

        this.certificate = cert;
        this.privateKey = keyPair.getPrivate();
    }

    private static byte[] toPkcs8(PrivateKey key) {
        return key.getEncoded(); // Android key providers encode RSA private keys as PKCS#8
    }

    private void load() throws Exception {
        byte[] certDer = readPem(certFile);
        byte[] keyDer = readPem(keyFile);

        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        this.certificate = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(certDer));

        KeyFactory kf = KeyFactory.getInstance("RSA");
        this.privateKey = kf.generatePrivate(new PKCS8EncodedKeySpec(keyDer));
    }

    private static void writePem(File file, String type, byte[] der) throws IOException {
        String base64 = Base64.encodeToString(der, Base64.NO_WRAP);
        StringBuilder sb = new StringBuilder();
        sb.append("-----BEGIN ").append(type).append("-----\n");
        for (int i = 0; i < base64.length(); i += 64) {
            sb.append(base64, i, Math.min(i + 64, base64.length())).append('\n');
        }
        sb.append("-----END ").append(type).append("-----\n");
        //noinspection ResultOfMethodCallIgnored
        file.getParentFile().mkdirs();
        FileOutputStream fos = new FileOutputStream(file);
        try {
            fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        } finally {
            fos.close();
        }
    }

    private static byte[] readPem(File file) throws IOException {
        FileInputStream fis = new FileInputStream(file);
        byte[] raw;
        try {
            raw = new byte[(int) file.length()];
            int off = 0;
            while (off < raw.length) {
                int n = fis.read(raw, off, raw.length - off);
                if (n < 0) break;
                off += n;
            }
        } finally {
            fis.close();
        }
        String pem = new String(raw, StandardCharsets.UTF_8);
        StringBuilder b64 = new StringBuilder();
        for (String line : pem.split("\\r?\\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("-----")) {
                continue;
            }
            b64.append(t);
        }
        return Base64.decode(b64.toString(), Base64.DEFAULT);
    }
}
