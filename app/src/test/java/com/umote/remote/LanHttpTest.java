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


    @Test
    public void refusesPublicAddressesAndUnexpectedPorts() {
        try {
            LanHttp.get("http://8.8.8.8:8060/");
            fail("expected a public address to be refused");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("non-local"));
        }
        try {
            LanHttp.get("http://192.168.1.10:4444/");
            fail("expected an unknown port to be refused");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("port"));
        }
    }

    @Test
    public void refusesCredentialsAndFragments() {
        try {
            LanHttp.get("http://user:pass@127.0.0.1:8060/");
            fail("expected user info to be refused");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("user info"));
        }
        try {
            LanHttp.get("http://127.0.0.1:8060/#fragment");
            fail("expected a fragment to be refused");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("fragments"));
        }
    }

    @Test
    public void redirectsAreReturnedNotFollowed() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread responder = new Thread(() -> serve(server, "HTTP/1.1 302 Found\r\n"
                    + "Location: http://8.8.8.8/steal\r\nContent-Length: 0\r\n\r\n", null));
            responder.start();
            LanHttp.Response response = LanHttp.get(
                    "http://127.0.0.1:" + server.getLocalPort() + "/keypress/Home");
            assertEquals(302, response.code);
            assertTrue(!response.isSuccess());
            assertTrue(response.header("location").startsWith("http://8.8.8.8/"));
            responder.join(2000);
        }
    }

    @Test
    public void oversizedAndTruncatedBodiesAreRejected() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread responder = new Thread(() -> serve(server, "HTTP/1.1 200 OK\r\n"
                    + "Content-Length: 65537\r\n\r\n", null));
            responder.start();
            try {
                LanHttp.get("http://127.0.0.1:" + server.getLocalPort() + "/");
                fail("expected an oversized body to be refused");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("larger"));
            }
            responder.join(2000);
        }
        try (ServerSocket server = new ServerSocket(0)) {
            Thread responder = new Thread(() -> serve(server, "HTTP/1.1 200 OK\r\n"
                    + "Content-Length: 10\r\n\r\nabc", null));
            responder.start();
            try {
                LanHttp.get("http://127.0.0.1:" + server.getLocalPort() + "/");
                fail("expected a short body to be refused");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("ended early"));
            }
            responder.join(2000);
        }
    }

    @Test
    public void malformedChunkedBodiesAreRejected() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread responder = new Thread(() -> serve(server, "HTTP/1.1 200 OK\r\n"
                    + "Transfer-Encoding: chunked\r\n\r\n10001\r\nabc\r\n0\r\n\r\n", null));
            responder.start();
            try {
                LanHttp.get("http://127.0.0.1:" + server.getLocalPort() + "/");
                fail("expected an oversized chunk to be refused");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("larger"));
            }
            responder.join(2000);
        }
        try (ServerSocket server = new ServerSocket(0)) {
            Thread responder = new Thread(() -> serve(server, "HTTP/1.1 200 OK\r\n"
                    + "Transfer-Encoding: chunked\r\n\r\nzz\r\nabc\r\n0\r\n\r\n", null));
            responder.start();
            try {
                LanHttp.get("http://127.0.0.1:" + server.getLocalPort() + "/");
                fail("expected an invalid chunk size to be refused");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("chunk size"));
            }
            responder.join(2000);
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
