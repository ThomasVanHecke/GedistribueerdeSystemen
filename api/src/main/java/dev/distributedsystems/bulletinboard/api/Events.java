package dev.distributedsystems.bulletinboard.api;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;

/**
 * Fire-and-forget visualization events over UDP.
 *
 * <p>{@link #emit} sends one line of JSON with a fixed field order:
 *
 * <pre>{@code {"t":...,"from":...,"to":...,"msg":...,"ts":...}}</pre>
 *
 * The visualization monitor's token parser depends on that order, so keep it.
 * Values are always escaped, so lines never contain raw newlines or the
 * delimiter tokens. Delivery is best-effort: packet loss and an absent monitor
 * are normal. Set {@code VIZ_HOST=off} to disable emission (a blank value does
 * not work; {@link Env} skips blank values and falls back to the default).
 * Changing {@code VIZ_HOST} or {@code VIZ_PORT} requires a process restart.
 */
public final class Events {
    private static final String HOST = Env.get("VIZ_HOST", "127.0.0.1");
    private static final int PORT = Env.getInt("VIZ_PORT", 5454);
    private static final boolean ENABLED = !HOST.isBlank() && !HOST.equalsIgnoreCase("off");

    private static volatile DatagramSocket socket;
    private static volatile InetAddress address;

    private Events() {}

    /** Never throws and never blocks meaningfully. */
    public static void emit(String type, String from, String to, String msg) {
        if (!ENABLED) return;
        DatagramSocket s = socket();
        InetAddress a = address();
        if (s == null || a == null) return;

        String line = "{\"t\":\""
                + escape(type)
                + "\",\"from\":\""
                + escape(from)
                + "\",\"to\":\""
                + escape(to)
                + "\",\"msg\":\""
                + escape(msg)
                + "\",\"ts\":"
                + System.currentTimeMillis()
                + "}";
        try {
            byte[] bytes = line.getBytes(StandardCharsets.UTF_8);
            s.send(new DatagramPacket(bytes, bytes.length, a, PORT));
        } catch (Exception ignored) {
            // Best effort. On Windows, sending to a closed local port can
            // surface an ICMP-triggered connection-reset error; it is harmless.
        }
    }

    private static DatagramSocket socket() {
        DatagramSocket s = socket;
        if (s != null) return s;
        synchronized (Events.class) {
            if (socket == null) {
                try {
                    socket = new DatagramSocket();
                } catch (IOException ignored) {
                    // No socket, no events. Retried on the next emit.
                }
            }
            return socket;
        }
    }

    private static InetAddress address() {
        InetAddress a = address;
        if (a != null) return a;
        synchronized (Events.class) {
            if (address == null) {
                try {
                    address = InetAddress.getByName(HOST);
                } catch (IOException ignored) {
                    // The k8s monitor Service DNS may not be ready at startup.
                    // Leave null and retry on the next emit.
                }
            }
            return address;
        }
    }

    /**
     * Escapes a value for embedding between double quotes in a JSON string.
     * Also used by the monitor to re-embed raw event lines in its snapshot.
     */
    public static String escape(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}
