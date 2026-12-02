package com.umote.remote;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Protects sensitive local credentials (Android TV client private key, Fire TV
 * ADB private key, Samsung/LG pairing tokens, and Sony BRAVIA Pre-Shared Keys)
 * at rest using a non-exportable 256-bit AES-GCM key inside AndroidKeyStore.
 *
 * Why AES-GCM wrapping of PKCS#8 instead of replacing the RSA keypair:
 *  1. Existing paired Android TVs and Fire TVs authenticate U-Mote by its exact
 *     RSA public key / X.509 certificate. Generating a new keypair in
 *     AndroidKeyStore would invalidate every paired television.
 *  2. Importing a pre-existing raw RSA private key into AndroidKeyStore and
 *     subsequently re-exporting it into a per-connection PKCS12 KeyStore for
 *     KeyManagerFactory fails on Android because AndroidKeyStore keys return
 *     null from getEncoded(). Wrapping the PKCS#8 DER bytes with a
 *     non-exportable AndroidKeyStore AES-256-GCM SecretKey preserves the exact
 *     certificate and RSA identity while ensuring the private key is never
 *     stored in plaintext on disk.
 *
 * Envelope format:
 *   magic (4 bytes: 'U', 'M', 'K', 1)
 *   ivLength (1 byte: 12)
 *   iv (12 bytes)
 *   ciphertext + 128-bit GCM authentication tag
 */
public interface KeyProtector {

    byte[] wrap(byte[] plaintext, byte[] associatedData) throws GeneralSecurityException;

    byte[] unwrap(byte[] wrappedBlob, byte[] associatedData) throws GeneralSecurityException;

    /** Default production protector backed by AndroidKeyStore AES-256-GCM. */
    final class AndroidKeystoreProtector implements KeyProtector {

        public static final String DEFAULT_ALIAS = "umote_master_aes_gcm_v1";
        private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
        private static final String TRANSFORMATION = "AES/GCM/NoPadding";
        private static final byte[] MAGIC = new byte[]{'U', 'M', 'K', 1};
        private static final int GCM_TAG_BITS = 128;

        private final String alias;

        public AndroidKeystoreProtector() {
            this(DEFAULT_ALIAS);
        }

        public AndroidKeystoreProtector(String alias) {
            this.alias = alias;
        }

        private synchronized SecretKey getOrCreateSecretKey() throws GeneralSecurityException {
            try {
                KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE);
                ks.load(null);
                KeyStore.Entry existing = ks.getEntry(alias, null);
                if (existing instanceof KeyStore.SecretKeyEntry) {
                    return ((KeyStore.SecretKeyEntry) existing).getSecretKey();
                }
                KeyGenerator kg = KeyGenerator.getInstance(
                        KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
                KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                        alias,
                        KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .setRandomizedEncryptionRequired(true)
                        .build();
                kg.init(spec);
                return kg.generateKey();
            } catch (IOException e) {
                throw new GeneralSecurityException("Failed to initialize AndroidKeyStore", e);
            }
        }

        @Override
        public byte[] wrap(byte[] plaintext, byte[] associatedData) throws GeneralSecurityException {
            if (plaintext == null || plaintext.length == 0) {
                throw new GeneralSecurityException("Refusing to wrap empty key material");
            }
            SecretKey key = getOrCreateSecretKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            if (associatedData != null && associatedData.length > 0) {
                cipher.updateAAD(associatedData);
            }
            byte[] iv = cipher.getIV();
            if (iv == null || iv.length < 12 || iv.length > 16) {
                throw new GeneralSecurityException("Unexpected GCM IV length");
            }
            byte[] ciphertext = cipher.doFinal(plaintext);
            ByteBuffer out = ByteBuffer.allocate(MAGIC.length + 1 + iv.length + ciphertext.length);
            out.put(MAGIC);
            out.put((byte) iv.length);
            out.put(iv);
            out.put(ciphertext);
            return out.array();
        }

        @Override
        public byte[] unwrap(byte[] wrappedBlob, byte[] associatedData) throws GeneralSecurityException {
            return unwrapWithKey(getOrCreateSecretKey(), wrappedBlob, associatedData);
        }

        static byte[] unwrapWithKey(SecretKey key, byte[] wrappedBlob, byte[] associatedData)
                throws GeneralSecurityException {
            if (wrappedBlob == null || wrappedBlob.length < MAGIC.length + 1 + 12 + 16) {
                throw new GeneralSecurityException("Encrypted key envelope is truncated or corrupt");
            }
            for (int i = 0; i < MAGIC.length; i++) {
                if (wrappedBlob[i] != MAGIC[i]) {
                    throw new GeneralSecurityException("Unrecognised encrypted key header");
                }
            }
            int ivLen = wrappedBlob[MAGIC.length] & 0xff;
            int headerLen = MAGIC.length + 1 + ivLen;
            if (ivLen < 12 || ivLen > 16 || wrappedBlob.length < headerLen + 16) {
                throw new GeneralSecurityException("Invalid GCM IV length in encrypted key envelope");
            }
            byte[] iv = Arrays.copyOfRange(wrappedBlob, MAGIC.length + 1, headerLen);
            byte[] ciphertext = Arrays.copyOfRange(wrappedBlob, headerLen, wrappedBlob.length);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            if (associatedData != null && associatedData.length > 0) {
                cipher.updateAAD(associatedData);
            }
            return cipher.doFinal(ciphertext);
        }
    }

    /**
     * In-memory JCE AES-256-GCM implementation using the exact same envelope
     * format, used in JVM unit tests where AndroidKeyStore is not mounted.
     */
    final class JceAesGcmProtector implements KeyProtector {

        private static final byte[] MAGIC = new byte[]{'U', 'M', 'K', 1};
        private static final int GCM_TAG_BITS = 128;

        private final SecretKey key;
        private final SecureRandom random = new SecureRandom();

        public JceAesGcmProtector(byte[] keyBytes32) {
            if (keyBytes32 == null || keyBytes32.length != 32) {
                throw new IllegalArgumentException("Expected 256-bit (32-byte) AES key");
            }
            this.key = new SecretKeySpec(keyBytes32, "AES");
        }

        public static JceAesGcmProtector randomForTesting() {
            byte[] raw = new byte[32];
            new SecureRandom().nextBytes(raw);
            return new JceAesGcmProtector(raw);
        }

        @Override
        public byte[] wrap(byte[] plaintext, byte[] associatedData) throws GeneralSecurityException {
            if (plaintext == null || plaintext.length == 0) {
                throw new GeneralSecurityException("Refusing to wrap empty key material");
            }
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            if (associatedData != null && associatedData.length > 0) {
                cipher.updateAAD(associatedData);
            }
            byte[] ciphertext = cipher.doFinal(plaintext);
            ByteBuffer out = ByteBuffer.allocate(MAGIC.length + 1 + iv.length + ciphertext.length);
            out.put(MAGIC);
            out.put((byte) iv.length);
            out.put(iv);
            out.put(ciphertext);
            return out.array();
        }

        @Override
        public byte[] unwrap(byte[] wrappedBlob, byte[] associatedData) throws GeneralSecurityException {
            return AndroidKeystoreProtector.unwrapWithKey(key, wrappedBlob, associatedData);
        }
    }

    /** Atomically writes encrypted bytes via a temporary file with fsync. */
    static void writeAtomic(File target, byte[] data) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        File tmp = new File(parent, target.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(data);
            fos.flush();
            try {
                fos.getFD().sync();
            } catch (IOException ignored) {
                // Some filesystems do not support fsync; stream flush still succeeded.
            }
        }
        setOwnerOnlyPermissions(tmp);
        if (target.exists() && !target.delete()) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("Could not replace existing key file " + target.getName());
        }
        if (!tmp.renameTo(target)) {
            try (FileOutputStream fos = new FileOutputStream(target)) {
                fos.write(data);
                fos.flush();
            } finally {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
        setOwnerOnlyPermissions(target);
    }

    /** Overwrites a legacy plaintext key file with zeros before unlinking it. */
    static void wipeAndDelete(File plaintextFile) {
        if (plaintextFile == null || !plaintextFile.exists()) return;
        long len = plaintextFile.length();
        if (len > 0 && len <= 64 * 1024) {
            byte[] zeros = new byte[(int) len];
            try (FileOutputStream fos = new FileOutputStream(plaintextFile)) {
                fos.write(zeros);
                fos.flush();
                try {
                    fos.getFD().sync();
                } catch (IOException ignored) { }
            } catch (IOException ignored) { }
        }
        //noinspection ResultOfMethodCallIgnored
        plaintextFile.delete();
    }

    static byte[] readAll(File file) throws IOException {
        if (file == null || !file.isFile()) {
            throw new IOException("Missing file");
        }
        long length = file.length();
        if (length < 0 || length > 256 * 1024) {
            throw new IOException("Invalid key file length");
        }
        byte[] data = new byte[(int) length];
        try (FileInputStream fis = new FileInputStream(file)) {
            int offset = 0;
            while (offset < data.length) {
                int read = fis.read(data, offset, data.length - offset);
                if (read < 0) break;
                offset += read;
            }
            if (offset != data.length) {
                throw new IOException("Short read on key file");
            }
        }
        return data;
    }

    static byte[] aadFor(String purpose, String identifier) {
        return ("umote-v1:" + purpose + ":" + (identifier == null ? "" : identifier))
                .getBytes(StandardCharsets.UTF_8);
    }

    static void setOwnerOnlyPermissions(File file) {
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
