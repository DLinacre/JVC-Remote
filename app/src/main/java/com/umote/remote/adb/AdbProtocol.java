package com.umote.remote.adb;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Minimal host-side ADB packet framing: 24-byte little-endian header followed by
 * a payload of at most {@link #MAX_DATA} bytes.
 *
 * This is the documented ADB wire protocol used by Fire TV network debugging.
 * It is deliberately not a general-purpose ADB client: U-Mote only opens
 * short-lived shell streams for key events and text.
 */
public final class AdbProtocol {

    public static final int VERSION = 0x01000000;
    public static final int MAX_DATA = 4096;

    public static final int A_CNXN = 0x4e584e43;
    public static final int A_AUTH = 0x48545541;
    public static final int A_OPEN = 0x4e45504f;
    public static final int A_OKAY = 0x59414b4f;
    public static final int A_CLSE = 0x45534c43;
    public static final int A_WRTE = 0x45545257;
    public static final int A_SYNC = 0x434e5953;
    public static final int A_FAIL = 0x4c494146;
    public static final int A_STLS = 0x534c5453;

    public static final int AUTH_TOKEN = 1;
    public static final int AUTH_SIGNATURE = 2;
    public static final int AUTH_RSAPUBLICKEY = 3;

    public static final class Packet {
        public final int command;
        public final int arg0;
        public final int arg1;
        public final byte[] data;

        Packet(int command, int arg0, int arg1, byte[] data) {
            this.command = command;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.data = data == null ? new byte[0] : data;
        }

        public String dataString() {
            return new String(data, java.nio.charset.StandardCharsets.ISO_8859_1);
        }
    }

    private AdbProtocol() { }

    public static Packet read(InputStream input) throws IOException {
        byte[] header = new byte[24];
        readFully(input, header);
        ByteBuffer buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        int command = buffer.getInt();
        int arg0 = buffer.getInt();
        int arg1 = buffer.getInt();
        int length = buffer.getInt();
        buffer.getInt(); // checksum: modern adbd accepts ignored/zero values
        int magic = buffer.getInt();
        if (magic != (command ^ 0xffffffff)) {
            throw new IOException("Corrupt ADB packet magic");
        }
        if (length < 0 || length > 1024 * 1024) {
            throw new IOException("Unreasonable ADB packet length " + length);
        }
        byte[] data = new byte[length];
        readFully(input, data);
        return new Packet(command, arg0, arg1, data);
    }

    public static void write(OutputStream output, int command, int arg0, int arg1, byte[] data)
            throws IOException {
        byte[] payload = data == null ? new byte[0] : data;
        if (payload.length > MAX_DATA) {
            throw new IOException("ADB payload too large: " + payload.length);
        }
        ByteBuffer buffer = ByteBuffer.allocate(24 + payload.length).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(command);
        buffer.putInt(arg0);
        buffer.putInt(arg1);
        buffer.putInt(payload.length);
        buffer.putInt(checksum(payload));
        buffer.putInt(command ^ 0xffffffff);
        buffer.put(payload);
        output.write(buffer.array());
        output.flush();
    }

    public static int checksum(byte[] data) {
        int sum = 0;
        for (byte b : data) sum += (b & 0xff);
        return sum;
    }

    private static void readFully(InputStream input, byte[] target) throws IOException {
        int offset = 0;
        while (offset < target.length) {
            int read = input.read(target, offset, target.length - offset);
            if (read < 0) throw new EOFException("ADB connection closed");
            offset += read;
        }
    }
}
