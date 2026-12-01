package com.umote.remote;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal protobuf (proto2-style) encoder/decoder, just enough for the
 * Android TV Remote v2 ("polo") and RemoteMessage wire formats.
 * Messages are length-delimited on the wire: varint(size) + bytes.
 */
final class Protobuf {

    static final int WIRETYPE_VARINT = 0;
    static final int WIRETYPE_LENGTH_DELIMITED = 2;

    private Protobuf() {}

    // ---------- writing ----------

    static byte[] varint(long value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(10);
        writeVarint(out, value);
        return out.toByteArray();
    }

    static void writeVarint(ByteArrayOutputStream out, long value) {
        while (true) {
            int bits = (int) (value & 0x7F);
            value >>>= 7;
            if (value == 0) {
                out.write(bits);
                return;
            }
            out.write(bits | 0x80);
        }
    }

    static void writeTag(ByteArrayOutputStream out, int fieldNumber, int wireType) {
        writeVarint(out, ((long) (fieldNumber << 3)) | wireType);
    }

    static void writeVarintField(ByteArrayOutputStream out, int fieldNumber, long value) {
        writeTag(out, fieldNumber, WIRETYPE_VARINT);
        writeVarint(out, value);
    }

    static void writeBoolField(ByteArrayOutputStream out, int fieldNumber, boolean value) {
        writeVarintField(out, fieldNumber, value ? 1 : 0);
    }

    static void writeBytesField(ByteArrayOutputStream out, int fieldNumber, byte[] data) {
        writeTag(out, fieldNumber, WIRETYPE_LENGTH_DELIMITED);
        writeVarint(out, data.length);
        out.write(data, 0, data.length);
    }

    static void writeStringField(ByteArrayOutputStream out, int fieldNumber, String value) {
        writeBytesField(out, fieldNumber, value.getBytes(StandardCharsets.UTF_8));
    }

    static void writeMessageField(ByteArrayOutputStream out, int fieldNumber, byte[] message) {
        writeBytesField(out, fieldNumber, message);
    }

    /** Frame a message with its varint length prefix. */
    static byte[] frame(byte[] message) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(message.length + 10);
        writeVarint(out, message.length);
        out.write(message, 0, message.length);
        return out.toByteArray();
    }

    // ---------- reading ----------

    static final class Reader {
        private final byte[] data;
        private int pos;
        private final int end;

        int fieldNumber;
        int wireType;

        Reader(byte[] data) {
            this(data, 0, data.length);
        }

        Reader(byte[] data, int start, int end) {
            this.data = data;
            this.pos = start;
            this.end = end;
        }

        /** Advance to the next field. Returns false at end of message. */
        boolean next() {
            if (pos >= end) {
                return false;
            }
            long tag = readRawVarint();
            fieldNumber = (int) (tag >>> 3);
            wireType = (int) (tag & 0x7);
            return true;
        }

        long readVarint() {
            return readRawVarint();
        }

        private long readRawVarint() {
            long result = 0;
            int shift = 0;
            while (pos < end) {
                int b = data[pos++] & 0xFF;
                result |= (long) (b & 0x7F) << shift;
                if ((b & 0x80) == 0) {
                    return result;
                }
                shift += 7;
                if (shift > 63) {
                    throw new IllegalStateException("varint too long");
                }
            }
            throw new IllegalStateException("truncated varint");
        }

        byte[] readBytes() {
            long len = readRawVarint();
            if (len < 0 || pos + len > end) {
                throw new IllegalStateException("length-delimited field overruns message");
            }
            byte[] out = new byte[(int) len];
            System.arraycopy(data, pos, out, 0, (int) len);
            pos += (int) len;
            return out;
        }

        String readString() {
            return new String(readBytes(), StandardCharsets.UTF_8);
        }

        Reader readMessage() {
            long len = readRawVarint();
            if (len < 0 || pos + len > end) {
                throw new IllegalStateException("embedded message overruns parent");
            }
            Reader r = new Reader(data, pos, (int) (pos + len));
            pos += (int) len;
            return r;
        }

        boolean readBool() {
            return readRawVarint() != 0;
        }

        void skip() {
            switch (wireType) {
                case WIRETYPE_VARINT:
                    readRawVarint();
                    break;
                case WIRETYPE_LENGTH_DELIMITED:
                    readBytes();
                    break;
                case 1: // 64-bit
                    pos += 8;
                    break;
                case 5: // 32-bit
                    pos += 4;
                    break;
                default:
                    throw new IllegalStateException("unsupported wire type " + wireType);
            }
        }
    }

    // ---------- splitting an inbound stream into framed messages ----------

    static final class FrameSplitter {
        private byte[] buffer = new byte[2048];
        private int length = 0;

        /** Append bytes; returns the complete messages now available (each unframed). */
        List<byte[]> feed(byte[] data, int offset, int count) {
            ensure(length + count);
            System.arraycopy(data, offset, buffer, length, count);
            length += count;
            List<byte[]> messages = new ArrayList<>();
            int pos = 0;
            while (true) {
                // try to read a varint at pos
                int varintEnd = varintEnd(buffer, pos, length);
                if (varintEnd == -2) {
                    throw new IllegalStateException("corrupt frame header");
                }
                if (varintEnd < 0) {
                    break; // incomplete varint
                }
                long msgLen = 0;
                int shift = 0;
                for (int i = pos; i < varintEnd; i++) {
                    msgLen |= (long) (buffer[i] & 0x7F) << shift;
                    shift += 7;
                }
                long frameEnd = (long) varintEnd + msgLen;
                if (frameEnd > length) {
                    break; // incomplete message
                }
                byte[] msg = new byte[(int) msgLen];
                System.arraycopy(buffer, varintEnd, msg, 0, (int) msgLen);
                messages.add(msg);
                pos = (int) frameEnd;
            }
            if (pos > 0) {
                System.arraycopy(buffer, pos, buffer, 0, length - pos);
                length -= pos;
            }
            return messages;
        }

        private static int varintEnd(byte[] buf, int start, int limit) {
            for (int i = start; i < limit; i++) {
                if ((buf[i] & 0x80) == 0) {
                    return i + 1;
                }
                if (i - start > 9) {
                    return -2; // malformed; caller will treat as incomplete, stream desync risk
                }
            }
            return -1;
        }

        private void ensure(int capacity) {
            if (capacity > buffer.length) {
                byte[] bigger = new byte[Math.max(capacity, buffer.length * 2)];
                System.arraycopy(buffer, 0, bigger, 0, length);
                buffer = bigger;
            }
        }
    }
}
