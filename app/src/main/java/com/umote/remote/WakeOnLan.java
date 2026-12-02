package com.umote.remote;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;

/** Send a Wake-on-LAN magic packet for a TV's Ethernet/WiFi MAC address. */
final class WakeOnLan {

    private WakeOnLan() {}

    static boolean isValidMac(String mac) {
        return mac != null && mac.matches("(?i)([0-9a-f]{2}[:-]){5}[0-9a-f]{2}");
    }

    static byte[] magicPacket(String mac) {
        String[] parts = mac.split("[:-]");
        byte[] macBytes = new byte[6];
        for (int i = 0; i < 6; i++) {
            macBytes[i] = (byte) Integer.parseInt(parts[i], 16);
        }
        byte[] packet = new byte[6 + 16 * 6];
        for (int i = 0; i < 6; i++) {
            packet[i] = (byte) 0xFF;
        }
        for (int i = 0; i < 16; i++) {
            System.arraycopy(macBytes, 0, packet, 6 + i * 6, 6);
        }
        return packet;
    }

    /** Broadcast to 255.255.255.255 on ports 7 and 9. Returns true if at least one packet sent. */
    static boolean send(String mac) {
        if (!LocalNetwork.hasPermission()) {
            return false;
        }
        if (!isValidMac(mac)) {
            return false;
        }
        byte[] packet = magicPacket(mac);
        boolean sent = false;
        for (int port : new int[]{9, 7}) {
            try (DatagramSocket socket = new DatagramSocket()) {
                socket.setBroadcast(true);
                InetAddress broadcast = InetAddress.getByName("255.255.255.255");
                socket.send(new DatagramPacket(packet, packet.length, broadcast, port));
                sent = true;
            } catch (Exception ignored) {
                // try next port
            }
        }
        return sent;
    }
}
