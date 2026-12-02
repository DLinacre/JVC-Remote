package com.umote.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

public class NetworkControllersTest {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    @After
    public void restorePermission() {
        LocalNetwork.setPermissionChecker(() -> true);
    }

    @Test
    public void manufacturerSupportDeclaresCapabilitiesAndHonestUnsupportedBrands() {
        assertTrue(ManufacturerSupport.isSupportedNetworkProtocol("atv"));
        assertTrue(ManufacturerSupport.isSupportedNetworkProtocol("roku"));
        assertTrue(ManufacturerSupport.isSupportedNetworkProtocol("vestel"));
        assertTrue(ManufacturerSupport.isSupportedNetworkProtocol("firetv"));
        assertTrue(ManufacturerSupport.isSupportedNetworkProtocol("samsung"));
        assertTrue(ManufacturerSupport.isSupportedNetworkProtocol("lg"));
        assertTrue(ManufacturerSupport.isSupportedNetworkProtocol("sony"));
        assertFalse(ManufacturerSupport.isSupportedNetworkProtocol("vidaa"));
        assertFalse(ManufacturerSupport.isSupportedNetworkProtocol("vizio_smartcast"));

        Map<String, ManufacturerSupport.ManufacturerEntry> all = ManufacturerSupport.allManufacturers();
        assertEquals(15, all.size());
        assertEquals(ManufacturerSupport.SupportStatus.IR_ONLY_UNSUPPORTED_NATIVE_NETWORK,
                ManufacturerSupport.getManufacturer("vizio").status);
        assertEquals(ManufacturerSupport.SupportStatus.PLATFORM_DEPENDENT,
                ManufacturerSupport.getManufacturer("hisense").status);
        assertTrue(ManufacturerSupport.getManufacturer("hisense").notes.contains("UNSUPPORTED"));
        assertTrue(ManufacturerSupport.getManufacturer("philips").notes.contains("UNSUPPORTED"));
        assertTrue(ManufacturerSupport.getManufacturer("panasonic").notes.contains("UNSUPPORTED"));

        // Pointer touchpad is ONLY true on LG webOS when pointer socket is active
        assertFalse(ManufacturerSupport.capabilitiesFor("atv", true, false, true).pointerTouchpad);
        assertFalse(ManufacturerSupport.capabilitiesFor("samsung", true, false, true).pointerTouchpad);
        assertFalse(ManufacturerSupport.capabilitiesFor("sony", true, false, true).pointerTouchpad);
        assertFalse(ManufacturerSupport.capabilitiesFor("lg", true, false, true).pointerTouchpad);
        assertTrue(ManufacturerSupport.capabilitiesFor("lg", true, true, true).pointerTouchpad);

        // Vestel has no text input API
        assertFalse(ManufacturerSupport.capabilitiesFor("vestel", false, false, false).textInput);
    }

    @Test
    public void samsungTizenClientPairsPersistsTokenSendsKeysAndTextOverWebSocket() throws Exception {
        KeyProtector protector = KeyProtector.JceAesGcmProtector.randomForTesting();
        CertStore certStore = new CertStore(tmp.newFolder("sam_certs"), protector, CertStore.inMemoryPinStorage());
        SecureTokenStore tokenStore = new SecureTokenStore(tmp.newFolder("sam_tokens"), protector);

        final List<String> receivedFrames = new ArrayList<>();
        final AtomicReference<Throwable> serverErr = new AtomicReference<>();

        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            Thread fakeSamsung = new Thread(() -> {
                try {
                    // Connection 1: HTTP /api/v2/ metadata check
                    try (Socket s1 = server.accept()) {
                        readHttpRequestHeaders(s1.getInputStream());
                        String json = "{\"device\":{\"name\":\"Living Room QLED\","
                                + "\"modelName\":\"QE55QN90B\",\"wifiMac\":\"AA:BB:CC:11:22:33\","
                                + "\"PowerState\":\"on\",\"TokenAuthSupport\":\"false\"}}";
                        writeHttpResponse(s1.getOutputStream(), 200, "application/json", json);
                    }
                    // Connection 2: WebSocket control channel
                    try (Socket s2 = server.accept()) {
                        InputStream in = s2.getInputStream();
                        OutputStream out = s2.getOutputStream();
                        String headers = readHttpRequestHeaders(in);
                        completeWebSocketHandshake(headers, out);
                        writeServerWsTextFrame(out,
                                "{\"event\":\"ms.channel.connect\",\"data\":{\"token\":\"88776655\"}}");
                        receivedFrames.add(readClientWsTextFrame(in));
                        receivedFrames.add(readClientWsTextFrame(in));
                    }
                } catch (Throwable t) {
                    serverErr.set(t);
                }
            }, "fake-samsung-tv");
            fakeSamsung.start();

            SamsungTizenClient client = new SamsungTizenClient(certStore, tokenStore);
            client.configure("127.0.0.1", port, false);
            assertTrue(client.connectOrPair(true));
            assertEquals("AA:BB:CC:11:22:33", client.getMacAddress());
            assertEquals("QE55QN90B", client.getModelName());
            assertEquals("88776655", tokenStore.loadSecret(SamsungTizenClient.SECRET_KIND, "127.0.0.1"));

            assertTrue(client.sendAction("vol_up"));
            assertTrue(client.sendText("Hello Tizen"));
            client.close();
            fakeSamsung.join(4000);
            if (serverErr.get() != null) throw new AssertionError(serverErr.get());

            assertEquals(2, receivedFrames.size());
            assertTrue(receivedFrames.get(0).contains("\"DataOfCmd\":\"KEY_VOLUP\""));
            assertTrue(receivedFrames.get(0).contains("\"Cmd\":\"Click\""));
            assertTrue(receivedFrames.get(1).contains("\"TypeOfRemote\":\"SendInputString\""));
            assertTrue(receivedFrames.get(1).contains("SGVsbG8gVGl6ZW4="));
        }
    }

    @Test
    public void lgWebOsClientRegistersOpensPointerSocketAndSendsButtonsPointerAndText() throws Exception {
        KeyProtector protector = KeyProtector.JceAesGcmProtector.randomForTesting();
        CertStore certStore = new CertStore(tmp.newFolder("lg_certs"), protector, CertStore.inMemoryPinStorage());
        SecureTokenStore tokenStore = new SecureTokenStore(tmp.newFolder("lg_tokens"), protector);

        final List<String> ssapReceived = new ArrayList<>();
        final List<String> pointerReceived = new ArrayList<>();
        final AtomicReference<Throwable> serverErr = new AtomicReference<>();

        try (ServerSocket ssapServer = new ServerSocket(0);
             ServerSocket ptrServer = new ServerSocket(0)) {
            final int ssapPort = ssapServer.getLocalPort();
            final int ptrPort = ptrServer.getLocalPort();

            Thread fakePointer = new Thread(() -> {
                try (Socket ps = ptrServer.accept()) {
                    InputStream in = ps.getInputStream();
                    OutputStream out = ps.getOutputStream();
                    String headers = readHttpRequestHeaders(in);
                    completeWebSocketHandshake(headers, out);
                    pointerReceived.add(readClientWsTextFrame(in));
                    pointerReceived.add(readClientWsTextFrame(in));
                    pointerReceived.add(readClientWsTextFrame(in));
                } catch (Throwable t) {
                    serverErr.set(t);
                }
            }, "fake-lg-pointer");
            fakePointer.start();

            Thread fakeSsap = new Thread(() -> {
                try (Socket s = ssapServer.accept()) {
                    InputStream in = s.getInputStream();
                    OutputStream out = s.getOutputStream();
                    String headers = readHttpRequestHeaders(in);
                    completeWebSocketHandshake(headers, out);

                    // 1. register
                    ssapReceived.add(readClientWsTextFrame(in));
                    writeServerWsTextFrame(out,
                            "{\"type\":\"registered\",\"id\":\"reg_1\",\"payload\":{\"client-key\":\"lg-secret-999\"}}");

                    // 2. getPointerInputSocket
                    ssapReceived.add(readClientWsTextFrame(in));
                    writeServerWsTextFrame(out,
                            "{\"type\":\"response\",\"id\":\"ptr_1\",\"payload\":{\"returnValue\":true,"
                                    + "\"socketPath\":\"ws://127.0.0.1:" + ptrPort + "/resources/netinput.pointer.sock\"}}");

                    // 3. insertText
                    ssapReceived.add(readClientWsTextFrame(in));
                    writeServerWsTextFrame(out,
                            "{\"type\":\"response\",\"id\":\"req_2\",\"payload\":{\"returnValue\":true}}");
                } catch (Throwable t) {
                    serverErr.set(t);
                }
            }, "fake-lg-ssap");
            fakeSsap.start();

            LgWebOsClient client = new LgWebOsClient(certStore, tokenStore);
            client.configure("127.0.0.1", ssapPort, false);
            assertTrue(client.connectOrPair(true));
            assertEquals("lg-secret-999", tokenStore.loadSecret(LgWebOsClient.SECRET_KIND, "127.0.0.1"));
            assertTrue("Pointer socket must be open after getPointerInputSocket", client.isPointerSocketReady());
            assertTrue(client.capabilities().pointerTouchpad);

            assertTrue(client.sendAction("up"));
            assertTrue(client.movePointer(14, -9));
            assertTrue(client.clickPointer());
            assertTrue(client.sendText("webOS search"));
            client.close();

            fakePointer.join(4000);
            fakeSsap.join(4000);
            if (serverErr.get() != null) throw new AssertionError(serverErr.get());

            assertEquals("type:button\nname:UP\n\n", pointerReceived.get(0));
            assertEquals("type:move\ndx:14\ndy:-9\ndown:0\n\n", pointerReceived.get(1));
            assertEquals("type:click\n\n", pointerReceived.get(2));
            assertTrue(ssapReceived.get(2).contains("ssap://com.webos.service.ime/insertText"));
            assertTrue(ssapReceived.get(2).contains("webOS search"));
        }
    }

    @Test
    public void sonyBraviaClientSendsSoapIrccAndJsonRpcWithEncryptedPskHeader() throws Exception {
        KeyProtector protector = KeyProtector.JceAesGcmProtector.randomForTesting();
        SecureTokenStore tokenStore = new SecureTokenStore(tmp.newFolder("sony_tokens"), protector);

        final List<String> capturedRequests = new ArrayList<>();
        final AtomicReference<Throwable> serverErr = new AtomicReference<>();

        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            Thread fakeSony = new Thread(() -> {
                try {
                    // Request 1: getSystemInformation
                    try (Socket s1 = server.accept()) {
                        capturedRequests.add(readFullHttpRequest(s1.getInputStream()));
                        writeHttpResponse(s1.getOutputStream(), 200, "application/json",
                                "{\"result\":[{\"product\":\"TV\",\"model\":\"XR-55A80K\","
                                        + "\"macAddr\":\"11:22:33:44:55:66\"}],\"id\":1}");
                    }
                    // Request 2: SOAP /sony/ircc
                    try (Socket s2 = server.accept()) {
                        capturedRequests.add(readFullHttpRequest(s2.getInputStream()));
                        writeHttpResponse(s2.getOutputStream(), 200, "text/xml", "<s:Envelope/>");
                    }
                    // Request 3: /sony/appControl setTextForm
                    try (Socket s3 = server.accept()) {
                        capturedRequests.add(readFullHttpRequest(s3.getInputStream()));
                        writeHttpResponse(s3.getOutputStream(), 200, "application/json",
                                "{\"result\":[],\"id\":1}");
                    }
                } catch (Throwable t) {
                    serverErr.set(t);
                }
            }, "fake-sony-bravia");
            fakeSony.start();

            SonyBraviaClient client = new SonyBraviaClient(tokenStore);
            client.configure("127.0.0.1", port);
            assertFalse(client.hasPsk());
            assertTrue(client.savePsk("bravia-psk-7788"));
            assertTrue(client.hasPsk());

            SonyBraviaClient.SystemInfo info = client.fetchSystemInformation();
            assertEquals("XR-55A80K", info.model);
            assertEquals("11:22:33:44:55:66", info.macAddr);

            assertTrue(client.sendAction("vol_up"));
            assertTrue(client.sendText("Bravia Text"));

            fakeSony.join(4000);
            if (serverErr.get() != null) throw new AssertionError(serverErr.get());

            assertEquals(3, capturedRequests.size());
            assertTrue(capturedRequests.get(1).contains("POST /sony/ircc HTTP/1.1"));
            assertTrue(capturedRequests.get(1).contains("X-Auth-PSK: bravia-psk-7788"));
            assertTrue(capturedRequests.get(1).contains("SOAPACTION: \"urn:schemas-sony-com:service:IRCC:1#X_SendIRCC\""));
            assertTrue(capturedRequests.get(1).contains("<IRCCCode>AAAAAQAAAAEAAAASAw==</IRCCCode>"));
            assertTrue(capturedRequests.get(2).contains("POST /sony/appControl HTTP/1.1"));
            assertTrue(capturedRequests.get(2).contains("\"method\":\"setTextForm\""));
        }
    }

    @Test
    public void vestelClientFallsBackToSmartCenterEndpointAndSurfaces403VirtualRemoteError() throws Exception {
        final List<String> capturedRequests = new ArrayList<>();
        try (ServerSocket server = new ServerSocket(0)) {
            final int port = server.getLocalPort();
            Thread fakeVestel = new Thread(() -> {
                try {
                    // 1. First request to /apps/vr/remote -> 404 (like a 56789 JVC/Toshiba SmartCenter TV)
                    try (Socket s1 = server.accept()) {
                        capturedRequests.add(readFullHttpRequest(s1.getInputStream()));
                        writeHttpResponse(s1.getOutputStream(), 404, "text/plain", "Not Found");
                    }
                    // 2. Fallback request to /apps/SmartCenter -> 200 OK
                    try (Socket s2 = server.accept()) {
                        capturedRequests.add(readFullHttpRequest(s2.getInputStream()));
                        writeHttpResponse(s2.getOutputStream(), 200, "text/plain", "OK");
                    }
                    // 3. Subsequent key press reuses cached /apps/SmartCenter directly -> 403 Forbidden
                    try (Socket s3 = server.accept()) {
                        capturedRequests.add(readFullHttpRequest(s3.getInputStream()));
                        writeHttpResponse(s3.getOutputStream(), 403, "text/plain", "Forbidden");
                    }
                } catch (Throwable ignored) { }
            }, "fake-vestel");
            fakeVestel.start();

            VestelClient client = new VestelClient("127.0.0.1", "http://127.0.0.1:" + port + "/apps/");
            assertEquals("<?xml version=\"1.0\" ?><remote><key code=\"1016\"/></remote>",
                    VestelClient.buildRemoteXml(1016));
            assertTrue("Should fall back from /apps/vr/remote (404) to /apps/SmartCenter (200)",
                    client.sendKey(1016));
            assertFalse("HTTP 403 on cached endpoint must return false", client.sendKey(1017));
            assertTrue("HTTP 403 must explain enabling Virtual Remote in TV settings",
                    client.lastError().contains("Virtual Remote"));

            fakeVestel.join(3000);
            assertEquals(3, capturedRequests.size());
            assertTrue(capturedRequests.get(0).contains("POST /apps/vr/remote HTTP/1.1"));
            assertTrue(capturedRequests.get(1).contains("POST /apps/SmartCenter HTTP/1.1"));
            assertTrue(capturedRequests.get(1).contains("<remote><key code=\"1016\"/></remote>"));
            assertTrue(capturedRequests.get(2).contains("POST /apps/SmartCenter HTTP/1.1"));
        }
    }

    @Test
    public void fireTvBannerParsingAndChromecastFiltering() throws Exception {
        assertEquals("AFTKRT", FireTvClient.parseModelFromBanner(
                "device::ro.product.name=gazelle;ro.product.model=AFTKRT;ro.product.device=gazelle;"));
        assertEquals("Amazon Fire TV Cube (3rd Gen)", FireTvClient.friendlyModelName("AFTGAZL"));

        try (ServerSocket server = new ServerSocket(0)) {
            final int port = server.getLocalPort();
            Thread fakeDial = new Thread(() -> {
                try {
                    // 1. Chromecast / Eureka Dongle named "Toshiba TV" -> must be ignored (null)
                    try (Socket s1 = server.accept()) {
                        readHttpRequestHeaders(s1.getInputStream());
                        String xml = "<root><device><friendlyName>Toshiba TV</friendlyName>"
                                + "<manufacturer>Google Inc.</manufacturer>"
                                + "<modelName>Eureka Dongle</modelName></device></root>";
                        writeHttpResponse(s1.getOutputStream(), 200, "application/xml", xml);
                    }
                    // 2. Real Toshiba Fire TV Edition -> must be classified as "firetv"
                    try (Socket s2 = server.accept()) {
                        readHttpRequestHeaders(s2.getInputStream());
                        String xml = "<root><device><friendlyName>Toshiba Fire TV</friendlyName>"
                                + "<manufacturer>Amazon</manufacturer>"
                                + "<modelName>AFTT</modelName></device></root>";
                        writeHttpResponse(s2.getOutputStream(), 200, "application/xml", xml);
                    }
                } catch (Throwable ignored) { }
            }, "fake-dial-chromecast-vs-firetv");
            fakeDial.start();

            VestelClient.DiscoveryResult chromecast = VestelClient.probeDescription(
                    "127.0.0.1", "http://127.0.0.1:" + port + "/dd.xml", null);
            assertEquals(null, chromecast);

            VestelClient.DiscoveryResult fireTv = VestelClient.probeDescription(
                    "127.0.0.1", "http://127.0.0.1:" + port + "/dd.xml", null);
            assertNotNull(fireTv);
            assertEquals("firetv", fireTv.kind);
            assertEquals("Toshiba Fire TV", fireTv.name);
            fakeDial.join(3000);
        }
    }

    // ---- Fake server helpers ----

    private static String readHttpRequestHeaders(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int state = 0;
        int b;
        while ((b = in.read()) >= 0) {
            buf.write(b);
            if ((state == 0 || state == 2) && b == '\r') state++;
            else if ((state == 1 || state == 3) && b == '\n') state++;
            else state = 0;
            if (state == 4) break;
        }
        return new String(buf.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static String readFullHttpRequest(InputStream in) throws IOException {
        String headers = readHttpRequestHeaders(in);
        int contentLen = 0;
        for (String line : headers.split("\r\n")) {
            if (line.toLowerCase().startsWith("content-length:")) {
                contentLen = Integer.parseInt(line.substring(15).trim());
            }
        }
        byte[] body = new byte[contentLen];
        int off = 0;
        while (off < contentLen) {
            int n = in.read(body, off, contentLen - off);
            if (n < 0) break;
            off += n;
        }
        return headers + new String(body, StandardCharsets.UTF_8);
    }

    private static void writeHttpResponse(OutputStream out, int code, String contentType, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + code + " OK\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(bytes);
        out.flush();
    }

    private static void completeWebSocketHandshake(String requestHeaders, OutputStream out)
            throws IOException {
        String secKey = null;
        for (String line : requestHeaders.split("\r\n")) {
            if (line.toLowerCase().startsWith("sec-websocket-key:")) {
                secKey = line.substring(18).trim();
            }
        }
        assertNotNull("Client must send Sec-WebSocket-Key", secKey);
        String accept = LanWebSocket.computeAcceptKey(secKey);
        String resp = "HTTP/1.1 101 Switching Protocols\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
        out.write(resp.getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
    }

    private static void writeServerWsTextFrame(OutputStream out, String text) throws IOException {
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        out.write(0x81);
        if (payload.length <= 125) {
            out.write(payload.length);
        } else {
            out.write(126);
            out.write((payload.length >>> 8) & 0xff);
            out.write(payload.length & 0xff);
        }
        out.write(payload);
        out.flush();
    }

    private static String readClientWsTextFrame(InputStream in) throws IOException {
        int b0 = in.read();
        int b1 = in.read();
        assertTrue("Client WebSocket frames must be masked per RFC 6455", (b1 & 0x80) != 0);
        int len = b1 & 0x7f;
        if (len == 126) {
            len = ((in.read() & 0xff) << 8) | (in.read() & 0xff);
        }
        byte[] mask = new byte[4];
        for (int i = 0; i < 4; i++) mask[i] = (byte) in.read();
        byte[] payload = new byte[len];
        int off = 0;
        while (off < len) {
            int n = in.read(payload, off, len - off);
            if (n < 0) break;
            off += n;
        }
        for (int i = 0; i < len; i++) {
            payload[i] = (byte) (payload[i] ^ mask[i & 3]);
        }
        return new String(payload, StandardCharsets.UTF_8);
    }
}
