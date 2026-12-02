package com.umote.remote;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Minimal RFC 6455 WebSocket client for local television protocols (Samsung
 * Tizen on ports 8001/8002 and LG webOS SSAP + pointer socket on ports
 * 3000/3001).
 *
 * Security invariants:
 *  - Every connect and send call enforces {@link LocalNetwork#requirePermission()}
 *    and {@link LocalNetwork#resolveLocal(String)}.
 *  - TLS connections ({@code wss://}) always use {@link CertStore#createServerPinnedSslContext}
 *    so server certificates are pinned upon pairing approval and verified on
 *    every subsequent connection; trust-all TrustManagers are never used.
 *  - Handshake verifies {@code HTTP/1.1 101} and {@code Sec-WebSocket-Accept}.
 *  - Incoming frames are strictly bounded to {@link #MAX_FRAME_BYTES}.
 */
public final class LanWebSocket implements Closeable {

    public static final int MAX_FRAME_BYTES = 64 * 1024;
    private static final String WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int OPCODE_CONTINUATION = 0x0;
    private static final int OPCODE_TEXT = 0x1;
    private static final int OPCODE_BINARY = 0x2;
    private static final int OPCODE_CLOSE = 0x8;
    private static final int OPCODE_PING = 0x9;
    private static final int OPCODE_PONG = 0xA;

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final SecureRandom random = new SecureRandom();
    private volatile boolean open = true;

    private LanWebSocket(Socket socket, InputStream in, OutputStream out) {
        this.socket = socket;
        this.in = in;
        this.out = out;
    }

    public static LanWebSocket connect(
            String host,
            int port,
            String pathAndQuery,
            boolean tls,
            CertStore certStore,
            CertStore.PinMode pinMode,
            int connectTimeoutMs,
            int readTimeoutMs) throws IOException {
        InetAddress address = LocalNetwork.resolveLocal(host);
        if (!LocalNetwork.isAllowedPort(port, address)) {
            throw new IOException("Port " + port + " is not an allowed local TV WebSocket port");
        }
        if (pathAndQuery == null || pathAndQuery.isEmpty() || !pathAndQuery.startsWith("/")
                || pathAndQuery.indexOf('\r') >= 0 || pathAndQuery.indexOf('\n') >= 0
                || pathAndQuery.indexOf(' ') >= 0) {
            throw new IOException("Invalid WebSocket request path");
        }

        Socket raw = null;
        try {
            if (tls) {
                if (certStore == null) {
                    throw new IOException("TLS WebSocket requires a CertStore for certificate pinning");
                }
                SSLSocketFactory factory = certStore
                        .createServerPinnedSslContext(host, port, pinMode)
                        .getSocketFactory();
                SSLSocket sslSocket = (SSLSocket) factory.createSocket();
                sslSocket.setEnabledProtocols(new String[]{"TLSv1.2", "TLSv1.3"});
                sslSocket.connect(new InetSocketAddress(address, port), connectTimeoutMs);
                sslSocket.setSoTimeout(readTimeoutMs);
                sslSocket.startHandshake();
                raw = sslSocket;
            } else {
                Socket plain = new Socket();
                plain.connect(new InetSocketAddress(address, port), connectTimeoutMs);
                plain.setSoTimeout(readTimeoutMs);
                raw = plain;
            }

            InputStream in = raw.getInputStream();
            OutputStream out = raw.getOutputStream();

            byte[] nonce = new byte[16];
            new SecureRandom().nextBytes(nonce);
            String secKey = CertStore.base64Encode(nonce);
            String expectedAccept = computeAcceptKey(secKey);

            StringBuilder req = new StringBuilder();
            req.append("GET ").append(pathAndQuery).append(" HTTP/1.1\r\n");
            req.append("Host: ").append(LocalNetwork.hostHeader(address, port)).append("\r\n");
            req.append("Upgrade: websocket\r\n");
            req.append("Connection: Upgrade\r\n");
            req.append("Sec-WebSocket-Key: ").append(secKey).append("\r\n");
            req.append("Sec-WebSocket-Version: 13\r\n");
            req.append("User-Agent: U-Mote/2\r\n\r\n");
            out.write(req.toString().getBytes(StandardCharsets.ISO_8859_1));
            out.flush();

            verifyHandshake(in, expectedAccept);
            return new LanWebSocket(raw, in, out);
        } catch (Exception e) {
            if (raw != null) {
                try {
                    raw.close();
                } catch (IOException ignored) { }
            }
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException("WebSocket connection failed: " + e.getMessage(), e);
        }
    }

    static String computeAcceptKey(String secWebSocketKey) throws IOException {
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            byte[] digest = sha1.digest(
                    (secWebSocketKey + WS_GUID).getBytes(StandardCharsets.ISO_8859_1));
            return CertStore.base64Encode(digest);
        } catch (Exception e) {
            throw new IOException("SHA-1 unavailable for WebSocket handshake", e);
        }
    }

    private static void verifyHandshake(InputStream in, String expectedAccept) throws IOException {
        int[] budget = {8192};
        String statusLine = readHeaderLine(in, budget);
        if (statusLine == null || !statusLine.startsWith("HTTP/1.1 101")) {
            throw new IOException("WebSocket upgrade rejected: " + (statusLine == null ? "EOF" : statusLine));
        }
        String acceptHeader = null;
        String line;
        while ((line = readHeaderLine(in, budget)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                String k = line.substring(0, colon).trim();
                String v = line.substring(colon + 1).trim();
                if ("Sec-WebSocket-Accept".equalsIgnoreCase(k)) {
                    acceptHeader = v;
                }
            }
        }
        if (acceptHeader == null || !acceptHeader.equals(expectedAccept)) {
            throw new IOException("Invalid Sec-WebSocket-Accept header from TV");
        }
    }

    private static String readHeaderLine(InputStream in, int[] budget) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) >= 0) {
            if (--budget[0] < 0) throw new IOException("WebSocket handshake headers too large");
            if (b == '\n') break;
            if (b != '\r') buf.write(b);
        }
        if (b < 0 && buf.size() == 0) return null;
        return new String(buf.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    public boolean isOpen() {
        return open && !socket.isClosed() && socket.isConnected();
    }

    public void setSoTimeout(int timeoutMs) throws IOException {
        socket.setSoTimeout(timeoutMs);
    }

    public synchronized void sendText(String text) throws IOException {
        LocalNetwork.requirePermission();
        if (!isOpen()) throw new IOException("WebSocket is closed");
        byte[] payload = (text == null ? "" : text).getBytes(StandardCharsets.UTF_8);
        writeMaskedFrame(OPCODE_TEXT, payload);
    }

    private synchronized void writeMaskedFrame(int opcode, byte[] payload) throws IOException {
        if (payload.length > MAX_FRAME_BYTES) {
            throw new IOException("WebSocket outbound frame exceeds limit");
        }
        byte[] mask = new byte[4];
        random.nextBytes(mask);

        ByteArrayOutputStream frame = new ByteArrayOutputStream(payload.length + 14);
        frame.write(0x80 | (opcode & 0x0f));
        if (payload.length <= 125) {
            frame.write(0x80 | payload.length);
        } else {
            frame.write(0x80 | 126);
            frame.write((payload.length >>> 8) & 0xff);
            frame.write(payload.length & 0xff);
        }
        frame.write(mask);
        for (int i = 0; i < payload.length; i++) {
            frame.write((payload[i] ^ mask[i & 3]) & 0xff);
        }
        out.write(frame.toByteArray());
        out.flush();
    }

    /**
     * Reads the next text message from the WebSocket, automatically answering
     * Ping frames and returning {@code null} when a Close frame or EOF arrives.
     */
    public String readTextMessage() throws IOException {
        LocalNetwork.requirePermission();
        ByteArrayOutputStream messageBuffer = new ByteArrayOutputStream();
        while (isOpen()) {
            int b0 = in.read();
            if (b0 < 0) {
                close();
                return null;
            }
            int b1 = in.read();
            if (b1 < 0) {
                close();
                throw new EOFException("Truncated WebSocket frame header");
            }
            boolean fin = (b0 & 0x80) != 0;
            int opcode = b0 & 0x0f;
            boolean masked = (b1 & 0x80) != 0;
            long len = b1 & 0x7f;
            if (len == 126) {
                int hi = readByte(in);
                int lo = readByte(in);
                len = ((hi & 0xff) << 8) | (lo & 0xff);
            } else if (len == 127) {
                long v = 0;
                for (int i = 0; i < 8; i++) {
                    v = (v << 8) | (readByte(in) & 0xffL);
                }
                len = v;
            }
            if (len < 0 || len > MAX_FRAME_BYTES || messageBuffer.size() + len > MAX_FRAME_BYTES) {
                close();
                throw new IOException("WebSocket incoming frame exceeds local limit");
            }
            byte[] mask = null;
            if (masked) {
                mask = new byte[4];
                readFully(in, mask);
            }
            byte[] payload = new byte[(int) len];
            readFully(in, payload);
            if (masked) {
                for (int i = 0; i < payload.length; i++) {
                    payload[i] = (byte) (payload[i] ^ mask[i & 3]);
                }
            }

            if (opcode == OPCODE_PING) {
                writeMaskedFrame(OPCODE_PONG, payload);
                continue;
            }
            if (opcode == OPCODE_PONG) {
                continue;
            }
            if (opcode == OPCODE_CLOSE) {
                close();
                return null;
            }
            if (opcode == OPCODE_TEXT || opcode == OPCODE_BINARY || opcode == OPCODE_CONTINUATION) {
                messageBuffer.write(payload);
                if (fin) {
                    return new String(messageBuffer.toByteArray(), StandardCharsets.UTF_8);
                }
            }
        }
        return null;
    }

    private static int readByte(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) throw new EOFException("Unexpected EOF in WebSocket frame");
        return b;
    }

    private static void readFully(InputStream in, byte[] buf) throws IOException {
        int offset = 0;
        while (offset < buf.length) {
            int n = in.read(buf, offset, buf.length - offset);
            if (n < 0) throw new EOFException("Unexpected EOF in WebSocket payload");
            offset += n;
        }
    }

    @Override
    public synchronized void close() {
        if (!open) return;
        open = false;
        try {
            writeMaskedFrame(OPCODE_CLOSE, new byte[0]);
        } catch (IOException ignored) { }
        try {
            socket.close();
        } catch (IOException ignored) { }
    }
}
