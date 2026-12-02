package com.umote.remote;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Android TV Remote v2 ("ATV Remote Service") client.
 *
 * Ports: 6466 = remote protocol (TLS, self-signed client cert),
 *        6467 = pairing protocol (polo.wire.protobuf over TLS).
 *
 * Typical flow:
 *   connect(host)                  → TLS 6466, exchange remote_configure /
 *                                    remote_set_active, replies to pings.
 *   startPairing(host, name)       → TLS 6467, polo handshake; the TV shows a
 *                                    6-hex-digit code; submitPairingCode(code)
 *                                    completes pairing.
 *
 * All callbacks arrive on the main thread.
 */
final class AndroidTvClient {

    interface Listener {
        void onConnected();
        void onDisconnected(String reason);
        void onPairingCodeRequested();
        void onPairingSucceeded();
        void onPairingFailed(String reason);
    }

    static final int API_PORT = 6466;
    static final int PAIR_PORT = 6467;

    // Feature bits we request (PING|KEY|IME|POWER|VOLUME|APP_LINK = 1+2+4+32+64+512)
    private static final int ACTIVE_FEATURES = 615;

    private static final int REMOTE_DIRECTION_SHORT = 3;

    private final CertStore certStore;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private volatile SSLSocket socket;
    private volatile OutputStream output;
    private volatile boolean closedByUser = false;
    private volatile boolean connected = false;

    private String host;
    private String macAddress;

    // pairing state
    private volatile SSLSocket pairingSocket;
    private volatile OutputStream pairingOutput;
    private volatile BigInteger serverModulus;
    private volatile BigInteger serverExponent;
    private volatile boolean pairingInProgress = false;

    // IME counters reported by the TV (needed for text injection)
    private volatile int imeCounter = 0;
    private volatile int imeFieldCounter = 0;

    AndroidTvClient(Context context, Listener listener) {
        this.certStore = new CertStore(context);
        this.listener = listener;
        try {
            this.certStore.ensure();
        } catch (Exception e) {
            // surfaced on first use as a failed connect
        }
    }

    String getHost() {
        return host;
    }

    String getMacAddress() {
        return macAddress;
    }

    boolean isConnected() {
        return connected && socket != null && !socket.isClosed();
    }

    // ================= remote connection =================

    void connect(String host) {
        this.host = host;
        io.execute(this::doConnect);
    }

    private void doConnect() {
        closeRemoteSocket();
        try {
            InetAddress address = LocalNetwork.resolveLocal(host);
            if (!LocalNetwork.isAllowedPort(API_PORT, address)) {
                throw new IOException("Port " + API_PORT + " is not an allowed local TV port");
            }
            SSLSocketFactory factory = certStore.createSslContext(host, API_PORT, CertStore.PinMode.REQUIRE_PIN).getSocketFactory();
            SSLSocket s = (SSLSocket) factory.createSocket();
            s.setEnabledProtocols(new String[]{"TLSv1.2", "TLSv1.3"});
            s.setEnabledCipherSuites(s.getSupportedCipherSuites());
            s.connect(new InetSocketAddress(address, API_PORT), 5000);
            s.startHandshake();

            SSLSession session = s.getSession();
            try {
                java.security.cert.Certificate[] peers = session.getPeerCertificates();
                if (peers.length > 0 && peers[0] instanceof X509Certificate) {
                    macAddress = macFromCertificate((X509Certificate) peers[0]);
                }
            } catch (Exception ignored) {
                // MAC discovery is best-effort (used for Wake-on-LAN)
            }

            socket = s;
            output = s.getOutputStream();
            closedByUser = false;
            connected = true;
            Thread readThread = new Thread(() -> readLoop(s), "atv-remote-read");
            readThread.setDaemon(true);
            readThread.start();
        } catch (Exception e) {
            String msg = shortMsg(e);
            String lower = msg.toLowerCase(Locale.ROOT);
            if (lower.contains("not paired yet") || lower.contains("handshake")
                    || lower.contains("bad_certificate") || lower.contains("certificate_unknown")) {
                certStore.discardPendingPin(host, PAIR_PORT);
                doPair(host, "U-Mote");
                return;
            }
            notifyDisconnected("Cannot reach Android TV at " + host + ":6466 (" + msg + ")");
        }
    }

    private void readLoop(SSLSocket s) {
        Protobuf.FrameSplitter splitter = new Protobuf.FrameSplitter();
        byte[] buffer = new byte[4096];
        InputStream in = null;
        try {
            in = s.getInputStream();
            while (!Thread.currentThread().isInterrupted() && !s.isClosed()) {
                int n = in.read(buffer);
                if (n < 0) {
                    break;
                }
                for (byte[] message : splitter.feed(buffer, 0, n)) {
                    handleRemoteMessage(message);
                }
            }
        } catch (Exception e) {
            // connection dropped
        } finally {
            connected = false;
            if (!closedByUser) {
                notifyDisconnected("Connection to TV lost");
            } else {
                notifyDisconnected("Disconnected");
            }
        }
    }

    private void handleRemoteMessage(byte[] raw) {
        try {
            Protobuf.Reader r = new Protobuf.Reader(raw);
            byte[] configure = null;
            byte[] setActive = null;
            byte[] pingRequest = null;
            boolean started = false;
            while (r.next()) {
                switch (r.fieldNumber) {
                    case 1: // remote_configure
                        configure = r.readBytes();
                        break;
                    case 2: // remote_set_active
                        setActive = r.readBytes();
                        break;
                    case 8: // remote_ping_request
                        pingRequest = r.readBytes();
                        break;
                    case 40: // remote_start
                        Protobuf.Reader start = new Protobuf.Reader(r.readBytes());
                        while (start.next()) {
                            if (start.fieldNumber == 1) {
                                started = start.readBool();
                            } else {
                                start.skip();
                            }
                        }
                        break;
                    case 20: // remote_ime_key_inject
                        trackImeKeyInject(r.readBytes());
                        break;
                    case 21: // remote_ime_batch_edit
                        trackImeBatchEdit(r.readBytes());
                        break;
                    case 22: // remote_ime_show_request
                        trackImeShowRequest(r.readBytes());
                        break;
                    default:
                        r.skip();
                }
            }

            if (configure != null) {
                sendRemoteConfigure();
            }
            if (setActive != null) {
                sendRemoteSetActive();
            }
            if (pingRequest != null) {
                Protobuf.Reader ping = new Protobuf.Reader(pingRequest);
                int val1 = 0;
                while (ping.next()) {
                    if (ping.fieldNumber == 1) {
                        val1 = (int) ping.readVarint();
                    } else {
                        ping.skip();
                    }
                }
                sendPingResponse(val1);
            }
            if (started) {
                // already marked connected on configure; keep flag fresh
                connected = true;
            }
        } catch (Exception ignored) {
            // ignore malformed message
        }
    }

    private void trackImeKeyInject(byte[] raw) {
        try {
            Protobuf.Reader r = new Protobuf.Reader(raw);
            while (r.next()) {
                if (r.fieldNumber == 1) { // app_info
                    Protobuf.Reader appInfo = new Protobuf.Reader(r.readBytes());
                    while (appInfo.next()) {
                        if (appInfo.fieldNumber == 1) {
                            imeCounter = (int) appInfo.readVarint();
                        } else {
                            appInfo.skip();
                        }
                    }
                } else if (r.fieldNumber == 2) { // text_field_status
                    Protobuf.Reader tfs = new Protobuf.Reader(r.readBytes());
                    while (tfs.next()) {
                        if (tfs.fieldNumber == 1) {
                            imeFieldCounter = (int) tfs.readVarint();
                        } else {
                            tfs.skip();
                        }
                    }
                } else {
                    r.skip();
                }
            }
        } catch (Exception ignored) { }
    }

    private void trackImeBatchEdit(byte[] raw) {
        try {
            Protobuf.Reader r = new Protobuf.Reader(raw);
            while (r.next()) {
                if (r.fieldNumber == 1) {
                    imeCounter = (int) r.readVarint();
                } else if (r.fieldNumber == 2) {
                    imeFieldCounter = (int) r.readVarint();
                } else {
                    r.skip();
                }
            }
        } catch (Exception ignored) { }
    }

    private void trackImeShowRequest(byte[] raw) {
        try {
            Protobuf.Reader r = new Protobuf.Reader(raw);
            while (r.next()) {
                if (r.fieldNumber == 2) { // remote_text_field_status
                    Protobuf.Reader tfs = new Protobuf.Reader(r.readBytes());
                    while (tfs.next()) {
                        if (tfs.fieldNumber == 1) {
                            imeFieldCounter = (int) tfs.readVarint();
                        } else {
                            tfs.skip();
                        }
                    }
                } else {
                    r.skip();
                }
            }
        } catch (Exception ignored) { }
    }

    private void sendRemoteConfigure() {
        ByteArrayOutputStream deviceInfo = new ByteArrayOutputStream();
        Protobuf.writeVarintField(deviceInfo, 3, 1);            // unknown1
        Protobuf.writeStringField(deviceInfo, 4, "1");          // unknown2
        Protobuf.writeStringField(deviceInfo, 5, "atvremote");  // package_name
        Protobuf.writeStringField(deviceInfo, 6, "1.0.0");      // app_version

        ByteArrayOutputStream configure = new ByteArrayOutputStream();
        Protobuf.writeVarintField(configure, 1, ACTIVE_FEATURES); // code1
        Protobuf.writeMessageField(configure, 2, deviceInfo.toByteArray());

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        Protobuf.writeMessageField(msg, 1, configure.toByteArray()); // remote_configure
        writeFrame(msg.toByteArray());

        // Tell the listener that the handshake is done — most TVs are ready from here.
        connected = true;
        notifyConnected();
    }

    private void sendRemoteSetActive() {
        ByteArrayOutputStream setActive = new ByteArrayOutputStream();
        Protobuf.writeVarintField(setActive, 1, ACTIVE_FEATURES); // active

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        Protobuf.writeMessageField(msg, 2, setActive.toByteArray()); // remote_set_active
        writeFrame(msg.toByteArray());
    }

    private void sendPingResponse(int val1) {
        ByteArrayOutputStream pingResp = new ByteArrayOutputStream();
        Protobuf.writeVarintField(pingResp, 1, val1);

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        Protobuf.writeMessageField(msg, 9, pingResp.toByteArray()); // remote_ping_response
        writeFrame(msg.toByteArray());
    }

    void disconnect() {
        closedByUser = true;
        io.execute(() -> {
            closeRemoteSocket();
            notifyDisconnected("Disconnected");
        });
    }

    private int sendKeyInternal(int keyCode) {
        ByteArrayOutputStream inject = new ByteArrayOutputStream();
        Protobuf.writeVarintField(inject, 1, keyCode);               // key_code
        Protobuf.writeVarintField(inject, 2, REMOTE_DIRECTION_SHORT);// direction

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        Protobuf.writeMessageField(msg, 10, inject.toByteArray());   // remote_key_inject

        for (int attempt = 0; attempt < 2; attempt++) {
            if (!isSocketUsable()) {
                doConnect();
            }
            SSLSocket s = socket;
            OutputStream out = output;
            if (s == null || out == null) {
                return 0;
            }
            try {
                byte[] frame = Protobuf.frame(msg.toByteArray());
                synchronized (s) {
                    out.write(frame);
                    out.flush();
                }
                return 1;
            } catch (IOException e) {
                closeRemoteSocket();
            }
        }
        return 0;
    }

    /** Blocking send; call from a background thread. Returns true if the TV got the key. */
    boolean sendKey(int keyCode) {
        return sendKeyInternal(keyCode) > 0;
    }

    void sendText(String text) {
        io.execute(() -> sendTextNow(text));
    }

    /**
     * Sends text over the active Android TV Remote v2 TLS session and returns
     * true only when the session is connected, permission is granted, and the
     * protobuf IME frame was flushed to the socket without error.
     */
    boolean sendTextNow(String text) {
        if (!LocalNetwork.hasPermission()) {
            return false;
        }
        TextInputValidator.ValidationResult check = TextInputValidator.validate("atv", text);
        if (!check.valid || !isSocketUsable()) {
            return false;
        }
        ByteArrayOutputStream imeObject = new ByteArrayOutputStream();
        Protobuf.writeVarintField(imeObject, 1, text.length()); // start
        Protobuf.writeVarintField(imeObject, 2, text.length()); // end
        Protobuf.writeStringField(imeObject, 3, text);          // value

        ByteArrayOutputStream editInfo = new ByteArrayOutputStream();
        Protobuf.writeVarintField(editInfo, 1, 1);                    // insert
        Protobuf.writeMessageField(editInfo, 2, imeObject.toByteArray()); // text_field_status

        ByteArrayOutputStream batchEdit = new ByteArrayOutputStream();
        Protobuf.writeVarintField(batchEdit, 1, imeCounter);       // ime_counter
        Protobuf.writeVarintField(batchEdit, 2, imeFieldCounter);  // field_counter
        Protobuf.writeMessageField(batchEdit, 3, editInfo.toByteArray());

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        Protobuf.writeMessageField(msg, 21, batchEdit.toByteArray()); // remote_ime_batch_edit
        return writeFrame(msg.toByteArray());
    }

    void launchApp(String appLink) {
        io.execute(() -> launchAppNow(appLink));
    }

    boolean launchAppNow(String appLink) {
        if (!LocalNetwork.hasPermission() || appLink == null || appLink.isEmpty() || !isSocketUsable()) {
            return false;
        }
        ByteArrayOutputStream launch = new ByteArrayOutputStream();
        Protobuf.writeStringField(launch, 1, appLink); // app_link

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        Protobuf.writeMessageField(msg, 90, launch.toByteArray()); // remote_app_link_launch_request
        return writeFrame(msg.toByteArray());
    }

    private boolean isSocketUsable() {
        SSLSocket s = socket;
        return connected && s != null && !s.isClosed() && s.isConnected() && output != null;
    }

    private boolean writeFrame(byte[] message) {
        if (!LocalNetwork.hasPermission()) {
            return false;
        }
        SSLSocket s = socket;
        OutputStream out = output;
        if (s == null || out == null || !connected) {
            return false;
        }
        try {
            byte[] frame = Protobuf.frame(message);
            synchronized (s) {
                out.write(frame);
                out.flush();
            }
            return true;
        } catch (IOException e) {
            closeRemoteSocket();
            notifyDisconnected("Connection to TV lost");
            return false;
        }
    }

    private void closeRemoteSocket() {
        SSLSocket s = socket;
        socket = null;
        output = null;
        connected = false;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) { }
        }
    }

    /** Remove the pinned certificate for a TV after the user taps FORGET. */
    void clearPin(String targetHost) {
        certStore.clearPin(targetHost);
    }

    // ================= pairing =================

    void startPairing(String host, String clientName) {
        this.host = host;
        certStore.discardPendingPin(host, PAIR_PORT);
        io.execute(() -> doPair(host, clientName));
    }

    private void doPair(String host, String clientName) {
        closeRemoteSocket();
        closePairingSocket();
        pairingInProgress = false;
        try {
            InetAddress address = LocalNetwork.resolveLocal(host);
            if (!LocalNetwork.isAllowedPort(PAIR_PORT, address)) {
                throw new IOException("Port " + PAIR_PORT + " is not an allowed local TV port");
            }
            SSLSocketFactory factory = certStore.createSslContext(host, PAIR_PORT, CertStore.PinMode.PAIRING).getSocketFactory();
            SSLSocket s = (SSLSocket) factory.createSocket();
            s.setEnabledProtocols(new String[]{"TLSv1.2", "TLSv1.3"});
            s.connect(new InetSocketAddress(address, PAIR_PORT), 5000);
            s.startHandshake();

            SSLSession session = s.getSession();
            java.security.cert.Certificate[] peers = session.getPeerCertificates();
            if (peers.length == 0 || !(peers[0] instanceof X509Certificate)) {
                notifyPairingFailed("TV did not present a certificate");
                return;
            }
            X509Certificate serverCert = (X509Certificate) peers[0];
            serverModulus = CertStore.modulusOf(serverCert);
            serverExponent = CertStore.exponentOf(serverCert);

            pairingSocket = s;
            pairingOutput = s.getOutputStream();
            pairingInProgress = true;

            Thread readThread = new Thread(() -> pairingReadLoop(s), "atv-pairing-read");
            readThread.setDaemon(true);
            readThread.start();

            // pairing_request { service_name: "atvremote", client_name: <name> }
            ByteArrayOutputStream request = new ByteArrayOutputStream();
            Protobuf.writeStringField(request, 1, "atvremote");
            Protobuf.writeStringField(request, 2, clientName);

            ByteArrayOutputStream msg = new ByteArrayOutputStream();
            Protobuf.writeVarintField(msg, 1, 2);    // protocol_version = 2
            Protobuf.writeVarintField(msg, 2, 200);  // status = STATUS_OK
            Protobuf.writeMessageField(msg, 10, request.toByteArray()); // pairing_request
            writePairingFrame(msg.toByteArray());
        } catch (Exception e) {
            closePairingSocket();
            notifyPairingFailed("Pairing failed: " + shortMsg(e));
        }
    }

    private void pairingReadLoop(SSLSocket s) {
        Protobuf.FrameSplitter splitter = new Protobuf.FrameSplitter();
        byte[] buffer = new byte[4096];
        try {
            InputStream in = s.getInputStream();
            while (!s.isClosed()) {
                int n = in.read(buffer);
                if (n < 0) {
                    break;
                }
                for (byte[] message : splitter.feed(buffer, 0, n)) {
                    handlePairingMessage(message);
                }
            }
        } catch (Exception ignored) {
            // pairing socket closed or failed
        } finally {
            if (pairingInProgress) {
                pairingInProgress = false;
                notifyPairingFailed("Pairing connection closed before completion");
            }
        }
    }

    private void handlePairingMessage(byte[] raw) {
        try {
            Protobuf.Reader r = new Protobuf.Reader(raw);
            long status = 200;
            byte[] requestAck = null, options = null, configurationAck = null, secretAck = null;
            while (r.next()) {
                switch (r.fieldNumber) {
                    case 2:  status = r.readVarint(); break;
                    case 11: requestAck = r.readBytes(); break;
                    case 20: options = r.readBytes(); break;
                    case 31: configurationAck = r.readBytes(); break;
                    case 41: secretAck = r.readBytes(); break;
                    default: r.skip();
                }
            }

            if (status != 200) {
                pairingInProgress = false;
                closePairingSocket();
                notifyPairingFailed("TV refused pairing (status " + status + ")");
                return;
            }

            if (requestAck != null) {
                ByteArrayOutputStream encoding = new ByteArrayOutputStream();
                Protobuf.writeVarintField(encoding, 1, 3); // ENCODING_TYPE_HEXADECIMAL
                Protobuf.writeVarintField(encoding, 2, 6); // symbol_length = 6

                ByteArrayOutputStream opts = new ByteArrayOutputStream();
                Protobuf.writeMessageField(opts, 1, encoding.toByteArray()); // input_encodings
                Protobuf.writeVarintField(opts, 3, 1);                        // preferred_role = INPUT

                ByteArrayOutputStream msg = new ByteArrayOutputStream();
                Protobuf.writeVarintField(msg, 1, 2);
                Protobuf.writeVarintField(msg, 2, 200);
                Protobuf.writeMessageField(msg, 20, opts.toByteArray());      // options
                writePairingFrame(msg.toByteArray());
                return;
            }

            if (options != null) {
                ByteArrayOutputStream encoding = new ByteArrayOutputStream();
                Protobuf.writeVarintField(encoding, 1, 3); // HEXADECIMAL
                Protobuf.writeVarintField(encoding, 2, 6); // symbol_length

                ByteArrayOutputStream configuration = new ByteArrayOutputStream();
                Protobuf.writeMessageField(configuration, 1, encoding.toByteArray()); // encoding
                Protobuf.writeVarintField(configuration, 2, 1);                       // client_role = INPUT

                ByteArrayOutputStream msg = new ByteArrayOutputStream();
                Protobuf.writeVarintField(msg, 1, 2);
                Protobuf.writeVarintField(msg, 2, 200);
                Protobuf.writeMessageField(msg, 30, configuration.toByteArray());     // configuration
                writePairingFrame(msg.toByteArray());
                return;
            }

            if (configurationAck != null) {
                // TV is now showing the 6-digit hex code
                notifyPairingCodeRequested();
                return;
            }

            if (secretAck != null) {
                pairingInProgress = false;
                // The TV has confirmed the code, so this identity is now trusted.
                certStore.commitPendingPin(host, PAIR_PORT);
                closePairingSocket();
                notifyPairingSucceeded();
            }
        } catch (Exception e) {
            pairingInProgress = false;
            closePairingSocket();
            notifyPairingFailed("Pairing error: " + shortMsg(e));
        }
    }

    void submitPairingCode(String code) {
        io.execute(() -> {
            if (!pairingInProgress || pairingSocket == null) {
                notifyPairingFailed("No pairing in progress");
                return;
            }
            String cleaned = code == null ? "" : code.trim().toLowerCase(Locale.ROOT);
            if (cleaned.length() != 6) {
                notifyPairingFailed("The code must be 6 hex characters (e.g. a1b2c3)");
                return;
            }
            final byte[] codeBytes;
            try {
                codeBytes = hexToBytes(cleaned.substring(2));
            } catch (IllegalArgumentException e) {
                notifyPairingFailed("The code must be hexadecimal (0-9, a-f)");
                return;
            }
            final int expectedFirst;
            try {
                expectedFirst = Integer.parseInt(cleaned.substring(0, 2), 16);
            } catch (NumberFormatException e) {
                notifyPairingFailed("The code must be hexadecimal (0-9, a-f)");
                return;
            }

            try {
                X509Certificate clientCert = certStore.getCertificate();
                MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
                sha256.update(minBytes(CertStore.modulusOf(clientCert)));
                sha256.update(minBytes(CertStore.exponentOf(clientCert)));
                sha256.update(minBytes(serverModulus));
                sha256.update(minBytes(serverExponent));
                sha256.update(codeBytes);
                byte[] hash = sha256.digest();

                if ((hash[0] & 0xFF) != expectedFirst) {
                    pairingInProgress = false;
                    closePairingSocket();
                    notifyPairingFailed("Incorrect code — the first byte did not match. "
                            + "Check the code on the TV and try again.");
                    return;
                }

                ByteArrayOutputStream secret = new ByteArrayOutputStream();
                Protobuf.writeBytesField(secret, 1, hash); // secret

                ByteArrayOutputStream msg = new ByteArrayOutputStream();
                Protobuf.writeVarintField(msg, 1, 2);
                Protobuf.writeVarintField(msg, 2, 200);
                Protobuf.writeMessageField(msg, 40, secret.toByteArray()); // secret
                writePairingFrame(msg.toByteArray());
                // secret_ack arrives on the pairing read loop
            } catch (Exception e) {
                pairingInProgress = false;
                closePairingSocket();
                notifyPairingFailed("Pairing failed: " + shortMsg(e));
            }
        });
    }

    void cancelPairing() {
        pairingInProgress = false;
        closePairingSocket();
    }

    private void closePairingSocket() {
        SSLSocket s = pairingSocket;
        pairingSocket = null;
        pairingOutput = null;
        serverModulus = null;
        serverExponent = null;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) { }
        }
    }

    private void writePairingFrame(byte[] message) {
        SSLSocket s = pairingSocket;
        OutputStream out = pairingOutput;
        if (s == null || out == null) {
            return;
        }
        try {
            byte[] frame = Protobuf.frame(message);
            synchronized (s) {
                out.write(frame);
                out.flush();
            }
        } catch (IOException e) {
            pairingInProgress = false;
            closePairingSocket();
            notifyPairingFailed("Pairing connection lost");
        }
    }

    // ================= helpers =================

    private static byte[] minBytes(BigInteger value) {
        byte[] raw = value.toByteArray();
        int start = 0;
        while (start < raw.length - 1 && raw[start] == 0) {
            start++;
        }
        if (start == 0) {
            return raw;
        }
        byte[] out = new byte[raw.length - start];
        System.arraycopy(raw, start, out, 0, out.length);
        return out;
    }

    private static byte[] hexToBytes(String hex) {
        int len = hex.length();
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            int hi = Character.digit(hex.charAt(i), 16);
            int lo = Character.digit(hex.charAt(i + 1), 16);
            if (hi < 0 || lo < 0) {
                throw new IllegalArgumentException("not hex");
            }
            out[i / 2] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    /** Android TV certificates carry the device name and MAC in the CN, e.g. "atvremote/<model>/<MAC>". */
    private static String macFromCertificate(X509Certificate cert) {
        try {
            String dn = cert.getSubjectX500Principal().getName();
            String cn = null;
            for (String part : dn.split(",")) {
                String p = part.trim();
                if (p.toUpperCase(Locale.ROOT).startsWith("CN=")) {
                    cn = p.substring(3);
                    break;
                }
            }
            if (cn == null) {
                return null;
            }
            String[] segments = cn.split("/");
            for (int i = segments.length - 1; i >= 0; i--) {
                String seg = segments[i].trim();
                if (seg.matches("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}")) {
                    return seg.toUpperCase(Locale.ROOT);
                }
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String shortMsg(Exception e) {
        String msg = e.getMessage();
        return msg == null ? e.getClass().getSimpleName() : msg;
    }

    private void notifyConnected() {
        mainHandler.post(listener::onConnected);
    }

    private void notifyDisconnected(String reason) {
        mainHandler.post(() -> listener.onDisconnected(reason));
    }

    private void notifyPairingCodeRequested() {
        mainHandler.post(listener::onPairingCodeRequested);
    }

    private void notifyPairingSucceeded() {
        mainHandler.post(listener::onPairingSucceeded);
    }

    private void notifyPairingFailed(String reason) {
        mainHandler.post(() -> listener.onPairingFailed(reason));
    }

    void shutdown() {
        closedByUser = true;
        pairingInProgress = false;
        closeRemoteSocket();
        closePairingSocket();
        io.shutdownNow();
        try {
            io.awaitTermination(1, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
