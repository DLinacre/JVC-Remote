package com.umote.remote;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Minimal HTTP/1.1 client for local-network television APIs.
 *
 * It exists so U-Mote can switch off Android's global cleartext-HTTP permission
 * while still talking to TVs that only expose plain HTTP on the LAN (Vestel
 * DIAL, Roku ECP, DIAL descriptions). The socket is opened directly to the
 * user-selected local address; redirects are not followed and the body is
 * capped, so a TV cannot turn this into a general-purpose proxy.
 */
final class LanHttp {

    static final int DEFAULT_CONNECT_TIMEOUT_MS = 2200;
    static final int DEFAULT_READ_TIMEOUT_MS = 3000;
    private static final int MAX_BODY_BYTES = 64 * 1024;

    static final class Response {
        final int code;
        final Map<String, String> headers;
        final byte[] body;

        Response(int code, Map<String, String> headers, byte[] body) {
            this.code = code;
            this.headers = Collections.unmodifiableMap(headers);
            this.body = body;
        }

        String header(String name) {
            return headers.get(name.toLowerCase(Locale.US));
        }

        String bodyText() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    private LanHttp() { }

    static Response get(String url) throws IOException {
        return request("GET", url, null, null, DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS);
    }

    static Response post(String url, byte[] body, String contentType) throws IOException {
        return request("POST", url, body, contentType,
                DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS);
    }

    static Response request(String method, String url, byte[] body, String contentType,
                            int connectTimeoutMs, int readTimeoutMs) throws IOException {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (RuntimeException e) {
            throw new IOException("Bad local URL", e);
        }
        if (!"http".equalsIgnoreCase(uri.getScheme())) {
            throw new IOException("Only local http:// URLs use this client");
        }
        String host = uri.getHost();
        if (host == null || host.isEmpty()) throw new IOException("URL has no host");
        int port = uri.getPort() > 0 ? uri.getPort() : 80;
        String path = uri.getRawPath();
        if (path == null || path.isEmpty()) path = "/";
        if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();

        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), connectTimeoutMs);
            socket.setSoTimeout(readTimeoutMs);
            OutputStream out = socket.getOutputStream();
            StringBuilder head = new StringBuilder();
            head.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
            head.append("Host: ").append(host).append(':').append(port).append("\r\n");
            head.append("Connection: close\r\n");
            head.append("Accept: */*\r\n");
            head.append("User-Agent: U-Mote/2\r\n");
            if (body != null) {
                head.append("Content-Type: ")
                        .append(contentType == null ? "application/octet-stream" : contentType)
                        .append("\r\n");
                head.append("Content-Length: ").append(body.length).append("\r\n");
            }
            head.append("\r\n");
            out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
            if (body != null) out.write(body);
            out.flush();

            return parse(socket.getInputStream());
        }
    }

    private static Response parse(InputStream in) throws IOException {
        int[] budget = {MAX_BODY_BYTES + 16 * 1024};
        String status = readLine(in, budget);
        if (status == null || !status.startsWith("HTTP/")) {
            throw new IOException("Not an HTTP response");
        }
        int code = 0;
        String[] parts = status.split(" ");
        if (parts.length >= 2) {
            try {
                code = Integer.parseInt(parts[1]);
            } catch (NumberFormatException ignored) { }
        }
        Map<String, String> headers = new LinkedHashMap<>();
        String line;
        while ((line = readLine(in, budget)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                headers.put(line.substring(0, colon).trim().toLowerCase(Locale.US),
                        line.substring(colon + 1).trim());
            }
        }
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        String transfer = headers.get("transfer-encoding");
        if (transfer != null && transfer.toLowerCase(Locale.US).contains("chunked")) {
            while (true) {
                String sizeLine = readLine(in, budget);
                if (sizeLine == null) break;
                int semicolon = sizeLine.indexOf(';');
                if (semicolon >= 0) sizeLine = sizeLine.substring(0, semicolon);
                int size;
                try {
                    size = Integer.parseInt(sizeLine.trim(), 16);
                } catch (NumberFormatException e) {
                    break;
                }
                if (size <= 0) break;
                copy(in, body, size);
                readLine(in, budget); // CRLF after each chunk
            }
        } else {
            String length = headers.get("content-length");
            if (length != null) {
                try {
                    int wanted = Math.min(Integer.parseInt(length.trim()), MAX_BODY_BYTES);
                    copy(in, body, wanted);
                } catch (NumberFormatException ignored) { }
            } else {
                byte[] buffer = new byte[2048];
                int n;
                while (body.size() < MAX_BODY_BYTES && (n = in.read(buffer)) > 0) {
                    body.write(buffer, 0, n);
                }
            }
        }
        return new Response(code, headers, body.toByteArray());
    }

    private static String readLine(InputStream in, int[] budget) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) >= 0) {
            if (--budget[0] < 0) throw new IOException("Response headers too large");
            if (b == '\n') break;
            if (b != '\r') line.write(b);
        }
        if (b < 0 && line.size() == 0) return null;
        return new String(line.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static void copy(InputStream in, ByteArrayOutputStream out, int count)
            throws IOException {
        byte[] buffer = new byte[1024];
        int remaining = Math.min(count, MAX_BODY_BYTES - out.size());
        while (remaining > 0) {
            int n = in.read(buffer, 0, Math.min(buffer.length, remaining));
            if (n < 0) break;
            out.write(buffer, 0, n);
            remaining -= n;
        }
    }
}
