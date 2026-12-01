package com.umote.remote.adb;

import com.umote.remote.LocalNetwork;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One authenticated ADB connection to a Fire TV.
 *
 * Flow: CNXN, AUTH(TOKEN), AUTH(SIGNATURE), and on first use AUTH(RSAPUBLICKEY),
 * which makes the Fire TV show its "Allow USB debugging?" dialog. Once CNXN is
 * accepted, each command opens a short shell stream.
 *
 * The connection is not thread-safe for concurrent commands; callers serialise
 * transmissions (the remote UI does).
 */
public final class AdbConnection implements Closeable {

    private static final int CONNECT_TIMEOUT_MS = 8_000;
    private static final int READ_TIMEOUT_MS = 12_000;
    private static final int FIRST_PAIRING_TIMEOUT_MS = 120_000;
    private static final int MAX_OUTPUT = 64 * 1024;

    private final String host;
    private final int port;
    private final AdbKey key;
    private final AtomicInteger nextLocalId = new AtomicInteger(1);

    private Socket socket;
    private InputStream input;
    private OutputStream output;
    private volatile boolean connected;
    private String banner = "";
    private boolean pairingPromptPossible;

    public AdbConnection(String host, int port, AdbKey key) {
        this.host = host;
        this.port = port;
        this.key = key;
    }

    public synchronized void connect() throws IOException {
        LocalNetwork.requirePermission();
        if (connected) return;
        InetAddress address = LocalNetwork.resolveLocal(host);
        if (!LocalNetwork.isAllowedPort(port, address)) {
            throw new IOException("Port " + port + " is not an allowed local TV port");
        }
        Socket candidate = new Socket();
        try {
            candidate.connect(new InetSocketAddress(address, port), CONNECT_TIMEOUT_MS);
            candidate.setSoTimeout(READ_TIMEOUT_MS);
            candidate.setTcpNoDelay(true);
            socket = candidate;
            input = candidate.getInputStream();
            output = candidate.getOutputStream();

            byte[] connectPayload = ("host::U-Mote\0").getBytes(StandardCharsets.UTF_8);
            AdbProtocol.write(output, AdbProtocol.A_CNXN, AdbProtocol.VERSION,
                    AdbProtocol.MAX_DATA, connectPayload);

            boolean sawPublicKeyRequest = false;
            long deadline = System.currentTimeMillis() + FIRST_PAIRING_TIMEOUT_MS;
            while (System.currentTimeMillis() < deadline) {
                AdbProtocol.Packet packet = AdbProtocol.read(input);
                switch (packet.command) {
                    case AdbProtocol.A_CNXN:
                        banner = trim(packet.dataString());
                        connected = true;
                        candidate.setSoTimeout(READ_TIMEOUT_MS);
                        return;
                    case AdbProtocol.A_AUTH:
                        if (packet.arg0 == AdbProtocol.AUTH_TOKEN) {
                            if (!sawPublicKeyRequest) {
                                AdbProtocol.write(output, AdbProtocol.A_AUTH,
                                        AdbProtocol.AUTH_SIGNATURE, 0, key.signToken(packet.data));
                                sawPublicKeyRequest = true;
                            } else {
                                // The TV did not recognise our signature: offer the
                                // public key and let the owner approve on screen.
                                pairingPromptPossible = true;
                                candidate.setSoTimeout(FIRST_PAIRING_TIMEOUT_MS);
                                AdbProtocol.write(output, AdbProtocol.A_AUTH,
                                        AdbProtocol.AUTH_RSAPUBLICKEY, 0, key.publicKeyPayload());
                            }
                        }
                        break;
                    case AdbProtocol.A_STLS:
                        throw new IOException("This Fire TV requires encrypted ADB; "
                                + "turn off wireless debugging encryption or use a cable");
                    default:
                        // Ignore unknown pre-connection packets.
                        break;
                }
            }
            throw new IOException("Timed out waiting for the Fire TV to accept debugging");
        } catch (Exception e) {
            closeQuietly(candidate);
            socket = null;
            input = null;
            output = null;
            connected = false;
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException("ADB handshake failed", e);
        }
    }

    /** True when the last connect may have shown the on-TV authorisation dialog. */
    public boolean pairingPromptPossible() {
        return pairingPromptPossible;
    }

    public String banner() {
        return banner;
    }

    public boolean isConnected() {
        return connected;
    }

    /**
     * Run one shell command and return its combined output. This is intentionally
     * limited to short-lived commands; it is not a general shell.
     */
    public synchronized String shell(String command) throws IOException {
        LocalNetwork.requirePermission();
        if (!connected) connect();
        int localId = nextLocalId.getAndIncrement();
        byte[] service = ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8);
        AdbProtocol.write(output, AdbProtocol.A_OPEN, localId, 0, service);

        int remoteId = -1;
        StringBuilder result = new StringBuilder();
        long deadline = System.currentTimeMillis() + READ_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            AdbProtocol.Packet packet;
            try {
                packet = AdbProtocol.read(input);
            } catch (java.net.SocketTimeoutException timeout) {
                close();
                throw new IOException("Fire TV stopped responding", timeout);
            }
            if (packet.arg1 != localId && packet.arg0 != localId) {
                // A packet for another stream; this client only runs one at a time.
                continue;
            }
            switch (packet.command) {
                case AdbProtocol.A_OKAY:
                    if (remoteId < 0) remoteId = packet.arg0;
                    break;
                case AdbProtocol.A_WRTE:
                    if (remoteId < 0) remoteId = packet.arg0;
                    if (result.length() < MAX_OUTPUT) {
                        result.append(packet.dataString());
                    }
                    AdbProtocol.write(output, AdbProtocol.A_OKAY, localId, remoteId,
                            new byte[0]);
                    break;
                case AdbProtocol.A_CLSE:
                    AdbProtocol.write(output, AdbProtocol.A_CLSE, localId,
                            remoteId < 0 ? packet.arg0 : remoteId, new byte[0]);
                    return result.toString();
                case AdbProtocol.A_FAIL:
                    throw new IOException("Fire TV refused the command: " + packet.dataString());
                default:
                    break;
            }
        }
        close();
        throw new IOException("Timed out running a command on the Fire TV");
    }

    @Override
    public synchronized void close() {
        connected = false;
        closeQuietly(socket);
        socket = null;
        input = null;
        output = null;
    }

    private static void closeQuietly(Socket socket) {
        if (socket == null) return;
        try {
            socket.close();
        } catch (IOException ignored) {
            // best effort
        }
    }

    private static String trim(String value) {
        int nul = value.indexOf('\0');
        return (nul >= 0 ? value.substring(0, nul) : value).trim();
    }
}
