package com.nullhub.nullcast.core;

import static org.junit.Assert.*;

import java.net.InetAddress;
import java.net.Socket;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Test;

public class LinkTest {
    private final LinkedBlockingQueue<String> events = new LinkedBlockingQueue<>();
    private volatile int frameDelayMs;
    private ReceiverServer server;

    private final ReceiverServer.Listener recorder = new ReceiverServer.Listener() {
        public void onConnected(String n) { events.add("connected " + n); }
        public void onVideoConfig(String m, int w, int h, byte[] c) { events.add("vc " + m + " " + w + "x" + h + " " + c.length); }
        public void onVideo(byte[] d, long pts, boolean key) {
            if (frameDelayMs > 0) try { Thread.sleep(frameDelayMs); } catch (InterruptedException e) { }
            events.add("v " + pts + " " + d.length + " " + key);
        }
        public void onAudioConfig(int r, int c) { events.add("ac " + r + " " + c); }
        public void onAudio(byte[] p) { events.add("a " + p.length); }
        public void onDisconnected() { events.add("disconnected"); }
    };

    private static class Sender implements SenderLink.Listener {
        final AtomicInteger keys = new AtomicInteger(), lowest = new AtomicInteger(Integer.MAX_VALUE);
        final CountDownLatch lost = new CountDownLatch(1);
        public void onNeedKeyframe() { keys.incrementAndGet(); }
        public void onBitrate(int b) { lowest.accumulateAndGet(b, Math::min); }
        public void onLost() { lost.countDown(); }
    }

    private void serve() throws Exception {
        server = new ReceiverServer(0, new TvInfo("id1", "Den TV", 1080, 2160), "1234", recorder);
    }

    private SenderLink link(SenderLink.Listener l) throws Exception {
        SenderLink s = new SenderLink("127.0.0.1", server.port(), "Quest 3", "1234", 20_000_000, l);
        s.start();
        return s;
    }

    private String next() throws Exception {
        String e = events.poll(5, TimeUnit.SECONDS);
        assertNotNull("timed out waiting for an event", e);
        return e;
    }

    @After public void stop() { if (server != null) server.close(); }

    @Test public void streamsInOrderAndReportsDisconnect() throws Exception {
        serve();
        Sender l = new Sender();
        SenderLink s = link(l);
        assertEquals("Den TV", s.tv.name);
        assertEquals(2160, s.tv.maxHevcHeight);
        assertEquals("connected Quest 3", next());
        s.sendVideoConfig("video/avc", 1920, 1080, new byte[30]);
        assertEquals("vc video/avc 1920x1080 30", next());
        s.sendVideo(new byte[10], 1, false); // before any keyframe: useless, must be dropped
        s.sendVideo(new byte[100_000], 2, true);
        assertEquals("v 2 100000 true", next());
        s.sendVideo(new byte[50], 3, false);
        assertEquals("v 3 50 false", next());
        s.sendAudioConfig(48000, 2);
        assertEquals("ac 48000 2", next());
        s.sendAudio(new byte[1920]);
        assertEquals("a 1920", next());
        server.requestKeyframe();
        for (int i = 0; i < 50 && l.keys.get() == 0; i++) Thread.sleep(20);
        assertEquals(1, l.keys.get());
        assertTrue(s.rttMs() >= 0);
        s.close();
        assertEquals("disconnected", next());
        assertEquals("close() is not a loss", 1, l.lost.getCount());
    }

    @Test public void wrongCodeAndBusyAreRejected() throws Exception {
        serve();
        try {
            SenderLink.check("127.0.0.1", server.port(), "x", "9999");
            fail();
        } catch (RejectedException e) { assertEquals(Wire.REJECT_CODE, e.reason); }
        assertEquals("Den TV", SenderLink.check("127.0.0.1", server.port(), "x", "1234").name);
        assertTrue("a check is not a cast", events.isEmpty());
        SenderLink s = link(new Sender());
        try {
            link(new Sender());
            fail();
        } catch (RejectedException e) { assertEquals(Wire.REJECT_BUSY, e.reason); }
        s.close();
        assertEquals("connected Quest 3", next());
        assertEquals("disconnected", next());
        Thread.sleep(100);
        link(new Sender()).close(); // free again
    }

    @Test public void slowTvDropsFramesInsteadOfFallingBehind() throws Exception {
        serve();
        frameDelayMs = 100; // the TV manages 10 fps, the headset sends 60
        Sender l = new Sender();
        SenderLink s = link(l);
        long start = System.nanoTime();
        int keysSeen = 0;
        for (int i = 0; i < 240; i++) {
            boolean key = i == 0 || l.keys.get() > keysSeen;
            keysSeen = l.keys.get();
            s.sendVideo(new byte[60_000], (System.nanoTime() - start) / 1000, key);
            Thread.sleep(16);
        }
        assertTrue("asks for a keyframe after dropping", l.keys.get() > 0);
        assertTrue("lowers the bitrate", l.lowest.get() < 20_000_000);
        String last = null, e;
        while ((e = events.poll()) != null) if (e.startsWith("v ")) last = e;
        long behindUs = (System.nanoTime() - start) / 1000 - Long.parseLong(last.split(" ")[1]);
        assertTrue("behind by " + behindUs + "us", behindUs < 2_500_000);
        s.close();
    }

    @Test public void senderHearsWhenTvGoesAway() throws Exception {
        serve();
        Sender l = new Sender();
        link(l);
        assertEquals("connected Quest 3", next());
        server.close();
        assertTrue(l.lost.await(5, TimeUnit.SECONDS));
    }

    @Test public void junkConnectionsDoNotBreakTheServer() throws Exception {
        serve();
        try (Socket s = new Socket("127.0.0.1", server.port())) {
            s.getOutputStream().write("GET / HTTP/1.1\r\nHost: tv\r\n\r\n".getBytes());
        }
        Socket silent = new Socket("127.0.0.1", server.port());
        assertEquals("Den TV", SenderLink.check("127.0.0.1", server.port(), "x", "1234").name);
        silent.close();
    }

    @Test public void discoveryFindsTv() throws Exception {
        int udp;
        try (java.net.DatagramSocket d = new java.net.DatagramSocket()) { udp = d.getLocalPort(); }
        Discovery.Responder r = new Discovery.Responder("id1", "Den TV", 4242, udp);
        List<Discovery.Found> found =
                Discovery.search(700, Collections.singleton(InetAddress.getByName("127.0.0.1")), udp);
        r.close();
        assertEquals(1, found.size());
        assertEquals("Den TV", found.get(0).name);
        assertEquals(4242, found.get(0).port);
        assertEquals("127.0.0.1", found.get(0).host);
    }
}
