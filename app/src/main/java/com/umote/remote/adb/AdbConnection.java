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
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One authenticated ADB connection to a Fire TV.
 *
 * Flow: CNXN, AUTH(TOKEN), AUTH(SIGNATURE), and on first use AUTH(RSAPUBLICKEY),
 * which makes the Fire TV show its "Allow USB debugging?" dialog. Once CNXN is
 * accepted, each command opens an isolated shell stream and waits for stream
 * completion ({@code A_CLSE}) and exit status verification.
 */
public final class AdbConnection implements Closeable {

    public static final String EXIT_MARKER_PREFIX = "__UMOTE_EXIT:";
    public static final String EXIT_MARKER_SUFFIX = "__";

    private static final int DEFAULT_CONNECT_TIMEOUT_MS = 3_500;
    private static final int DEFAULT_READ_TIMEOUT_MS = 8_000;
    private static final int DEFAULT_FAST_SHELL_TIMEOUT_MS = 4_500;
    private static final int DEFAULT_FIRST_PAIRING_TIMEOUT_MS = 15_000;
    private static final int MAX_OUTPUT = 64 * 1024;

    public interface HandshakeListener {
        void onPairingRequired();
    }

    /** Result of a completed shell command stream including parsed exit status. */
    public static final class ShellResult {
        public final int exitCode;
        public final String output;
        public final boolean commandSent;

        public ShellResult(int exitCode, String output, boolean commandSent) {
            this.exitCode = exitCode;
            this.output = output == null ? "" : output;
            this.commandSent = commandSent;
        }

        public boolean isSuccess() {
            return exitCode == 0;
        }
    }

    /** Thrown when the socket failed before the command could be sent to the TV. */
    public static final class ShellNotSentException extends IOException {
        public ShellNotSentException(String message) {
            super(message);
        }

        public ShellNotSentException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** Thrown when a command was sent (`A_OPEN`) and timed out waiting for completion. */
    public static final class ShellTimeoutException extends IOException {
        public ShellTimeoutException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final String host;
    private final int port;
    private final AdbKey key;
    private final AtomicInteger nextLocalId = new AtomicInteger(1);

    private int connectTimeoutMs = DEFAULT_CONNECT_TIMEOUT_MS;
    private int readTimeoutMs = DEFAULT_READ_TIMEOUT_MS;
    private int fastShellTimeoutMs = DEFAULT_FAST_SHELL_TIMEOUT_MS;
    private int firstPairingTimeoutMs = DEFAULT_FIRST_PAIRING_TIMEOUT_MS;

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

    /** Package-private test hook so timeout unit tests execute in milliseconds. */
    public void setTimeoutsForTest(int connectMs, int readMs, int pairingMs) {
        this.connectTimeoutMs = connectMs;
        this.readTimeoutMs = readMs;
        this.fastShellTimeoutMs = readMs;
        this.firstPairingTimeoutMs = pairingMs;
    }

    public synchronized void connect() throws IOException {
        connect(null);
    }

    public synchronized void connect(HandshakeListener listener) throws IOException {
        LocalNetwork.requirePermission();
        if (connected && socket != null && !socket.isClosed()) return;
        close();
        InetAddress address = LocalNetwork.resolveLocal(host);
        if (!LocalNetwork.isAllowedPort(port, address)) {
            throw new IOException("Port " + port + " is not an allowed local TV port");
        }
        Socket candidate = new Socket();
        try {
            candidate.connect(new InetSocketAddress(address, port), connectTimeoutMs);
            candidate.setSoTimeout(readTimeoutMs);
            candidate.setTcpNoDelay(true);
            candidate.setKeepAlive(true);
            socket = candidate;
            input = candidate.getInputStream();
            output = candidate.getOutputStream();
            shellLocalId = -1;
            shellRemoteId = -1;
            waitingForPairingApproval = false;
            pairingPromptPossible = false;

            byte[] connectPayload = ("host::U-Mote\0").getBytes(StandardCharsets.UTF_8);
            AdbProtocol.write(output, AdbProtocol.A_CNXN, AdbProtocol.VERSION,
                    AdbProtocol.MAX_DATA, connectPayload);

            boolean sawPublicKeyRequest = false;
            long deadline = System.currentTimeMillis() + firstPairingTimeoutMs;
            while (System.currentTimeMillis() < deadline) {
                AdbProtocol.Packet packet = AdbProtocol.read(input);
                switch (packet.command) {
                    case AdbProtocol.A_CNXN:
                        banner = trim(packet.dataString());
                        waitingForPairingApproval = false;
                        connected = true;
                        candidate.setSoTimeout(readTimeoutMs);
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
                                if (listener != null) {
                                    listener.onPairingRequired();
                                }
                                candidate.setSoTimeout(firstPairingTimeoutMs);
                                deadline = System.currentTimeMillis() + firstPairingTimeoutMs;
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

    /** True when the last connect may have shown the on-TV authorisation dialog. */
    public boolean pairingPromptPossible() {
        return pairingPromptPossible;
    }

    public boolean isWaitingForPairingApproval() {
        return waitingForPairingApproval;
    }

    public String banner() {
        return banner;
    }

    public boolean isConnected() {
        Socket s = socket;
        return connected && s != null && !s.isClosed();
    }

    /**
     * Run one shell command, wait for stream closure ({@code A_CLSE}), and verify
     * shell completion and exit status. Transport acknowledgement ({@code A_OKAY})
     * alone is never treated as proof that the command succeeded.
     */
    public synchronized ShellResult shellWithExitStatus(String command) throws IOException {
        LocalNetwork.requirePermission();
        if (!isConnected() || output == null || input == null) {
            throw new ShellNotSentException("ADB connection is not open");
        }
        int localId = nextLocalId.getAndIncrement();
        String wrapped = "(" + command + "); echo " + EXIT_MARKER_PREFIX + "$?" + EXIT_MARKER_SUFFIX;
        byte[] service = ("shell:" + wrapped + "\0").getBytes(StandardCharsets.UTF_8);
        try {
            AdbProtocol.write(output, AdbProtocol.A_OPEN, localId, 0, service);
        } catch (IOException writeErr) {
            close();
            throw new ShellNotSentException("Failed to send shell command to Fire TV", writeErr);
        }

        int remoteId = -1;
        boolean sawOkay = false;
        StringBuilder result = new StringBuilder();
        long deadline = System.currentTimeMillis() + readTimeoutMs;
        while (System.currentTimeMillis() < deadline) {
            AdbProtocol.Packet packet;
            try {
                packet = AdbProtocol.read(input);
            } catch (java.net.SocketTimeoutException timeout) {
                close();
                throw new ShellTimeoutException("Fire TV timed out completing shell command", timeout);
            } catch (IOException readErr) {
                close();
                if (!sawOkay && result.length() == 0) {
                    throw new ShellNotSentException("Fire TV connection closed before command started", readErr);
                }
                throw readErr;
            }
            if (packet.arg1 != localId) {
                // Stream isolation: acknowledge/close any late packet for a prior stream
                // without mixing its payload into the current command's output.
                if (packet.command == AdbProtocol.A_WRTE) {
                    AdbProtocol.write(output, AdbProtocol.A_OKAY, packet.arg1, packet.arg0, new byte[0]);
                    if (packet.arg1 != shellLocalId) {
                        AdbProtocol.write(output, AdbProtocol.A_CLSE, packet.arg1, packet.arg0, new byte[0]);
                    }
                } else if (packet.command == AdbProtocol.A_CLSE) {
                    AdbProtocol.write(output, AdbProtocol.A_CLSE, packet.arg1, packet.arg0, new byte[0]);
                }
                continue;
            }
            switch (packet.command) {
                case AdbProtocol.A_OKAY:
                    sawOkay = true;
                    if (remoteId < 0) remoteId = packet.arg0;
                    break;
                case AdbProtocol.A_WRTE:
                    sawOkay = true;
                    if (remoteId < 0) remoteId = packet.arg0;
                    if (result.length() < MAX_OUTPUT) {
                        result.append(packet.dataString());
                    }
                    AdbProtocol.write(output, AdbProtocol.A_OKAY, localId, remoteId, new byte[0]);
                    break;
                case AdbProtocol.A_CLSE:
                    AdbProtocol.write(output, AdbProtocol.A_CLSE, localId,
                            remoteId < 0 ? packet.arg0 : remoteId, new byte[0]);
                    if (!sawOkay && result.length() == 0) {
                        return new ShellResult(-1, "Fire TV closed stream without executing command", true);
                    }
                    return parseShellResult(result.toString());
                case AdbProtocol.A_FAIL:
                    String reason = trim(packet.dataString());
                    return new ShellResult(-1,
                            reason.isEmpty() ? "Fire TV refused the command" : reason,
                            true);
                default:
                    break;
            }
        }
        close();
        throw new ShellTimeoutException("Timed out waiting for Fire TV shell stream completion", null);
    }

    /**
     * Parses the raw output of a shell stream wrapped with {@link #EXIT_MARKER_PREFIX}.
     * Requires the explicit exit status marker so an interrupted or unexecuted stream
     * is never mistaken for a completed command.
     */
    public static ShellResult parseShellResult(String raw) {
        if (raw == null) {
            return new ShellResult(-1, "Empty shell response", true);
        }
        int prefixIdx = raw.lastIndexOf(EXIT_MARKER_PREFIX);
        if (prefixIdx < 0) {
            return new ShellResult(-1,
                    raw.trim().isEmpty()
                            ? "Shell stream closed without reporting exit status"
                            : raw.trim(),
                    true);
        }
        int codeStart = prefixIdx + EXIT_MARKER_PREFIX.length();
        int suffixIdx = raw.indexOf(EXIT_MARKER_SUFFIX, codeStart);
        if (suffixIdx < 0) {
            return new ShellResult(-1, raw.trim(), true);
        }
        String codeText = raw.substring(codeStart, suffixIdx).trim();
        int exitCode;
        try {
            exitCode = Integer.parseInt(codeText);
        } catch (NumberFormatException e) {
            return new ShellResult(-1, raw.trim(), true);
        }
        String cleanOutput = (raw.substring(0, prefixIdx)
                + raw.substring(suffixIdx + EXIT_MARKER_SUFFIX.length())).trim();
        if (exitCode == 0 && !cleanOutput.isEmpty()) {
            String lower = cleanOutput.toLowerCase(Locale.ROOT);
            if (lower.startsWith("error:")
                    || lower.contains("\nerror:")
                    || lower.contains("exception")
                    || lower.contains("permission denied")
                    || lower.contains("not found")
                    || lower.contains("monkey aborted")
                    || lower.contains("killed")) {
                exitCode = 1;
            }
        }
        return new ShellResult(exitCode, cleanOutput, true);
    }

    /**
     * Run one shell command and return its combined output. This is intentionally
     * limited to short-lived commands; it is not a general shell.
     */
    public synchronized String shell(String command) throws IOException {
        LocalNetwork.requirePermission();
        if (!isConnected()) connect();
        int localId = nextLocalId.getAndIncrement();
        byte[] service = ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8);
        AdbProtocol.write(output, AdbProtocol.A_OPEN, localId, 0, service);

        int remoteId = -1;
        StringBuilder result = new StringBuilder();
        long deadline = System.currentTimeMillis() + readTimeoutMs;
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
            if (packet.arg1 != localId) {
                if (packet.command == AdbProtocol.A_WRTE) {
                    AdbProtocol.write(output, AdbProtocol.A_OKAY, packet.arg1, packet.arg0, new byte[0]);
                    AdbProtocol.write(output, AdbProtocol.A_CLSE, packet.arg1, packet.arg0, new byte[0]);
                } else if (packet.command == AdbProtocol.A_CLSE) {
                    AdbProtocol.write(output, AdbProtocol.A_CLSE, packet.arg1, packet.arg0, new byte[0]);
                }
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
     * Pre-opens an interactive {@code shell:} stream when requested explicitly.
     */
    public synchronized void warmShell() throws IOException {
        LocalNetwork.requirePermission();
        if (!isConnected()) connect();
        if (shellRemoteId < 0) {
            openPersistentShell();
        }
    }

    public synchronized void sendShellLine(String commandLine) throws IOException {
        LocalNetwork.requirePermission();
        if (!isConnected()) connect();
        if (shellRemoteId < 0) {
            openPersistentShell();
        }
        writeToPersistentShell(commandLine + "\n");
    }

    private void openPersistentShell() throws IOException {
        shellLocalId = nextLocalId.getAndIncrement();
        shellRemoteId = -1;
        if (socket != null) socket.setSoTimeout(fastShellTimeoutMs);
        try {
            drainPendingInput();
            byte[] service = "shell:\0".getBytes(StandardCharsets.UTF_8);
            AdbProtocol.write(output, AdbProtocol.A_OPEN, shellLocalId, 0, service);
            long deadline = System.currentTimeMillis() + fastShellTimeoutMs;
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
                    socket.setSoTimeout(readTimeoutMs);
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
        if (socket != null) socket.setSoTimeout(fastShellTimeoutMs);
        try {
            drainPendingInput();
            if (shellRemoteId < 0) {
                openPersistentShell();
            }
            byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
            AdbProtocol.write(output, AdbProtocol.A_WRTE, shellLocalId, shellRemoteId, bytes);
            long deadline = System.currentTimeMillis() + fastShellTimeoutMs;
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
                    socket.setSoTimeout(readTimeoutMs);
                } catch (IOException ignored) { }
            }
        }
    }

    @Override
    public synchronized void close() {
        connected = false;
        waitingForPairingApproval = false;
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
