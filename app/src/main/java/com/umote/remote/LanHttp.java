package com.umote.remote;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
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
 * DIAL, Roku ECP, DIAL descriptions). The URL is validated before any socket is
 * opened: it must resolve only to a private, link-local or loopback address and
 * use a known TV port. The validated address is used for the connection so a
 * DNS answer cannot change after validation. Redirects are refused, never
 * followed, and every response body is strictly bounded.
 */
final class LanHttp {

    static final int DEFAULT_CONNECT_TIMEOUT_MS = 2200;
    static final int DEFAULT_READ_TIMEOUT_MS = 3000;
    static final int MAX_BODY_BYTES = 64 * 1024;
    private static final int MAX_HEADER_BYTES = 16 * 1024;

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

        boolean isSuccess() {
            return code >= 200 && code < 300;
        }
    }

    private LanHttp() { }

    static Response get(String url) throws IOException {
        return request("GET", url, null, null, null, DEFAULT_CONNECT_TIMEOUT_MS,
                DEFAULT_READ_TIMEOUT_MS, false);
    }

    /**
     * Fetches an SSDP/UPnP XML description URL advertised by a verified local
     * LAN responder. Many Smart TVs (LG webOS, Samsung, Vestel, Sony) bind their
     * UPnP description XML to a dynamic unprivileged port (>= 1024).
     */
    static Response getUpnpDescription(String url) throws IOException {
        return request("GET", url, null, null, null, 1500, 2000, true);
    }

    static Response post(String url, byte[] body, String contentType) throws IOException {
        return request("POST", url, body, contentType, null,
                DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS, false);
    }

    static Response post(String url, byte[] body, String contentType,
                         Map<String, String> extraHeaders) throws IOException {
        return request("POST", url, body, contentType, extraHeaders,
                DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS, false);
    }

    static Response request(String method, String url, byte[] body, String contentType,
                            int connectTimeoutMs, int readTimeoutMs) throws IOException {
        return request(method, url, body, contentType, null, connectTimeoutMs, readTimeoutMs, false);
    }

    static Response request(String method, String url, byte[] body, String contentType,
                            Map<String, String> extraHeaders,
                            int connectTimeoutMs, int readTimeoutMs) throws IOException {
        return request(method, url, body, contentType, extraHeaders,
                connectTimeoutMs, readTimeoutMs, false);
    }

    private static Response request(String method, String url, byte[] body, String contentType,
                            Map<String, String> extraHeaders,
                            int connectTimeoutMs, int readTimeoutMs,
                            boolean allowDynamicUpnpPort) throws IOException {
        if (method == null || !method.matches("[A-Z]{3,8}")) {
            throw new IOException("Unsupported HTTP method");
        }
        if (contentType != null && (contentType.indexOf('\r') >= 0 || contentType.indexOf('\n') >= 0)) {
            throw new IOException("Invalid content type");
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (RuntimeException e) {
            throw new IOException("Bad local URL", e);
        }
        if (!"http".equalsIgnoreCase(uri.getScheme())) {
            throw new IOException("Only local http:// URLs use this client");
        }
        if (uri.getUserInfo() != null || uri.getFragment() != null) {
            throw new IOException("Local TV URLs cannot contain user info or fragments");
        }
        String host = uri.getHost();
        if (host == null || host.isEmpty()) throw new IOException("URL has no host");
        int port = uri.getPort() == -1 ? 80 : uri.getPort();
        if (port < 1 || port > 65535) throw new IOException("Invalid local port");

        InetAddress address = LocalNetwork.resolveLocal(host);
        boolean portOk = LocalNetwork.isAllowedPort(port, address)
                || (allowDynamicUpnpPort && (port == 80 || port >= 1024));
        if (!portOk) {
            throw new IOException("Port " + port + " is not a supported local TV port");
        }

        String path = uri.getRawPath();
        if (path == null || path.isEmpty()) path = "/";
        if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
        if (path.indexOf('\r') >= 0 || path.indexOf('\n') >= 0 || path.indexOf(' ') >= 0) {
            throw new IOException("Invalid HTTP request path");
        }

        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(address, port), connectTimeoutMs);
            socket.setSoTimeout(readTimeoutMs);
            OutputStream out = socket.getOutputStream();
            StringBuilder head = new StringBuilder();
            head.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
            head.append("Host: ").append(LocalNetwork.hostHeader(address, port)).append("\r\n");
            head.append("Connection: close\r\n");
            head.append("Accept: */*\r\n");
            head.append("User-Agent: U-Mote/2\r\n");
            if (extraHeaders != null) {
                for (Map.Entry<String, String> entry : extraHeaders.entrySet()) {
                    String hName = entry.getKey();
                    String hVal = entry.getValue();
                    if (hName == null || !hName.matches("[A-Za-z0-9-]+") || hVal == null
                            || hVal.indexOf('\r') >= 0 || hVal.indexOf('\n') >= 0) {
                        throw new IOException("Invalid HTTP request header");
                    }
                    head.append(hName).append(": ").append(hVal).append("\r\n");
                }
            }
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
        int[] budget = {MAX_HEADER_BYTES};
        String status = readLine(in, budget);
        if (status == null || !status.startsWith("HTTP/")) {
            throw new IOException("Not an HTTP response");
        }
        int code = 0;
        String[] parts = status.split(" ", 3);
        if (parts.length >= 2) {
            try {
                code = Integer.parseInt(parts[1]);
            } catch (NumberFormatException ignored) { }
        }
        if (code < 100 || code > 599) throw new IOException("Malformed HTTP status");

        Map<String, String> headers = new LinkedHashMap<>();
        String line;
        while ((line = readLine(in, budget)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon <= 0) throw new IOException("Malformed HTTP header");
            String name = line.substring(0, colon).trim().toLowerCase(Locale.US);
            String value = line.substring(colon + 1).trim();
            if (name.isEmpty()) throw new IOException("Malformed HTTP header name");
            headers.put(name, value);
        }
        if (line == null) throw new IOException("Incomplete HTTP headers");

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        String transfer = headers.get("transfer-encoding");
        if (transfer != null && transfer.toLowerCase(Locale.US).contains("chunked")) {
            readChunked(in, body);
        } else {
            String length = headers.get("content-length");
            if (length != null) {
                int wanted;
                try {
                    wanted = Integer.parseInt(length.trim());
                } catch (NumberFormatException e) {
                    throw new IOException("Invalid Content-Length", e);
                }
                if (wanted < 0 || wanted > MAX_BODY_BYTES) {
                    throw new IOException("Response body is larger than the local limit");
                }
                readExactly(in, body, wanted);
            } else {
                byte[] buffer = new byte[2048];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    if (body.size() + n > MAX_BODY_BYTES) {
                        throw new IOException("Response body is larger than the local limit");
                    }
                    body.write(buffer, 0, n);
                }
            }
        }
        return new Response(code, headers, body.toByteArray());
    }

    private static void readChunked(InputStream in, ByteArrayOutputStream body) throws IOException {
        int[] budget = {MAX_HEADER_BYTES};
        while (true) {
            String sizeLine = readLine(in, budget);
            if (sizeLine == null) throw new IOException("Incomplete chunked response");
            int semicolon = sizeLine.indexOf(';');
            if (semicolon >= 0) sizeLine = sizeLine.substring(0, semicolon);
            int size;
            try {
                size = Integer.parseInt(sizeLine.trim(), 16);
            } catch (NumberFormatException e) {
                throw new IOException("Invalid chunk size", e);
            }
            if (size < 0 || size > MAX_BODY_BYTES - body.size()) {
                throw new IOException("Chunked response is larger than the local limit");
            }
            if (size == 0) {
                // Consume optional trailers up to the final blank line.
                String trailer;
                while ((trailer = readLine(in, budget)) != null && !trailer.isEmpty()) {
                    // trailers are not used by TV APIs
                }
                return;
            }
            readExactly(in, body, size);
            String crlf = readLine(in, budget);
            if (crlf == null || !crlf.isEmpty()) {
                throw new IOException("Malformed chunk terminator");
            }
        }
    }

    private static void readExactly(InputStream in, ByteArrayOutputStream out, int count)
            throws IOException {
        byte[] buffer = new byte[1024];
        int remaining = count;
        while (remaining > 0) {
            int n = in.read(buffer, 0, Math.min(buffer.length, remaining));
            if (n < 0) throw new IOException("Response body ended early");
            out.write(buffer, 0, n);
            remaining -= n;
        }
    }

    private static String readLine(InputStream in, int[] budget) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) >= 0) {
            if (--budget[0] < 0) throw new IOException("HTTP headers too large");
            if (b == '\n') break;
            if (b != '\r') line.write(b);
        }
        if (b < 0 && line.size() == 0) return null;
        if (b < 0) throw new IOException("Incomplete HTTP line");
        return new String(line.toByteArray(), StandardCharsets.ISO_8859_1);
    }
}
