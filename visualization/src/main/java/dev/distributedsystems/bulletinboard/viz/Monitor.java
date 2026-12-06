package dev.distributedsystems.bulletinboard.viz;

import com.sun.net.httpserver.HttpServer;
import dev.distributedsystems.bulletinboard.api.Env;
import java.io.IOException;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;

/**
 * Live visualization monitor.
 *
 * <p>Listens for one-line JSON events over UDP (see {@code Events} in the api
 * module for the wire format) and serves a self-contained web UI over HTTP.
 */
public final class Monitor {
    private Monitor() {}

    public static void main(String[] args) throws Exception {
        int udpPort = Env.getInt("VIZ_PORT", 5454);
        int httpPort = Env.getInt("VIZ_HTTP_PORT", 8787);
        State state = new State(Env.getInt("VIZ_EVENT_BUFFER", 1000));

        // Wildcard bind: serves both local runs and the k8s pod behind the
        // `monitor` Service.
        DatagramSocket udp = new DatagramSocket(udpPort);
        Thread listener = new Thread(() -> {
            byte[] buffer = new byte[4096];
            while (!udp.isClosed()) {
                try {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    udp.receive(packet);
                    state.addEvent(new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8));
                } catch (IOException e) {
                    if (!udp.isClosed()) e.printStackTrace();
                }
            }
        }, "viz-udp-" + udpPort);
        listener.setDaemon(true);
        listener.start();

        byte[] page = readPage();
        HttpServer http = HttpServer.create(new InetSocketAddress(httpPort), 0);
        http.createContext("/", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, page.length);
            try (var body = exchange.getResponseBody()) {
                body.write(page);
            }
        });
        http.createContext("/state", exchange -> {
            byte[] bytes = state.snapshotJson().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var body = exchange.getResponseBody()) {
                body.write(bytes);
            }
        });
        // The default executor serializes all handlers on one thread; a stalled
        // client (e.g. a frozen port-forward) must not block /state for others.
        http.setExecutor(Executors.newFixedThreadPool(2));
        http.start();

        System.out.println("[monitor] UDP events on :" + udpPort + ", UI on http://localhost:" + httpPort);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            http.stop(0);
            udp.close();
        }));
    }

    private static byte[] readPage() throws IOException {
        try (InputStream in = Monitor.class.getResourceAsStream("/index.html")) {
            if (in == null) throw new IOException("index.html not found on classpath");
            return in.readAllBytes();
        }
    }
}
