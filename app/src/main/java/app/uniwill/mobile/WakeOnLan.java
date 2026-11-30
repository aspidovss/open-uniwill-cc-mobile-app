package app.uniwill.mobile;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Locale;

final class WakeOnLan {
    private static final int PORT = 9;

    static String normalizeMac(String input) {
        String mac = input.trim();
        if (!mac.matches("(?i)[0-9a-f]{12}|[0-9a-f]{2}(:[0-9a-f]{2}){5}|[0-9a-f]{2}(-[0-9a-f]{2}){5}")) {
            throw new IllegalArgumentException();
        }
        mac = mac.replace(":", "").replace("-", "").toUpperCase(Locale.ROOT);
        if ("000000000000".equals(mac) || (Integer.parseInt(mac.substring(0, 2), 16) & 1) != 0) {
            throw new IllegalArgumentException();
        }
        return mac.replaceAll("..(?!$)", "$0:");
    }

    static byte[] magicPacket(String mac) {
        String digits = normalizeMac(mac).replace(":", "");
        byte[] hardwareAddress = new byte[6];
        for (int i = 0; i < hardwareAddress.length; i++) {
            hardwareAddress[i] = (byte) Integer.parseInt(digits.substring(i * 2, i * 2 + 2), 16);
        }
        byte[] packet = new byte[6 + 16 * hardwareAddress.length];
        Arrays.fill(packet, 0, 6, (byte) 0xff);
        for (int offset = 6; offset < packet.length; offset += hardwareAddress.length) {
            System.arraycopy(hardwareAddress, 0, packet, offset, hardwareAddress.length);
        }
        return packet;
    }

    static InetAddress broadcastAddress(Inet4Address laptop, Inet4Address phone, int prefix) throws IOException {
        if (prefix < 1 || prefix > 30) return null;
        int mask = -1 << (32 - prefix);
        int laptopAddress = ByteBuffer.wrap(laptop.getAddress()).getInt();
        int phoneAddress = ByteBuffer.wrap(phone.getAddress()).getInt();
        int subnet = phoneAddress & mask;
        int broadcast = subnet | ~mask;
        if ((laptopAddress & mask) != subnet || laptopAddress == subnet || laptopAddress == broadcast
                || laptopAddress == phoneAddress) {
            return null;
        }
        return InetAddress.getByAddress(ByteBuffer.allocate(4).putInt(broadcast).array());
    }

    static void send(Context context, String address, String mac) throws IOException {
        String host = URI.create(address).getHost();
        if (host == null || !host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
            throw new LaptopApi.Problem(R.string.wake_ipv4_required);
        }
        InetAddress laptop = InetAddress.getByName(host);
        if (!(laptop instanceof Inet4Address) || laptop.isLoopbackAddress() || laptop.isAnyLocalAddress()
                || laptop.isMulticastAddress()) {
            throw new LaptopApi.Problem(R.string.wake_ipv4_required);
        }
        byte[] packet = magicPacket(mac);
        ConnectivityManager connections = context.getSystemService(ConnectivityManager.class);
        for (Network network : connections.getAllNetworks()) {
            NetworkCapabilities capabilities = connections.getNetworkCapabilities(network);
            if (capabilities == null || !(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) continue;
            LinkProperties link = connections.getLinkProperties(network);
            if (link == null) continue;
            for (LinkAddress addressOnLink : link.getLinkAddresses()) {
                InetAddress phone = addressOnLink.getAddress();
                if (!(phone instanceof Inet4Address)) continue;
                InetAddress broadcast = broadcastAddress((Inet4Address) laptop, (Inet4Address) phone, addressOnLink.getPrefixLength());
                if (broadcast == null) continue;
                try (DatagramSocket socket = new DatagramSocket()) {
                    network.bindSocket(socket);
                    socket.setBroadcast(true);
                    socket.send(new DatagramPacket(packet, packet.length, broadcast, PORT));
                }
                return;
            }
        }
        throw new LaptopApi.Problem(R.string.wake_same_network);
    }
}
