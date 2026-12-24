package com.nullhub.nullcast.core;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The headset broadcasts a question on the LAN; every TV running the receiver answers it. */
public final class Discovery {
    private static final String QUERY = "NULLCAST?1";
    private static final String REPLY = "NULLCAST!1";

    private Discovery() {}

    public static final class Found {
        public final String id, name, host;
        public final int port;

        Found(String id, String name, String host, int port) {
            this.id = id;
            this.name = name;
            this.host = host;
            this.port = port;
        }
    }

    /** Runs on the TV. */
    public static final class Responder {
        private final DatagramSocket socket;

        public Responder(String id, String name, int tcpPort, int udpPort) throws IOException {
            socket = new DatagramSocket(null);
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(udpPort));
            byte[] reply = (REPLY + "\n" + id + "\n" + name.replace('\n', ' ') + "\n" + tcpPort)
                    .getBytes(StandardCharsets.UTF_8);
            Thread t = new Thread(() -> run(reply), "nullcast-discovery");
            t.setDaemon(true);
            t.start();
        }

        private void run(byte[] reply) {
            byte[] buf = new byte[256];
            while (!socket.isClosed()) {
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    socket.receive(p);
                    if (text(p).equals(QUERY)) {
                        socket.send(new DatagramPacket(reply, reply.length, p.getSocketAddress()));
                    }
                } catch (IOException e) {
                    if (socket.isClosed()) return;
                    try {
                        Thread.sleep(200); // Wi-Fi briefly down: keep trying, but do not spin
                    } catch (InterruptedException stop) {
                        return;
                    }
                }
            }
        }

        public void close() {
            socket.close();
        }
    }

    /** Runs on the headset. Blocks for about {@code millis}. */
    public static List<Found> search(int millis) throws IOException {
        return search(millis, broadcastAddresses(), Wire.DISCOVERY_PORT);
    }

    static List<Found> search(int millis, Collection<InetAddress> targets, int udpPort) throws IOException {
        Map<String, Found> found = new LinkedHashMap<>();
        byte[] query = QUERY.getBytes(StandardCharsets.UTF_8);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            socket.setSoTimeout(250);
            long end = System.nanoTime() + millis * 1_000_000L;
            long nextAsk = 0;
            byte[] buf = new byte[1024];
            while (System.nanoTime() < end) {
                if (nextAsk == 0 || System.nanoTime() >= nextAsk) {
                    for (InetAddress target : targets) {
                        try {
                            socket.send(new DatagramPacket(query, query.length, target, udpPort));
                        } catch (IOException ignored) {
                            // One unusable interface must not stop the others.
                        }
                    }
                    nextAsk = System.nanoTime() + 500_000_000L;
                }
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    socket.receive(p);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                String[] f = text(p).split("\n");
                if (f.length != 4 || !f[0].equals(REPLY)) continue;
                try {
                    found.put(f[1], new Found(f[1], f[2], p.getAddress().getHostAddress(), Integer.parseInt(f[3])));
                } catch (NumberFormatException ignored) {
                    // Not one of ours.
                }
            }
        }
        return new ArrayList<>(found.values());
    }

    private static Set<InetAddress> broadcastAddresses() throws IOException {
        Set<InetAddress> out = new LinkedHashSet<>();
        for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!nic.isUp() || nic.isLoopback()) continue;
            for (InterfaceAddress a : nic.getInterfaceAddresses()) {
                if (a.getBroadcast() != null) out.add(a.getBroadcast());
            }
        }
        out.add(InetAddress.getByName("255.255.255.255"));
        return out;
    }

    private static String text(DatagramPacket p) {
        return new String(p.getData(), p.getOffset(), p.getLength(), StandardCharsets.UTF_8);
    }
}
