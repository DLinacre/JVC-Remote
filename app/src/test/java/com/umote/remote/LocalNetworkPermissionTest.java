package com.umote.remote;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.umote.remote.adb.AdbConnection;
import com.umote.remote.adb.AdbKey;
import com.umote.remote.ir.IrCodeDatabase;
import com.umote.remote.ir.IrProfile;
import com.umote.remote.ir.IrProtocols;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

public class LocalNetworkPermissionTest {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    @After
    public void restoreDefaultPermission() {
        LocalNetwork.setPermissionChecker(() -> true);
    }

    @Test
    public void deniedPermissionBlocksEveryLocalNetworkOperationImmediately() throws Exception {
        final AtomicBoolean granted = new AtomicBoolean(false);
        LocalNetwork.setPermissionChecker(granted::get);

        assertFalse(LocalNetwork.hasPermission());

        try {
            LocalNetwork.resolveLocal("192.168.1.10");
            fail("resolveLocal must fail when ACCESS_LOCAL_NETWORK is denied");
        } catch (LocalNetwork.PermissionDeniedException expected) {
            // expected
        }

        try {
            LanHttp.get("http://192.168.1.10:8060/query/device-info");
            fail("LanHttp.get must fail when ACCESS_LOCAL_NETWORK is denied");
        } catch (LocalNetwork.PermissionDeniedException expected) {
            // expected
        }

        try {
            LanWebSocket.connect("127.0.0.1", 8001, "/api/v2/", false, null,
                    CertStore.PinMode.REQUIRE_PIN, 1000, 1000);
            fail("LanWebSocket.connect must fail when ACCESS_LOCAL_NETWORK is denied");
        } catch (LocalNetwork.PermissionDeniedException expected) {
            // expected
        }

        assertFalse("Wake-on-LAN must refuse to send when permission is denied",
                WakeOnLan.send("AA:BB:CC:DD:EE:FF"));
        assertTrue("Roku discovery must return empty when permission is denied",
                RokuClient.discover(200).isEmpty());
        assertNull("Vestel probeAppUrl must return null when permission is denied",
                VestelClient.probeAppUrl("192.168.1.10"));

        KeyProtector protector = KeyProtector.JceAesGcmProtector.randomForTesting();
        CertStore certStore = new CertStore(tmp.newFolder("certs"), protector, CertStore.inMemoryPinStorage());
        SecureTokenStore tokenStore = new SecureTokenStore(tmp.newFolder("tokens"), protector);

        SamsungTizenClient samsung = new SamsungTizenClient(certStore, tokenStore);
        samsung.configure("127.0.0.1", 8001, false);
        assertFalse(samsung.connectOrPair(true));
        assertFalse(samsung.sendAction("vol_up"));
        assertFalse(samsung.sendText("hello"));
        assertFalse(samsung.launchApp("netflix"));

        LgWebOsClient lg = new LgWebOsClient(certStore, tokenStore);
        lg.configure("127.0.0.1", 3000, false);
        assertFalse(lg.connectOrPair(true));
        assertFalse(lg.sendAction("vol_up"));
        assertFalse(lg.sendText("hello"));
        assertFalse(lg.launchApp("netflix"));
        assertFalse(lg.movePointer(5, 5));
        assertFalse(lg.clickPointer());

        SonyBraviaClient sony = new SonyBraviaClient(tokenStore);
        sony.configure("127.0.0.1", 80);
        sony.savePsk("0000");
        assertFalse(sony.sendAction("vol_up"));
        assertFalse(sony.sendText("hello"));
        assertFalse(sony.launchApp("netflix"));

        AdbConnection adb = new AdbConnection("127.0.0.1", 5555, AdbKey.generate());
        try {
            adb.connect();
            fail("AdbConnection.connect must fail when permission is denied");
        } catch (LocalNetwork.PermissionDeniedException expected) {
            // expected
        }
    }

    @Test
    public void infraredRemainsCompletelyFunctionalWhenLocalNetworkPermissionIsDenied() {
        LocalNetwork.setPermissionChecker(() -> false);
        assertFalse(LocalNetwork.hasPermission());

        IrProfile profile = IrCodeDatabase.byId("jvc_16bit_0x03");
        assertNotNull(profile);
        assertTrue(profile.supports("vol_up"));
        int[] pattern = IrProtocols.encode(profile, "vol_up");
        assertNotNull(pattern);
        assertTrue(pattern.length > 10);
        assertEquals(37900, IrProtocols.carrierFor(profile, "vol_up"));
    }

    private static void assertEquals(int expected, int actual) {
        org.junit.Assert.assertEquals(expected, actual);
    }
}
