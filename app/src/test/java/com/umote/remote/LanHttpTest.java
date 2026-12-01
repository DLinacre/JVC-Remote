package com.umote.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

/** Exercises the local TV HTTP client without Android or a real television. */
public class LanHttpTest {

    @Test
    public void getReadsStatusHeadersAndBody() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread responder = new Thread(() -> serve(server, "HTTP/1.1 200 OK\r\n"
                    + "Content-Length: 5\r\nContent-Type: text/plain\r\n\r\nhello", null));
            responder.start();
            LanHttp.Response response = LanHttp.get(
                    "http://127.0.0.1:" + server.getLocalPort() + "/query/device-info");
            assertEquals(200, response.code);
            assertEquals("hello", response.bodyText());
            assertEquals("text/plain", response.header("content-type"));
            responder.join(2000);
        }
    }

    @Test
    public void postSendsBodyAndContentType() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>();
            Thread responder = new Thread(() -> serve(server,
                    "HTTP/1.1 204 No Content\r\nContent-Length: 0\r\n\r\n", request));
            responder.start();
            LanHttp.Response response = LanHttp.post(
                    "http://127.0.0.1:" + server.getLocalPort() + "/keypress/Home",
                    "abc".getBytes(StandardCharsets.UTF_8), "text/plain");
            assertEquals(204, response.code);
            responder.join(2000);
            String sent = request.get();
            assertTrue(sent, sent.startsWith("POST /keypress/Home HTTP/1.1"));
            assertTrue(sent, sent.contains("Content-Type: text/plain"));
            assertTrue(sent, sent.endsWith("abc"));
        }
    }

    @Test
    public void chunkedResponsesAreDecoded() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread responder = new Thread(() -> serve(server, "HTTP/1.1 200 OK\r\n"
                    + "Transfer-Encoding: chunked\r\n\r\n4\r\nroku\r\n0\r\n\r\n", null));
            responder.start();
            LanHttp.Response response = LanHttp.get(
                    "http://127.0.0.1:" + server.getLocalPort() + "/");
            assertEquals("roku", response.bodyText());
            responder.join(2000);
        }
    }

    @Test
    public void refusesNonHttpSchemes() {
        try {
            LanHttp.get("https://example.com/");
            fail("expected https to be refused by the local client");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("http://"));
        }
    }

    private static void serve(ServerSocket server, String response, AtomicReference<String> captured) {
        try (Socket socket = server.accept()) {
            socket.setSoTimeout(2000);
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            int b;
            while ((b = in.read()) >= 0) {
                head.write(b);
                byte[] bytes = head.toByteArray();
                int n = bytes.length;
                if (n >= 4 && bytes[n - 4] == '\r' && bytes[n - 3] == '\n'
                        && bytes[n - 2] == '\r' && bytes[n - 1] == '\n') break;
            }
            String headers = new String(head.toByteArray(), StandardCharsets.ISO_8859_1);
            int length = 0;
            for (String line : headers.split("\r\n")) {
                if (line.toLowerCase().startsWith("content-length:")) {
                    length = Integer.parseInt(line.substring(15).trim());
                }
            }
            byte[] body = new byte[length];
            int read = 0;
            while (read < length) {
                int n = in.read(body, read, length - read);
                if (n < 0) break;
                read += n;
            }
            if (captured != null) captured.set(headers + new String(body, 0, read,
                    StandardCharsets.UTF_8));
            OutputStream out = socket.getOutputStream();
            out.write(response.getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
        } catch (IOException ignored) {
            // the client assertion reports the failure
        }
    }
}
