package com.umote.remote;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.umote.remote.adb.AdbKey;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;

public class CertStoreMigrationTest {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void freshInstallWritesEncryptedKeyAndNeverWritesPlaintextKey() throws Exception {
        File dir = tmp.newFolder("fresh");
        KeyProtector protector = KeyProtector.JceAesGcmProtector.randomForTesting();
        CertStore.PinStorage pins = CertStore.inMemoryPinStorage();

        CertStore store = new CertStore(dir, protector, pins);
        store.ensure();

        assertTrue(new File(dir, CertStore.CERT_FILE).isFile());
        assertTrue(new File(dir, CertStore.ENCRYPTED_KEY_FILE).isFile());
        assertFalse("Plaintext private key must never be created on fresh install",
                new File(dir, CertStore.LEGACY_KEY_FILE).exists());
        assertTrue(store.isKeystoreMigrated());
        assertFalse(store.hasLegacyPlaintextKeyOnDisk());

        String fp1 = store.clientCertificateFingerprint();
        BigInteger mod1 = CertStore.modulusOf(store.getCertificate());

        // Re-opening with the same KeyProtector loads the exact same identity
        CertStore reopened = new CertStore(dir, protector, pins);
        reopened.ensure();
        assertEquals(fp1, reopened.clientCertificateFingerprint());
        assertEquals(mod1, CertStore.modulusOf(reopened.getCertificate()));
    }

    @Test
    public void legacyPlaintextPemKeyIsMigratedInPlacePreservingCertAndPins() throws Exception {
        File dir = tmp.newFolder("legacy");
        KeyProtector protector = KeyProtector.JceAesGcmProtector.randomForTesting();
        CertStore.PinStorage pins = CertStore.inMemoryPinStorage();

        // Generate a certificate + key using a helper store, then write the key as legacy PEM
        File seedDir = tmp.newFolder("seed");
        CertStore seed = new CertStore(seedDir, protector, CertStore.inMemoryPinStorage());
        seed.ensure();
        X509Certificate origCert = seed.getCertificate();
        PrivateKey origKey = seed.getPrivateKey();
        String origFp = CertStore.fingerprint(origCert);

        CertStore.writePem(new File(dir, CertStore.CERT_FILE), "CERTIFICATE", origCert.getEncoded());
        CertStore.writePem(new File(dir, CertStore.LEGACY_KEY_FILE), "PRIVATE KEY", origKey.getEncoded());
        pins.put("192.168.1.50:6466", "abcd1234");
        pins.put("192.168.1.50:6467", "abcd1234");

        assertTrue(new File(dir, CertStore.LEGACY_KEY_FILE).isFile());
        assertFalse(new File(dir, CertStore.ENCRYPTED_KEY_FILE).exists());

        CertStore migrated = new CertStore(dir, protector, pins);
        migrated.ensure();

        assertTrue("Encrypted key file must exist after migration",
                new File(dir, CertStore.ENCRYPTED_KEY_FILE).isFile());
        assertFalse("Legacy plaintext PEM key must be wiped and deleted after migration",
                new File(dir, CertStore.LEGACY_KEY_FILE).exists());
        assertEquals("Certificate fingerprint must be preserved across migration",
                origFp, migrated.clientCertificateFingerprint());
        assertArrayEquals("Private key PKCS#8 bytes must be identical after migration",
                origKey.getEncoded(), migrated.getPrivateKey().getEncoded());
        assertEquals("Existing paired TV pins must be preserved",
                "abcd1234", migrated.pinnedFingerprint("192.168.1.50", 6466));
    }

    @Test
    public void interruptedMigrationRecoversFromRemainingLegacyKeyWithoutLosingIdentity() throws Exception {
        File dir = tmp.newFolder("interrupted");
        KeyProtector protector = KeyProtector.JceAesGcmProtector.randomForTesting();
        CertStore.PinStorage pins = CertStore.inMemoryPinStorage();

        File seedDir = tmp.newFolder("seed2");
        CertStore seed = new CertStore(seedDir, protector, CertStore.inMemoryPinStorage());
        seed.ensure();
        X509Certificate origCert = seed.getCertificate();
        PrivateKey origKey = seed.getPrivateKey();

        CertStore.writePem(new File(dir, CertStore.CERT_FILE), "CERTIFICATE", origCert.getEncoded());
        CertStore.writePem(new File(dir, CertStore.LEGACY_KEY_FILE), "PRIVATE KEY", origKey.getEncoded());
        // Simulate a crashed migration that left a truncated .enc file and a .tmp file on disk
        try (FileOutputStream fos = new FileOutputStream(new File(dir, CertStore.ENCRYPTED_KEY_FILE))) {
            fos.write(new byte[]{1, 2, 3, 4});
        }
        try (FileOutputStream fos = new FileOutputStream(new File(dir, CertStore.ENCRYPTED_KEY_FILE + ".tmp"))) {
            fos.write(new byte[]{9, 9});
        }

        CertStore recovered = new CertStore(dir, protector, pins);
        recovered.ensure();

        assertTrue(recovered.isKeystoreMigrated());
        assertFalse(new File(dir, CertStore.LEGACY_KEY_FILE).exists());
        assertFalse(new File(dir, CertStore.ENCRYPTED_KEY_FILE + ".tmp").exists());
        assertEquals(CertStore.fingerprint(origCert), recovered.clientCertificateFingerprint());
    }

    @Test
    public void failedProtectorDuringMigrationLeavesLegacyPlaintextKeyIntact() throws Exception {
        File dir = tmp.newFolder("failing_protector");
        KeyProtector goodProtector = KeyProtector.JceAesGcmProtector.randomForTesting();
        File seedDir = tmp.newFolder("seed3");
        CertStore seed = new CertStore(seedDir, goodProtector, CertStore.inMemoryPinStorage());
        seed.ensure();

        CertStore.writePem(new File(dir, CertStore.CERT_FILE), "CERTIFICATE",
                seed.getCertificate().getEncoded());
        CertStore.writePem(new File(dir, CertStore.LEGACY_KEY_FILE), "PRIVATE KEY",
                seed.getPrivateKey().getEncoded());

        KeyProtector brokenProtector = new KeyProtector() {
            @Override
            public byte[] wrap(byte[] plaintext, byte[] associatedData) throws GeneralSecurityException {
                throw new GeneralSecurityException("Simulated Keystore hardware failure");
            }

            @Override
            public byte[] unwrap(byte[] wrappedBlob, byte[] associatedData) throws GeneralSecurityException {
                throw new GeneralSecurityException("Simulated Keystore hardware failure");
            }
        };

        CertStore failingStore = new CertStore(dir, brokenProtector, CertStore.inMemoryPinStorage());
        try {
            failingStore.ensure();
            fail("Expected migration to fail when KeyProtector fails");
        } catch (GeneralSecurityException expected) {
            // expected
        }

        assertTrue("Legacy key must remain intact if migration fails before completion",
                new File(dir, CertStore.LEGACY_KEY_FILE).isFile());
    }

    @Test
    public void corruptedEncryptedKeyFailsClosedAndAllowsExplicitRecovery() throws Exception {
        File dir = tmp.newFolder("corrupt");
        KeyProtector protector = KeyProtector.JceAesGcmProtector.randomForTesting();
        CertStore.PinStorage pins = CertStore.inMemoryPinStorage();
        pins.put("192.168.1.77:6466", "pinned-tv-fingerprint");

        CertStore store = new CertStore(dir, protector, pins);
        store.ensure();
        String originalFp = store.clientCertificateFingerprint();

        // Corrupt the encrypted key file on disk
        File encFile = new File(dir, CertStore.ENCRYPTED_KEY_FILE);
        byte[] bytes = KeyProtector.readAll(encFile);
        bytes[bytes.length - 1] ^= 0x55;
        try (FileOutputStream fos = new FileOutputStream(encFile)) {
            fos.write(bytes);
        }

        CertStore reopened = new CertStore(dir, protector, pins);
        try {
            reopened.ensure();
            fail("Corrupted encrypted key must fail closed rather than silently regenerating");
        } catch (Exception expected) {
            assertEquals("Pins must not be wiped on read failure",
                    "pinned-tv-fingerprint", reopened.pinnedFingerprint("192.168.1.77", 6466));
        }

        // Explicit recovery generates a clean Keystore-protected identity
        reopened.recoverFromCorruption();
        assertTrue(reopened.isKeystoreMigrated());
        assertNotNull(reopened.getCertificate());
        assertFalse(originalFp.equals(reopened.clientCertificateFingerprint()));
    }

    @Test
    public void fireTvAdbKeyMigratesLegacyPk8ToEncryptedWithoutChangingPublicKey() throws Exception {
        File dir = tmp.newFolder("adb");
        KeyProtector protector = KeyProtector.JceAesGcmProtector.randomForTesting();

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair pair = kpg.generateKeyPair();
        AdbKey original = new AdbKey(pair.getPrivate(), pair.getPublic());

        File legacyPriv = new File(dir, "adb_key.pk8");
        File pubFile = new File(dir, "adb_key.pub");
        try (FileOutputStream fos = new FileOutputStream(legacyPriv)) {
            fos.write(pair.getPrivate().getEncoded());
        }
        try (FileOutputStream fos = new FileOutputStream(pubFile)) {
            fos.write(pair.getPublic().getEncoded());
        }

        byte[] token = new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20};
        byte[] expectedSig = original.signToken(token);

        AdbKey migrated = AdbKey.loadOrCreate(dir, protector);
        assertFalse("Legacy plaintext adb_key.pk8 must be wiped after migration", legacyPriv.exists());
        assertTrue("Encrypted adb_key.pk8.enc must exist", new File(dir, "adb_key.pk8.enc").isFile());
        assertArrayEquals(original.publicKeyPayload(), migrated.publicKeyPayload());
        assertArrayEquals(expectedSig, migrated.signToken(token));
    }

    @Test
    public void secureTokenStoreEncryptsSecretsAndBindsToHostAndKind() {
        File dir = new File(tmp.getRoot(), "tokens_test");
        KeyProtector protector = KeyProtector.JceAesGcmProtector.randomForTesting();
        SecureTokenStore store = new SecureTokenStore(dir, protector);

        assertTrue(store.saveSecret(SamsungTizenClient.SECRET_KIND, "192.168.1.25", "tok-998877"));
        assertTrue(store.saveSecret(LgWebOsClient.SECRET_KIND, "192.168.1.26", "lg-key-1122"));
        assertTrue(store.saveSecret(SonyBraviaClient.SECRET_KIND, "192.168.1.27", "psk-secret-42"));

        assertEquals("tok-998877", store.loadSecret(SamsungTizenClient.SECRET_KIND, "192.168.1.25"));
        assertEquals("lg-key-1122", store.loadSecret(LgWebOsClient.SECRET_KIND, "192.168.1.26"));
        assertEquals("psk-secret-42", store.loadSecret(SonyBraviaClient.SECRET_KIND, "192.168.1.27"));
        assertNull(store.loadSecret(SamsungTizenClient.SECRET_KIND, "192.168.1.26"));

        store.clearSecret(SonyBraviaClient.SECRET_KIND, "192.168.1.27");
        assertFalse(store.hasSecret(SonyBraviaClient.SECRET_KIND, "192.168.1.27"));
    }
}
