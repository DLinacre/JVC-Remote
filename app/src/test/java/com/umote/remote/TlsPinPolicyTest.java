package com.umote.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TlsPinPolicyTest {

    private static final int API = 6466;

    @Test
    public void unpairedRemoteConnectionFailsClosed() {
        assertEquals(TlsPinPolicy.Decision.REJECT_UNPAIRED,
                TlsPinPolicy.evaluate(null, null, "aa", API, API, false));
    }

    @Test
    public void pairingHandshakeNeverPersistsBeforeSuccess() {
        assertEquals(TlsPinPolicy.Decision.ACCEPT_PENDING_PIN,
                TlsPinPolicy.evaluate(null, null, "aa", 6467, API, true));
    }

    @Test
    public void pairingAgainstChangedCertificateRequiresForget() {
        assertEquals(TlsPinPolicy.Decision.REJECT_CHANGED,
                TlsPinPolicy.evaluate("aa", "aa", "bb", 6467, API, true));
        assertTrue(TlsPinPolicy.message(TlsPinPolicy.Decision.REJECT_CHANGED, "TV")
                .contains("Forget"));
    }

    @Test
    public void matchingRemotePinIsAcceptedAndMismatchFails() {
        assertEquals(TlsPinPolicy.Decision.ACCEPT,
                TlsPinPolicy.evaluate("aa", "aa", "aa", API, API, false));
        assertEquals(TlsPinPolicy.Decision.REJECT_CHANGED,
                TlsPinPolicy.evaluate("aa", "aa", "bb", API, API, false));
    }

    @Test
    public void remotePortCanOnlyBePinnedToThePostPairingIdentity() {
        assertEquals(TlsPinPolicy.Decision.ACCEPT_AND_PIN,
                TlsPinPolicy.evaluate(null, "aa", "aa", API, API, false));
        assertEquals(TlsPinPolicy.Decision.REJECT_UNPAIRED,
                TlsPinPolicy.evaluate(null, "aa", "bb", API, API, false));
        assertEquals(TlsPinPolicy.Decision.REJECT_UNPAIRED,
                TlsPinPolicy.evaluate(null, "aa", "aa", 6467, API, false));
    }

    @Test
    public void emptyCertificateIsNeverTrusted() {
        assertEquals(TlsPinPolicy.Decision.REJECT_UNPAIRED,
                TlsPinPolicy.evaluate(null, null, "", 6467, API, true));
        assertNotNull(TlsPinPolicy.message(TlsPinPolicy.Decision.REJECT_UNPAIRED, "TV"));
    }
}
