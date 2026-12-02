package com.umote.remote;

import com.umote.remote.adb.AdbConnection;
import com.umote.remote.adb.AdbKey;
import com.umote.remote.adb.AdbProtocol;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Targeted regression test suite covering Phases 2–7 of the U-Mote regression repair.
 */
public class RegressionInvestigationTest {

    @Before
    public void setUp() {
        LocalNetwork.setPermissionChecker(() -> true);
    }

    @After
    public void tearDown() {
        LocalNetwork.setPermissionChecker(() -> true);
    }

    // ---------------- Phase 2: Setup Wizard Persistence & Migration ----------------

    @Test
    public void setupWizardRespectsLegacyFirstRunAndSavedConfiguration() {
        // Fresh unconfigured install -> wizard should NOT be skipped
        assertFalse(MainActivity.shouldSkipFirstRunSetup(false, false, null, 0, null));
        assertFalse(MainActivity.shouldSkipFirstRunSetup(false, false, "", 0, "none"));
        assertFalse(MainActivity.shouldSkipFirstRunSetup(false, false, null, 0, "jvc_16bit_0x0f"));

        // Legacy v2.2.1 first_run_done == true -> wizard MUST be skipped
        assertTrue(MainActivity.shouldSkipFirstRunSetup(true, false, null, 0, null));

        // v2.3.3+ setup_wizard_v233_done == true -> wizard MUST be skipped (even with 0 saved TVs)
        assertTrue(MainActivity.shouldSkipFirstRunSetup(false, true, null, 0, null));

        // Saved Wi-Fi host -> wizard MUST be skipped
        assertTrue(MainActivity.shouldSkipFirstRunSetup(false, false, "192.168.1.50", 0, null));

        // Saved DeviceStore entry -> wizard MUST be skipped
        assertTrue(MainActivity.shouldSkipFirstRunSetup(false, false, null, 1, null));

        // Valid IR profile selected -> wizard MUST be skipped
        assertTrue(MainActivity.shouldSkipFirstRunSetup(false, false, null, 0, "jvc_16bit_0x03"));
        assertTrue(MainActivity.shouldSkipFirstRunSetup(false, false, null, 0, "Samsung_UE40J5"));
    }

    // ---------------- Phase 3: Connection State Model ----------------

    @Test
    public void connectionStateExposesAllSevenRequiredStates() {
        assertEquals("Disconnected", NetworkController.ConnectionState.DISCONNECTED.label);
        assertEquals("Connecting", NetworkController.ConnectionState.CONNECTING.label);
        assertEquals("Pairing required", NetworkController.ConnectionState.PAIRING_REQUIRED.label);
        assertEquals("Connected", NetworkController.ConnectionState.CONNECTED.label);
        assertEquals("Connection lost", NetworkController.ConnectionState.CONNECTION_LOST.label);
        assertEquals("Reconnecting", NetworkController.ConnectionState.RECONNECTING.label);
        assertEquals("Failed", NetworkController.ConnectionState.FAILED.label);
    }

    @Test
    public void fireTvClientIsNeverConsideredConnectedJustBecauseInstanceExists() throws Exception {
        AdbKey key = AdbKey.generate();
        FireTvClient client = new FireTvClient("127.0.0.1", 5555, key);
        assertFalse("Unconnected FireTvClient must not report connected", client.isConnected());
        assertEquals(NetworkController.ConnectionState.DISCONNECTED, client.connectionState());
    }

    // ---------------- Phase 4: Fire TV Button Control & Shell Completion ----------------

    @Test
    public void fireTvConnectDisconnectAndAllButtonsSendExactKeycodeWithoutVolumeCrossTalk() throws Exception {
        AdbKey key = AdbKey.generate();
        final List<String> receivedCommands = new CopyOnWriteArrayList<>();
        final List<NetworkController.ConnectionState> observedStates = new CopyOnWriteArrayList<>();

        try (ServerSocket server = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))) {
            Thread serverThread = new Thread(() -> {
                try (Socket clientSocket = server.accept()) {
                    InputStream in = clientSocket.getInputStream();
                    OutputStream out = clientSocket.getOutputStream();

                    // 1. Handshake: CNXN -> AUTH(TOKEN) -> AUTH(SIGNATURE) -> CNXN
                    AdbProtocol.Packet cnxn = AdbProtocol.read(in);
                    assertEquals(AdbProtocol.A_CNXN, cnxn.command);
                    AdbProtocol.write(out, AdbProtocol.A_AUTH, AdbProtocol.AUTH_TOKEN, 0, new byte[20]);
                    AdbProtocol.Packet authSig = AdbProtocol.read(in);
                    assertEquals(AdbProtocol.A_AUTH, authSig.command);
                    byte[] banner = "device::ro.product.model=AFTGAZL;\0".getBytes(StandardCharsets.UTF_8);
                    AdbProtocol.write(out, AdbProtocol.A_CNXN, AdbProtocol.VERSION, AdbProtocol.MAX_DATA, banner);

                    // 2. Serve shell streams with proper A_OKAY + A_WRTE(__UMOTE_EXIT:0__) + A_CLSE
                    int remoteStreamId = 100;
                    while (!clientSocket.isClosed()) {
                        AdbProtocol.Packet pkt;
                        try {
                            pkt = AdbProtocol.read(in);
                        } catch (Exception e) {
                            break;
                        }
                        if (pkt.command == AdbProtocol.A_OPEN) {
                            String service = pkt.dataString();
                            receivedCommands.add(service);
                            int localId = pkt.arg0;
                            int remId = remoteStreamId++;
                            AdbProtocol.write(out, AdbProtocol.A_OKAY, remId, localId, new byte[0]);
                            byte[] exitPayload = (AdbConnection.EXIT_MARKER_PREFIX + "0"
                                    + AdbConnection.EXIT_MARKER_SUFFIX + "\n").getBytes(StandardCharsets.UTF_8);
                            AdbProtocol.write(out, AdbProtocol.A_WRTE, remId, localId, exitPayload);
                            AdbProtocol.read(in); // client A_OKAY
                            AdbProtocol.write(out, AdbProtocol.A_CLSE, remId, localId, new byte[0]);
                            AdbProtocol.read(in); // client A_CLSE
                        }
                    }
                } catch (Exception ignored) { }
            });
            serverThread.setDaemon(true);
            serverThread.start();

            FireTvClient client = new FireTvClient("127.0.0.1", server.getLocalPort(), key);
            client.setStateListener((st, msg) -> observedStates.add(st));

            assertTrue(client.connect());
            assertTrue(client.isConnected());
            assertEquals(NetworkController.ConnectionState.CONNECTED, client.connectionState());
            assertTrue(observedStates.contains(NetworkController.ConnectionState.CONNECTING));
            assertTrue(observedStates.contains(NetworkController.ConnectionState.CONNECTED));

            // Press EVERY remote button in RemoteActions.MAIN and verify exact command
            for (String action : RemoteActions.MAIN) {
                receivedCommands.clear();
                boolean ok;
                if (RemoteActions.isAppShortcut(action)) {
                    ok = client.launchApp(action);
                } else {
                    ok = client.sendKey(action);
                }
                assertTrue("Action must succeed on Fire TV: " + action, ok);
                assertEquals("Action must open exactly 1 shell command: " + action,
                        1, receivedCommands.size());
                String sent = receivedCommands.get(0);
                if ("vol_up".equals(action)) {
                    assertTrue(sent.contains("input keyevent 24"));
                    assertFalse(sent.contains("input keyevent 25"));
                } else if ("vol_down".equals(action)) {
                    assertTrue(sent.contains("input keyevent 25"));
                    assertFalse(sent.contains("input keyevent 24"));
                } else {
                    assertFalse("Non-volume action '" + action + "' must NEVER send keyevent 24: " + sent,
                            sent.contains("input keyevent 24"));
                    assertFalse("Non-volume action '" + action + "' must NEVER send keyevent 25: " + sent,
                            sent.contains("input keyevent 25"));
                    assertFalse("Non-volume action '" + action + "' must NEVER invoke media volume: " + sent,
                            sent.contains("media volume"));
                    if (!RemoteActions.isAppShortcut(action)) {
                        Integer expectedCode = FireTvClient.keycodes().get(action);
                        assertNotNull("Missing keycode for " + action, expectedCode);
                        assertTrue("Expected keyevent " + expectedCode + " for " + action + " in " + sent,
                                sent.contains("input keyevent " + expectedCode));
                    }
                }
            }

            // Disconnect must immediately clear connected state (no stale everConnected)
            client.disconnect();
            assertFalse("Disconnected FireTvClient must report isConnected() == false",
                    client.isConnected());
            assertEquals(NetworkController.ConnectionState.DISCONNECTED, client.connectionState());
        }
    }

    @Test
    public void adbTransportAckWithoutExitMarkerIsRejectedAndNonZeroExitCodeFails() throws Exception {
        AdbKey key = AdbKey.generate();

        // 1. Transport A_OKAY + A_CLSE without exit marker must fail
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            Thread t = new Thread(() -> {
                try (Socket s = server.accept()) {
                    InputStream in = s.getInputStream();
                    OutputStream out = s.getOutputStream();
                    AdbProtocol.read(in); // CNXN
                    AdbProtocol.write(out, AdbProtocol.A_CNXN, AdbProtocol.VERSION, AdbProtocol.MAX_DATA,
                            "device::ro.product.model=AFTKRT;\0".getBytes(StandardCharsets.UTF_8));
                    // First command: only send A_OKAY then A_CLSE without exit status marker
                    AdbProtocol.Packet open1 = AdbProtocol.read(in);
                    AdbProtocol.write(out, AdbProtocol.A_OKAY, 1, open1.arg0, new byte[0]);
                    AdbProtocol.write(out, AdbProtocol.A_CLSE, 1, open1.arg0, new byte[0]);
                    AdbProtocol.read(in); // A_CLSE

                    // Second command: send non-zero exit status (__UMOTE_EXIT:127__)
                    AdbProtocol.Packet open2 = AdbProtocol.read(in);
                    AdbProtocol.write(out, AdbProtocol.A_OKAY, 2, open2.arg0, new byte[0]);
                    byte[] failOut = ("/system/bin/sh: input: not found\n"
                            + AdbConnection.EXIT_MARKER_PREFIX + "127"
                            + AdbConnection.EXIT_MARKER_SUFFIX + "\n").getBytes(StandardCharsets.UTF_8);
                    AdbProtocol.write(out, AdbProtocol.A_WRTE, 2, open2.arg0, failOut);
                    AdbProtocol.read(in); // A_OKAY
                    AdbProtocol.write(out, AdbProtocol.A_CLSE, 2, open2.arg0, new byte[0]);
                    AdbProtocol.read(in); // A_CLSE
                } catch (Exception ignored) { }
            });
            t.setDaemon(true);
            t.start();

            FireTvClient client = new FireTvClient("127.0.0.1", server.getLocalPort(), key);
            assertTrue(client.connect());

            assertFalse("Transport ACK without shell exit status must not be treated as success",
                    client.sendKey("ok"));
            assertFalse("Non-zero shell exit code must be reported as failure",
                    client.sendKey("home"));
            assertTrue(client.failureHint().contains("127"));
        }
    }

    @Test
    public void shellCommandTimeoutDoesNotRetryOrDuplicateKeyExecution() throws Exception {
        AdbKey key = AdbKey.generate();
        final AtomicInteger openCount = new AtomicInteger(0);

        try (ServerSocket server = new ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))) {
            Thread t = new Thread(() -> {
                try (Socket s = server.accept()) {
                    InputStream in = s.getInputStream();
                    OutputStream out = s.getOutputStream();
                    AdbProtocol.read(in); // CNXN
                    AdbProtocol.write(out, AdbProtocol.A_CNXN, AdbProtocol.VERSION, AdbProtocol.MAX_DATA,
                            "device::ro.product.model=AFTGAZL;\0".getBytes(StandardCharsets.UTF_8));
                    AdbProtocol.Packet open = AdbProtocol.read(in);
                    if (open.command == AdbProtocol.A_OPEN) {
                        openCount.incrementAndGet();
                        // Send transport ACK (A_OKAY) and then stall past readTimeoutMs
                        AdbProtocol.write(out, AdbProtocol.A_OKAY, 1, open.arg0, new byte[0]);
                        Thread.sleep(600);
                    }
                } catch (Exception ignored) { }
            });
            t.setDaemon(true);
            t.start();

            FireTvClient client = new FireTvClient("127.0.0.1", server.getLocalPort(), key);
            client.setTimeoutsForTest(300, 150, 300);
            assertTrue(client.connect());

            boolean sent = client.sendKey("ok");
            assertFalse("Timed out command must return false", sent);
            assertEquals("Timed out command must NOT be sent a second time", 1, openCount.get());
            assertEquals(NetworkController.ConnectionState.CONNECTION_LOST, client.connectionState());
            assertFalse(client.isConnected());
        }
    }

    @Test
    public void pairingRequiredStateIsReportedWhenFireTvRequestsPublicKeyApproval() throws Exception {
        AdbKey key = AdbKey.generate();
        final List<NetworkController.ConnectionState> states = new CopyOnWriteArrayList<>();

        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            Thread t = new Thread(() -> {
                try (Socket s = server.accept()) {
                    InputStream in = s.getInputStream();
                    OutputStream out = s.getOutputStream();
                    AdbProtocol.read(in); // CNXN
                    AdbProtocol.write(out, AdbProtocol.A_AUTH, AdbProtocol.AUTH_TOKEN, 0, new byte[20]);
                    AdbProtocol.read(in); // AUTH_SIGNATURE
                    // Reject signature by sending second AUTH_TOKEN
                    AdbProtocol.write(out, AdbProtocol.A_AUTH, AdbProtocol.AUTH_TOKEN, 0, new byte[20]);
                    AdbProtocol.Packet pubKey = AdbProtocol.read(in); // AUTH_RSAPUBLICKEY
                    assertEquals(AdbProtocol.A_AUTH, pubKey.command);
                    assertEquals(AdbProtocol.AUTH_RSAPUBLICKEY, pubKey.arg0);
                    // Simulate user not clicking Allow before timeout
                    Thread.sleep(400);
                } catch (Exception ignored) { }
            });
            t.setDaemon(true);
            t.start();

            FireTvClient client = new FireTvClient("127.0.0.1", server.getLocalPort(), key);
            client.setTimeoutsForTest(250, 200, 200);
            client.setStateListener((st, msg) -> states.add(st));

            assertFalse(client.connect());
            assertTrue("Must transition through PAIRING_REQUIRED",
                    states.contains(NetworkController.ConnectionState.PAIRING_REQUIRED));
            assertEquals(NetworkController.ConnectionState.PAIRING_REQUIRED, client.connectionState());
            assertTrue(client.failureHint().toLowerCase().contains("pairing required"));
        }
    }

    // ---------------- Phase 5: 1-to-1 Layout, Button IDs, and Actions ----------------

    @Test
    public void everyRemoteButtonIdExistsInActivityMainXmlAndMapsOneToOneWithRemoteActions() throws Exception {
        assertEquals("REMOTE_BUTTON_IDS and RemoteActions.MAIN must have identical length",
                RemoteActions.MAIN.length, MainActivity.REMOTE_BUTTON_IDS.length);

        // Verify no duplicate button IDs in MainActivity.REMOTE_BUTTON_IDS
        Set<Integer> uniqueIds = new HashSet<>();
        for (int id : MainActivity.REMOTE_BUTTON_IDS) {
            assertTrue("Duplicate button resource ID in REMOTE_BUTTON_IDS: " + id,
                    uniqueIds.add(id));
        }

        // Parse MainActivity.java to extract the exact R.id.<name> list in REMOTE_BUTTON_IDS
        File mainActivityFile = findRepoFile("app/src/main/java/com/umote/remote/MainActivity.java");
        String mainActivitySrc = new String(Files.readAllBytes(mainActivityFile.toPath()), StandardCharsets.UTF_8);
        int arrayStart = mainActivitySrc.indexOf("static final int[] REMOTE_BUTTON_IDS");
        assertTrue(arrayStart >= 0);
        int arrayEnd = mainActivitySrc.indexOf("};", arrayStart);
        assertTrue(arrayEnd > arrayStart);
        String arrayBlock = mainActivitySrc.substring(arrayStart, arrayEnd);
        Matcher idMatcher = Pattern.compile("R\\.id\\.([A-Za-z0-9_]+)").matcher(arrayBlock);
        List<String> buttonXmlIds = new ArrayList<>();
        while (idMatcher.find()) {
            buttonXmlIds.add(idMatcher.group(1));
        }
        assertEquals(RemoteActions.MAIN.length, buttonXmlIds.size());

        // Parse activity_main.xml and verify every R.id.<name> exists as an android:id="@+id/<name>"
        File layoutFile = findRepoFile("app/src/main/res/layout/activity_main.xml");
        String layoutXml = new String(Files.readAllBytes(layoutFile.toPath()), StandardCharsets.UTF_8);
        for (int i = 0; i < buttonXmlIds.size(); i++) {
            String xmlId = buttonXmlIds.get(i);
            String action = RemoteActions.MAIN[i];
            assertTrue("Button @" + xmlId + " (action '" + action + "') missing from activity_main.xml",
                    layoutXml.contains("android:id=\"@+id/" + xmlId + "\""));
        }

        // Verify exact positional alignment for volume and critical buttons
        assertEquals("vol_up", RemoteActions.MAIN[buttonXmlIds.indexOf("btnVolUp")]);
        assertEquals("vol_down", RemoteActions.MAIN[buttonXmlIds.indexOf("btnVolDown")]);
        assertEquals("mute", RemoteActions.MAIN[buttonXmlIds.indexOf("btnMute")]);
        assertEquals("power", RemoteActions.MAIN[buttonXmlIds.indexOf("btnPowerTop")]);
        assertEquals("ok", RemoteActions.MAIN[buttonXmlIds.indexOf("btnOk")]);
        assertEquals("back", RemoteActions.MAIN[buttonXmlIds.indexOf("btnBack")]);
        assertEquals("home", RemoteActions.MAIN[buttonXmlIds.indexOf("btnHome")]);
        assertEquals("record", RemoteActions.MAIN[buttonXmlIds.indexOf("btnRecord")]);
    }

    // ---------------- Phase 7: Discovery & Saved Device Retention ----------------

    @Test
    public void discoveryFilterPreserves64SuffixFireTvsAndUnpairedFireTvsWhileFilteringChromecast() {
        DiscoveryManager.Device fireTvAt64 = new DiscoveryManager.Device(
                "192.168.1.64", "Living Room Fire TV Cube", "firetv",
                "AA:BB:CC:DD:EE:64", "Amazon", "AFTGAZL",
                "Wi-Fi remote (Fire TV)", "Enable ADB debugging",
                "SSDP/DIAL Amazon Fire TV", null);
        DiscoveryManager.Device fireTvWithAdb = new DiscoveryManager.Device(
                "192.168.1.127", "Bedroom Fire TV Stick", "firetv",
                "AA:BB:CC:DD:EE:7F", "Amazon", "AFTKRT",
                "Wi-Fi remote (Fire TV ADB Ready)", "Approve ADB",
                "Subnet probe matched ADB port 5555", null);
        DiscoveryManager.Device chromecast = new DiscoveryManager.Device(
                "192.168.1.99", "Chromecast", "firetv",
                null, "Google", "Eureka Dongle",
                "Cast", "", "SSDP Eureka Chromecast", null);

        List<DiscoveryManager.Device> filtered = DiscoveryManager.filterDevices(
                Arrays.asList(fireTvAt64, fireTvWithAdb, chromecast));

        assertEquals("Both genuine Fire TVs (.64 and .127) must be retained", 2, filtered.size());
        assertEquals("192.168.1.64", filtered.get(0).host);
        assertEquals("192.168.1.127", filtered.get(1).host);
    }

    @Test
    public void jvcSmartTvAndJvcFireTvEditionAreDiscoveredAndClearlyIdentifiedInMultiTvHouse() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            final int port = server.getLocalPort();
            Thread fakeJvcServer = new Thread(() -> {
                try {
                    // 1. JVC Fire TV Edition (e.g. UK Currys LT-43CF890) with ADB port 5555 not yet enabled
                    try (Socket s1 = server.accept()) {
                        readHttpHeaders(s1.getInputStream());
                        String xml = "<root><device>"
                                + "<friendlyName>Cousin TV</friendlyName>"
                                + "<manufacturer>JVC</manufacturer>"
                                + "<modelName>LT-43CF890</modelName>"
                                + "</device></root>";
                        writeSimpleHttp(s1.getOutputStream(), 200, "application/xml", xml, null);
                    }
                    // 2. JVC SmartCenter / Freeview Play TV whose Virtual Remote port is currently closed
                    try (Socket s2 = server.accept()) {
                        readHttpHeaders(s2.getInputStream());
                        String xml = "<root><device>"
                                + "<friendlyName>Smart TV</friendlyName>"
                                + "<manufacturer>JVC</manufacturer>"
                                + "<modelName>LT-43C890</modelName>"
                                + "</device></root>";
                        writeSimpleHttp(s2.getOutputStream(), 200, "application/xml", xml, null);
                    }
                    // 3. Vestel-manufactured JVC Fire TV answering with Application-URL on port 8009
                    try (Socket s3 = server.accept()) {
                        readHttpHeaders(s3.getInputStream());
                        String xml = "<root><device>"
                                + "<friendlyName>JVC TV</friendlyName>"
                                + "<manufacturer>Vestel</manufacturer>"
                                + "<modelName>MB211</modelName>"
                                + "</device></root>";
                        writeSimpleHttp(s3.getOutputStream(), 200, "application/xml", xml,
                                "http://127.0.0.1:8009/apps/");
                    }
                } catch (Throwable ignored) { }
            }, "fake-jvc-dial");
            fakeJvcServer.start();

            VestelClient.DiscoveryResult jvcFire = VestelClient.probeDescription(
                    "127.0.0.1", "http://127.0.0.1:" + port + "/dd.xml", "AA:BB:CC:11:22:33");
            assertNotNull("JVC Fire TV Edition must not be dropped when SmartCenter ports are closed", jvcFire);
            assertEquals("firetv", jvcFire.kind);
            assertEquals("JVC", jvcFire.brand);
            assertEquals("LT-43CF890", jvcFire.model);
            assertTrue("JVC Fire TV display name must mention JVC: " + jvcFire.name,
                    jvcFire.name.contains("JVC"));

            VestelClient.DiscoveryResult jvcVestel = VestelClient.probeDescription(
                    "127.0.0.1", "http://127.0.0.1:" + port + "/dd.xml", "AA:BB:CC:44:55:66");
            assertNotNull("JVC SmartCenter TV must be retained even before Virtual Remote port is opened", jvcVestel);
            assertEquals("vestel", jvcVestel.kind);
            assertEquals("JVC", jvcVestel.brand);
            assertEquals("LT-43C890", jvcVestel.model);
            assertTrue("JVC Smart TV display name must mention JVC: " + jvcVestel.name,
                    jvcVestel.name.contains("JVC"));

            VestelClient.DiscoveryResult vestel8009 = VestelClient.probeDescription(
                    "127.0.0.1", "http://127.0.0.1:" + port + "/dd.xml", null);
            assertNotNull("JVC/Vestel TV serving DIAL on port 8009 must be classified as firetv", vestel8009);
            assertEquals("firetv", vestel8009.kind);
            assertEquals("JVC", vestel8009.brand);

            fakeJvcServer.join(3000);
        }

        // Verify DiscoveryManager.mergeDevice upgrades generic port-scan entries with JVC brand/model
        Map<String, DiscoveryManager.Device> map = new LinkedHashMap<>();
        DiscoveryManager.mergeDevice(map, new DiscoveryManager.Device(
                "192.168.1.88", "Amazon / JVC / Toshiba Fire TV", "firetv",
                null, "Amazon", null,
                "Wi-Fi remote (Fire TV ADB Ready \u2713)", "Approve ADB",
                "Subnet probe matched ADB port 5555", null));
        DiscoveryManager.mergeDevice(map, new DiscoveryManager.Device(
                "192.168.1.88", "JVC Fire TV (Cousin TV)", "firetv",
                "AA:BB:CC:11:22:33", "JVC", "LT-43CF890",
                "Wi-Fi remote (Fire TV network ADB)", "Enable ADB",
                "DIAL description identifies a Fire TV", null));

        DiscoveryManager.Device merged = map.get("192.168.1.88");
        assertNotNull(merged);
        assertEquals("JVC", merged.brand);
        assertEquals("LT-43CF890", merged.model);
        assertEquals("AA:BB:CC:11:22:33", merged.mac);
        assertTrue(merged.displayName().contains("JVC"));
        assertTrue(merged.displayName().contains("LT-43CF890"));
        assertEquals("JVC Fire TV Edition", merged.kindLabel());
    }

    private static void readHttpHeaders(InputStream in) throws IOException {
        int state = 0;
        int b;
        while ((b = in.read()) >= 0) {
            if ((state == 0 || state == 2) && b == '\r') state++;
            else if ((state == 1 || state == 3) && b == '\n') state++;
            else state = 0;
            if (state == 4) break;
        }
    }

    private static void writeSimpleHttp(
            OutputStream out, int code, String contentType, String body, String appUrl) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + code + " OK\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + (appUrl != null ? "Application-URL: " + appUrl + "\r\n" : "")
                + "Content-Length: " + bytes.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(bytes);
        out.flush();
    }

    private static File findRepoFile(String relativePath) {
        File direct = new File(relativePath);
        if (direct.exists()) return direct;
        File fromParent = new File("..", relativePath);
        if (fromParent.exists()) return fromParent;
        throw new IllegalStateException("Cannot locate repo file: " + relativePath);
    }
}
