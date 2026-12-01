package com.umote.remote.adb;

import com.umote.remote.KeyProtector;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;

import javax.crypto.Cipher;

/**
 * The RSA identity U-Mote presents to a Fire TV's network ADB daemon.
 *
 * Android's ADB AUTH token is signed as SHA-1 DigestInfo with PKCS#1 v1.5
 * padding, but {@code Signature} would hash the token a second time. The Cipher
 * below performs the padding/exponentiation on the already-encoded DigestInfo.
 *
 * Key storage & migration (v2.3.0):
 *  - In 2.2.1, {@code adb_key.pk8} was written as unencrypted PKCS#8 DER.
 *  - In 2.3.0+, {@code adb_key.pk8.enc} stores the PKCS#8 private key wrapped
 *    with a non-exportable AndroidKeyStore AES-256-GCM key ({@link KeyProtector})
 *    with AAD bound to the public key's SHA-256 digest.
 *  - Existing {@code adb_key.pk8} + {@code adb_key.pub} pairs are migrated
 *    in-place to {@code adb_key.pk8.enc} + {@code adb_key.pub}, verified before
 *    wiping {@code adb_key.pk8}, so any Fire TV where the user already chose
 *    "Always allow" stays authorised without re-prompting.
 */
public final class AdbKey {

    static final String LEGACY_PRIVATE_FILE = "adb_key.pk8";
    static final String ENCRYPTED_PRIVATE_FILE = "adb_key.pk8.enc";
    static final String PUBLIC_FILE = "adb_key.pub";
    private static final String NAME = "umote@android";
    private static final String AAD_PURPOSE = "firetv-adb-key";
    private static final byte[] SHA1_DIGEST_INFO = {
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
    };

    private final PrivateKey privateKey;
    private final RSAPublicKey publicKey;

    public AdbKey(PrivateKey privateKey, PublicKey publicKey) {
        if (!(publicKey instanceof RSAPublicKey)) {
            throw new IllegalArgumentException("ADB requires an RSA key");
        }
        this.privateKey = privateKey;
        this.publicKey = (RSAPublicKey) publicKey;
    }

    public static AdbKey generate() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        return new AdbKey(pair.getPrivate(), pair.getPublic());
    }

    public static synchronized AdbKey loadOrCreate(File directory) throws Exception {
        return loadOrCreate(directory, new KeyProtector.AndroidKeystoreProtector());
    }

    public static synchronized AdbKey loadOrCreate(File directory, KeyProtector protector) throws Exception {
        if (directory == null || protector == null) {
            throw new IllegalArgumentException("directory and protector are required");
        }
        File legacyPrivateFile = new File(directory, LEGACY_PRIVATE_FILE);
        File encryptedPrivateFile = new File(directory, ENCRYPTED_PRIVATE_FILE);
        File publicFile = new File(directory, PUBLIC_FILE);

        boolean hasPub = publicFile.isFile();
        boolean hasEnc = encryptedPrivateFile.isFile();
        boolean hasLegacy = legacyPrivateFile.isFile();

        if (hasPub && hasEnc) {
            try {
                AdbKey loaded = loadEncrypted(encryptedPrivateFile, publicFile, protector);
                if (hasLegacy) {
                    KeyProtector.wipeAndDelete(legacyPrivateFile);
                }
                return loaded;
            } catch (Exception encErr) {
                if (hasLegacy) {
                    return migrateLegacy(legacyPrivateFile, encryptedPrivateFile, publicFile, protector);
                }
                throw new IOException("Stored Fire TV encrypted ADB key is corrupted", encErr);
            }
        }

        if (hasPub && hasLegacy) {
            return migrateLegacy(legacyPrivateFile, encryptedPrivateFile, publicFile, protector);
        }

        if (hasPub || hasEnc || hasLegacy) {
            throw new IOException("Incomplete Fire TV ADB key files on disk; refusing to overwrite automatically");
        }

        AdbKey key = generate();
        byte[] pubDer = key.publicKey.getEncoded();
        byte[] privDer = key.privateKey.getEncoded();
        try {
            byte[] aad = KeyProtector.aadFor(AAD_PURPOSE, digest(pubDer));
            byte[] wrapped = protector.wrap(privDer, aad);
            write(publicFile, pubDer);
            KeyProtector.writeAtomic(encryptedPrivateFile, wrapped);
            return key;
        } finally {
            Arrays.fill(privDer, (byte) 0);
        }
    }

    private static AdbKey loadEncrypted(File encryptedPrivateFile, File publicFile, KeyProtector protector)
            throws Exception {
        byte[] pubDer = read(publicFile);
        KeyFactory factory = KeyFactory.getInstance("RSA");
        PublicKey publicKey = factory.generatePublic(new X509EncodedKeySpec(pubDer));

        byte[] aad = KeyProtector.aadFor(AAD_PURPOSE, digest(pubDer));
        byte[] wrapped = read(encryptedPrivateFile);
        byte[] privDer = protector.unwrap(wrapped, aad);
        try {
            PrivateKey privateKey = factory.generatePrivate(new PKCS8EncodedKeySpec(privDer));
            verifyKeyPair(privateKey, publicKey);
            return new AdbKey(privateKey, publicKey);
        } finally {
            Arrays.fill(privDer, (byte) 0);
        }
    }

    private static AdbKey migrateLegacy(File legacyPrivateFile, File encryptedPrivateFile,
                                        File publicFile, KeyProtector protector) throws Exception {
        byte[] pubDer = read(publicFile);
        byte[] privDer = read(legacyPrivateFile);
        try {
            KeyFactory factory = KeyFactory.getInstance("RSA");
            PublicKey publicKey = factory.generatePublic(new X509EncodedKeySpec(pubDer));
            PrivateKey privateKey = factory.generatePrivate(new PKCS8EncodedKeySpec(privDer));
            verifyKeyPair(privateKey, publicKey);

            byte[] aad = KeyProtector.aadFor(AAD_PURPOSE, digest(pubDer));
            byte[] wrapped = protector.wrap(privDer, aad);
            KeyProtector.writeAtomic(encryptedPrivateFile, wrapped);

            byte[] onDisk = read(encryptedPrivateFile);
            byte[] unwrapped = protector.unwrap(onDisk, aad);
            if (!Arrays.equals(privDer, unwrapped)) {
                KeyProtector.wipeAndDelete(encryptedPrivateFile);
                throw new GeneralSecurityException("ADB key round-trip verification failed during migration");
            }
            Arrays.fill(unwrapped, (byte) 0);

            KeyProtector.wipeAndDelete(legacyPrivateFile);
            return new AdbKey(privateKey, publicKey);
        } finally {
            Arrays.fill(privDer, (byte) 0);
        }
    }

    private static void verifyKeyPair(PrivateKey privateKey, PublicKey publicKey)
            throws GeneralSecurityException {
        if (!(privateKey instanceof RSAPrivateKey) || !(publicKey instanceof RSAPublicKey)) {
            throw new GeneralSecurityException("ADB identity must be an RSA key pair");
        }
        BigInteger privMod = ((RSAPrivateKey) privateKey).getModulus();
        BigInteger pubMod = ((RSAPublicKey) publicKey).getModulus();
        if (!privMod.equals(pubMod)) {
            throw new GeneralSecurityException("ADB private key modulus does not match public key");
        }
    }

    public byte[] signToken(byte[] token) throws Exception {
        byte[] input = new byte[SHA1_DIGEST_INFO.length + token.length];
        System.arraycopy(SHA1_DIGEST_INFO, 0, input, 0, SHA1_DIGEST_INFO.length);
        System.arraycopy(token, 0, input, SHA1_DIGEST_INFO.length, token.length);
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, privateKey);
        return cipher.doFinal(input);
    }

    /** Android adb_keys format, including the trailing NUL expected on the wire. */
    public byte[] publicKeyPayload() {
        return (base64(publicKeyBlob()) + " " + NAME + "\0")
                .getBytes(StandardCharsets.US_ASCII);
    }

    public byte[] publicKeyBlob() {
        BigInteger modulus = publicKey.getModulus();
        int words = (modulus.bitLength() + 31) / 32;
        ByteBuffer buffer = ByteBuffer.allocate(4 + 4 + words * 4 * 2 + 4)
                .order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(words);

        BigInteger inverse = modulus.modInverse(BigInteger.ONE.shiftLeft(32));
        int n0inv = -inverse.intValue();
        buffer.putInt(n0inv);

        putLittleEndian(buffer, modulus, words * 4);
        putLittleEndian(buffer, BigInteger.ONE.shiftLeft((words * 32) * 2).mod(modulus),
                words * 4);
        buffer.putInt(publicKey.getPublicExponent().intValue());
        return buffer.array();
    }

    public String fingerprint() {
        return "SHA-256 " + digest(publicKey.getEncoded());
    }

    /** Standard base64 without padding breaks on the wire, so keep the '=' signs. */
    private static String base64(byte[] data) {
        final char[] alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
                .toCharArray();
        StringBuilder out = new StringBuilder((data.length + 2) / 3 * 4);
        for (int i = 0; i < data.length; i += 3) {
            int b0 = data[i] & 0xff;
            int b1 = i + 1 < data.length ? data[i + 1] & 0xff : 0;
            int b2 = i + 2 < data.length ? data[i + 2] & 0xff : 0;
            out.append(alphabet[b0 >>> 2]);
            out.append(alphabet[((b0 & 0x03) << 4) | (b1 >>> 4)]);
            out.append(i + 1 < data.length
                    ? alphabet[((b1 & 0x0f) << 2) | (b2 >>> 6)] : '=');
            out.append(i + 2 < data.length ? alphabet[b2 & 0x3f] : '=');
        }
        return out.toString();
    }

    private static void putLittleEndian(ByteBuffer buffer, BigInteger value, int bytes) {
        byte[] big = value.toByteArray();
        int start = 0;
        while (start < big.length - 1 && big[start] == 0) start++;
        int length = big.length - start;
        if (length > bytes) throw new IllegalArgumentException("RSA value too large");
        for (int i = 0; i < bytes; i++) {
            int index = start + length - 1 - i;
            buffer.put(index >= start ? big[index] : 0);
        }
    }

    private static String digest(byte[] data) {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder out = new StringBuilder();
            for (byte b : hash) out.append(String.format(java.util.Locale.US, "%02X", b));
            return out.toString();
        } catch (Exception e) {
            return "unavailable";
        }
    }

    private static byte[] read(File file) throws IOException {
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] data = new byte[(int) file.length()];
            int offset = 0;
            while (offset < data.length) {
                int read = input.read(data, offset, data.length - offset);
                if (read < 0) break;
                offset += read;
            }
            return data;
        }
    }

    static void write(File file, byte[] data) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(data);
        }
        //noinspection ResultOfMethodCallIgnored
        file.setReadable(false, false);
        //noinspection ResultOfMethodCallIgnored
        file.setReadable(true, true);
        //noinspection ResultOfMethodCallIgnored
        file.setWritable(false, false);
        //noinspection ResultOfMethodCallIgnored
        file.setWritable(true, true);
    }
}
