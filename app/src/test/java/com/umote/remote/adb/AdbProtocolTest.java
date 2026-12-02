package com.umote.remote.adb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

import javax.crypto.Cipher;

public class AdbProtocolTest {

    @Test
    public void packetRoundTripsHeaderAndPayload() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AdbProtocol.write(output, AdbProtocol.A_CNXN, AdbProtocol.VERSION,
                AdbProtocol.MAX_DATA, "host::U-Mote\0".getBytes("UTF-8"));
        AdbProtocol.Packet packet = AdbProtocol.read(
                new ByteArrayInputStream(output.toByteArray()));
        assertEquals(AdbProtocol.A_CNXN, packet.command);
        assertEquals(AdbProtocol.VERSION, packet.arg0);
        assertEquals(AdbProtocol.MAX_DATA, packet.arg1);
        assertEquals("host::U-Mote\0", packet.dataString());
    }

    @Test(expected = IOException.class)
    public void corruptMagicIsRejected() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AdbProtocol.write(output, AdbProtocol.A_CNXN, 1, 1, new byte[0]);
        byte[] bytes = output.toByteArray();
        bytes[23] ^= 0x7f;
        AdbProtocol.read(new ByteArrayInputStream(bytes));
    }

    @Test
    public void payloadLargerThanTheProtocolLimitIsRejected() throws Exception {
        try {
            AdbProtocol.write(new ByteArrayOutputStream(), AdbProtocol.A_WRTE, 1, 1,
                    new byte[AdbProtocol.MAX_DATA + 1]);
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError("oversized ADB payload was accepted");
    }

    @Test
    public void tokenSignatureCarriesTheSha1DigestInfo() throws Exception {
        KeyPair pair = rsa2048();
        AdbKey key = new AdbKey(pair.getPrivate(), pair.getPublic());
        byte[] token = new byte[20];
        for (int i = 0; i < token.length; i++) token[i] = (byte) (i * 7 + 1);

        byte[] signature = key.signToken(token);
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.DECRYPT_MODE, pair.getPublic());
        byte[] clear = cipher.doFinal(signature);

        assertEquals(35, clear.length);
        assertTrue(Arrays.equals(new byte[]{
                0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
                0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
        }, Arrays.copyOf(clear, 15)));
        assertTrue(Arrays.equals(token, Arrays.copyOfRange(clear, 15, 35)));
    }

    @Test
    public void publicKeyUsesAndroidAdbKeyLayout() throws Exception {
        KeyPair pair = rsa2048();
        AdbKey key = new AdbKey(pair.getPrivate(), pair.getPublic());
        byte[] blob = key.publicKeyBlob();

        assertEquals(524, blob.length);
        assertEquals(64, readInt(blob, 0));
        // The last four bytes are the public exponent 65537, little-endian.
        assertEquals(65537, readInt(blob, 520));
        String wire = new String(key.publicKeyPayload(), "US-ASCII");
        assertTrue(wire.endsWith(" umote@android\0"));
        assertTrue(wire.length() > 300);
    }

    @Test
    public void authenticatedShellRoundTripMatchesTheAdbWireFlow() throws Exception {
        final AdbKey key = AdbKey.generate();
        final AtomicReference<Throwable> serverFailure = new AtomicReference<>();
        try (ServerSocket server = new ServerSocket(0)) {
            Thread fakeTv = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    InputStream in = socket.getInputStream();
                    OutputStream out = socket.getOutputStream();

                    AdbProtocol.Packet connect = AdbProtocol.read(in);
                    assertEquals(AdbProtocol.A_CNXN, connect.command);
                    assertTrue(connect.dataString().startsWith("host::"));

                    byte[] token = new byte[20];
                    for (int i = 0; i < token.length; i++) token[i] = (byte) (0x40 + i);
                    AdbProtocol.write(out, AdbProtocol.A_AUTH, AdbProtocol.AUTH_TOKEN, 0, token);
                    AdbProtocol.Packet signature = AdbProtocol.read(in);
                    assertEquals(AdbProtocol.A_AUTH, signature.command);
                    assertEquals(AdbProtocol.AUTH_SIGNATURE, signature.arg0);
                    assertEquals(256, signature.data.length);

                    AdbProtocol.write(out, AdbProtocol.A_AUTH, AdbProtocol.AUTH_TOKEN, 0, token);
                    AdbProtocol.Packet publicKey = AdbProtocol.read(in);
                    assertEquals(AdbProtocol.AUTH_RSAPUBLICKEY, publicKey.arg0);
                    assertTrue(publicKey.dataString().endsWith(" umote@android\0"));

                    AdbProtocol.write(out, AdbProtocol.A_CNXN, 0x01000000, 4096,
                            "device::fire-tv\0".getBytes("UTF-8"));

                    AdbProtocol.Packet open = AdbProtocol.read(in);
                    assertEquals(AdbProtocol.A_OPEN, open.command);
                    int local = open.arg0;
                    String service = open.dataString();
                    assertTrue(service.startsWith("shell:input keyevent"));

                    int remote = 71;
                    // The command travels in the OPEN service string; the device
                    // replies with output WRTE(s) and then CLSE.
                    AdbProtocol.write(out, AdbProtocol.A_OKAY, remote, local, new byte[0]);
                    AdbProtocol.write(out, AdbProtocol.A_WRTE, remote, local,
                            "ok\n".getBytes("UTF-8"));
                    assertEquals(AdbProtocol.A_OKAY, AdbProtocol.read(in).command);
                    AdbProtocol.write(out, AdbProtocol.A_CLSE, remote, local, new byte[0]);
                    assertEquals(AdbProtocol.A_CLSE, AdbProtocol.read(in).command);
                } catch (Throwable t) {
                    serverFailure.set(t);
                }
            }, "fake-fire-tv");
            fakeTv.start();

            AdbConnection connection = new AdbConnection("127.0.0.1", server.getLocalPort(), key);
            connection.connect();
            assertEquals("device::fire-tv", connection.banner());
            assertEquals("ok\n", connection.shell("input keyevent 3"));
            connection.close();
            fakeTv.join(5000);
            if (serverFailure.get() != null) throw new AssertionError(serverFailure.get());
        }
    }

    @Test
    public void persistentShellStreamSendsMultipleKeyCommandsWithoutReopeningStream() throws Exception {
        final AdbKey key = AdbKey.generate();
        final AtomicReference<Throwable> serverFailure = new AtomicReference<>();
        final StringBuilder received = new StringBuilder();
        try (ServerSocket server = new ServerSocket(0)) {
            Thread fakeTv = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    InputStream in = socket.getInputStream();
                    OutputStream out = socket.getOutputStream();

                    AdbProtocol.Packet connect = AdbProtocol.read(in);
                    assertEquals(AdbProtocol.A_CNXN, connect.command);
                    AdbProtocol.write(out, AdbProtocol.A_CNXN, 0x01000000, 4096,
                            "device::fire-tv-cube\0".getBytes("UTF-8"));

                    // Expect exactly one A_OPEN("shell:\0") for warmShell + multiple sendShellLine calls
                    AdbProtocol.Packet open = AdbProtocol.read(in);
                    assertEquals(AdbProtocol.A_OPEN, open.command);
                    assertEquals("shell:\0", open.dataString());
                    int localId = open.arg0;
                    int remoteId = 99;
                    AdbProtocol.write(out, AdbProtocol.A_OKAY, remoteId, localId, new byte[0]);

                    // 1) Initial PS1/stty setup write, 2) key 19, 3) key 23
                    for (int i = 0; i < 3; i++) {
                        AdbProtocol.Packet wrte = AdbProtocol.read(in);
                        assertEquals(AdbProtocol.A_WRTE, wrte.command);
                        assertEquals(localId, wrte.arg0);
                        assertEquals(remoteId, wrte.arg1);
                        received.append(wrte.dataString());
                        AdbProtocol.write(out, AdbProtocol.A_OKAY, remoteId, localId, new byte[0]);
                    }
                } catch (Throwable t) {
                    serverFailure.set(t);
                }
            }, "fake-fire-tv-persistent");
            fakeTv.start();

            AdbConnection connection = new AdbConnection("127.0.0.1", server.getLocalPort(), key);
            connection.connect();
            connection.warmShell();
            connection.sendShellLine("input keyevent 19 >/dev/null 2>&1 &");
            connection.sendShellLine("input keyevent 23 >/dev/null 2>&1 &");
            connection.close();
            fakeTv.join(5000);
            if (serverFailure.get() != null) throw new AssertionError(serverFailure.get());
            String all = received.toString();
            assertTrue(all.contains("set +m"));
            assertTrue(all.contains("input keyevent 19 >/dev/null 2>&1 &\n"));
            assertTrue(all.contains("input keyevent 23 >/dev/null 2>&1 &\n"));
        }
    }

    private static KeyPair rsa2048() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private static int readInt(byte[] data, int offset) {
        return (data[offset] & 0xff)
                | ((data[offset + 1] & 0xff) << 8)
                | ((data[offset + 2] & 0xff) << 16)
                | ((data[offset + 3] & 0xff) << 24);
    }
}
