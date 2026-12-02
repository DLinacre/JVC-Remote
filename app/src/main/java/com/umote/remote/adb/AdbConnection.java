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

    private static final int CONNECT_TIMEOUT_MS = 3_500;
    private static final int READ_TIMEOUT_MS = 8_000;
    private static final int FAST_SHELL_TIMEOUT_MS = 4_500;
    private static final int FIRST_PAIRING_TIMEOUT_MS = 7_000;
    private static final int MAX_OUTPUT = 64 * 1024;

    private final String host;
    private final int port;
    private final AdbKey key;
    private final AtomicInteger nextLocalId = new AtomicInteger(1);

    private volatile Socket socket;
    private InputStream input;
    private OutputStream output;
    private volatile boolean connected;
    private volatile boolean waitingForPairingApproval;
    private String banner = "";
    private volatile boolean pairingPromptPossible;
    private int shellLocalId = -1;
    private int shellRemoteId = -1;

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
            candidate.setKeepAlive(true);
            socket = candidate;
            input = candidate.getInputStream();
            output = candidate.getOutputStream();
            shellLocalId = -1;
            shellRemoteId = -1;
            waitingForPairingApproval = false;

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
                        waitingForPairingApproval = false;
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
                                waitingForPairingApproval = true;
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
            waitingForPairingApproval = false;
            closeQuietly(candidate);
            socket = null;
            input = null;
            output = null;
            connected = false;
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException("ADB handshake failed", e);
        }
    }

    /**
     * If a connection attempt is currently blocked waiting for the user to approve
     * "Allow USB debugging?" on the TV screen, closing the pre-approval socket
     * wakes up the blocked thread so a fresh socket can authenticate immediately
     * once the user has clicked Allow on the TV and pressed a remote button.
     */
    public void interruptPairingWaitIfNotConnected() {
        if (!connected && waitingForPairingApproval) {
            closeQuietly(socket);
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
            if (packet.arg1 == shellLocalId && packet.command == AdbProtocol.A_WRTE) {
                AdbProtocol.write(output, AdbProtocol.A_OKAY, shellLocalId, packet.arg0, new byte[0]);
                continue;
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

    /**
     * Pre-opens the persistent interactive {@code shell:} stream right after
     * {@link #connect()} so the very first button press has zero stream-setup
     * overhead.
     */
    public synchronized void warmShell() throws IOException {
        LocalNetwork.requirePermission();
        if (!connected) connect();
        if (shellRemoteId < 0) {
            openPersistentShell();
        }
    }

    /**
     * Ultra-low-latency command execution over a persistent warm interactive
     * {@code shell:} stream. Avoids forking a new {@code /system/bin/sh} per
     * button press and returns as soon as {@code adbd} acknowledges the write
     * ({@code A_OKAY}, ~2-5ms on LAN).
     */
    public synchronized void sendShellLine(String commandLine) throws IOException {
        LocalNetwork.requirePermission();
        if (!connected) connect();
        if (shellRemoteId < 0) {
            openPersistentShell();
        }
        writeToPersistentShell(commandLine + "\n");
    }

    private void openPersistentShell() throws IOException {
        shellLocalId = nextLocalId.getAndIncrement();
        shellRemoteId = -1;
        if (socket != null) socket.setSoTimeout(FAST_SHELL_TIMEOUT_MS);
        try {
            drainPendingInput();
            byte[] service = "shell:\0".getBytes(StandardCharsets.UTF_8);
            AdbProtocol.write(output, AdbProtocol.A_OPEN, shellLocalId, 0, service);
            long deadline = System.currentTimeMillis() + FAST_SHELL_TIMEOUT_MS;
            while (System.currentTimeMillis() < deadline) {
                AdbProtocol.Packet packet = AdbProtocol.read(input);
                if (packet.command == AdbProtocol.A_OKAY && packet.arg1 == shellLocalId) {
                    shellRemoteId = packet.arg0;
                    writeToPersistentShell("set +m; PS1=''; stty -echo >/dev/null 2>&1\n");
                    return;
                }
                if (packet.command == AdbProtocol.A_WRTE) {
                    AdbProtocol.write(output, AdbProtocol.A_OKAY, packet.arg1, packet.arg0, new byte[0]);
                } else if (packet.command == AdbProtocol.A_CLSE) {
                    AdbProtocol.write(output, AdbProtocol.A_CLSE, packet.arg1, packet.arg0, new byte[0]);
                    if (packet.arg1 == shellLocalId) {
                        throw new IOException("Fire TV closed persistent shell stream");
                    }
                } else if (packet.command == AdbProtocol.A_FAIL && packet.arg1 == shellLocalId) {
                    throw new IOException("Fire TV refused persistent shell stream");
                }
            }
            throw new IOException("Timed out opening persistent Fire TV shell");
        } finally {
            if (socket != null && !socket.isClosed()) {
                try {
                    socket.setSoTimeout(READ_TIMEOUT_MS);
                } catch (IOException ignored) { }
            }
        }
    }

    private void drainPendingInput() throws IOException {
        if (input == null || output == null) return;
        int safety = 0;
        while (input.available() > 0 && safety++ < 32) {
            AdbProtocol.Packet packet = AdbProtocol.read(input);
            if (packet.command == AdbProtocol.A_WRTE) {
                AdbProtocol.write(output, AdbProtocol.A_OKAY, packet.arg1, packet.arg0, new byte[0]);
            } else if (packet.command == AdbProtocol.A_CLSE) {
                AdbProtocol.write(output, AdbProtocol.A_CLSE, packet.arg1, packet.arg0, new byte[0]);
                if (packet.arg1 == shellLocalId) {
                    shellRemoteId = -1;
                }
            }
        }
    }

    private void writeToPersistentShell(String payload) throws IOException {
        if (socket != null) socket.setSoTimeout(FAST_SHELL_TIMEOUT_MS);
        try {
            drainPendingInput();
            if (shellRemoteId < 0) {
                openPersistentShell();
            }
            byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
            AdbProtocol.write(output, AdbProtocol.A_WRTE, shellLocalId, shellRemoteId, bytes);
            long deadline = System.currentTimeMillis() + FAST_SHELL_TIMEOUT_MS;
            while (System.currentTimeMillis() < deadline) {
                AdbProtocol.Packet packet = AdbProtocol.read(input);
                if (packet.command == AdbProtocol.A_WRTE) {
                    AdbProtocol.write(output, AdbProtocol.A_OKAY, packet.arg1, packet.arg0, new byte[0]);
                    continue;
                }
                if (packet.command == AdbProtocol.A_OKAY && packet.arg1 == shellLocalId) {
                    return;
                }
                if (packet.command == AdbProtocol.A_CLSE) {
                    AdbProtocol.write(output, AdbProtocol.A_CLSE, packet.arg1, packet.arg0, new byte[0]);
                    if (packet.arg1 == shellLocalId) {
                        shellRemoteId = -1;
                        throw new IOException("Persistent shell closed");
                    }
                    continue;
                }
                if (packet.command == AdbProtocol.A_FAIL && packet.arg1 == shellLocalId) {
                    shellRemoteId = -1;
                    throw new IOException("Persistent shell failed");
                }
            }
            shellRemoteId = -1;
            throw new IOException("Timed out waiting for Fire TV shell ACK");
        } finally {
            if (socket != null && !socket.isClosed()) {
                try {
                    socket.setSoTimeout(READ_TIMEOUT_MS);
                } catch (IOException ignored) { }
            }
        }
    }

    @Override
    public synchronized void close() {
        connected = false;
        shellLocalId = -1;
        shellRemoteId = -1;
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
