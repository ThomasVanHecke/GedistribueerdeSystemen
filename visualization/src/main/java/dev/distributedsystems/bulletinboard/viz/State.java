package dev.distributedsystems.bulletinboard.viz;

import dev.distributedsystems.bulletinboard.api.Events;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * In-memory cluster view. Every public method is synchronized on {@code this};
 * the /state handler serializes the snapshot under the same lock. Serializing
 * ~1000 events takes milliseconds, so one monitor-wide lock is plenty.
 */
final class State {
    private static final class Node {
        final String id;
        final boolean server; // false = client
        boolean alive = true; // servers only
        String serverId; // clients only: current entry server
        long lastSeen; // monitor receipt time, used for staleness

        Node(String id, boolean server, long lastSeen) {
            this.id = id;
            this.server = server;
            this.lastSeen = lastSeen;
        }
    }

    private static final class Event {
        final long seq;
        final String line;

        Event(long seq, String line) {
            this.seq = seq;
            this.line = line;
        }
    }

    private final Map<String, Node> nodes = new LinkedHashMap<>();
    private final ArrayDeque<Event> events = new ArrayDeque<>();
    private final int capacity;
    private long nextSeq;

    State(int capacity) {
        this.capacity = Math.max(1, capacity);
    }

    synchronized void addEvent(String line) {
        if (line == null || line.isBlank()) return;
        if (events.size() >= capacity) events.pollFirst();
        events.addLast(new Event(nextSeq++, line));
        applyToNodes(line);
    }

    // Token-based extraction. Only correct because Events emits fields in this
    // fixed order and escapes values, so the tokens below can never occur
    // inside a value. See Events.emit's field-order contract.
    private static final String T_TYPE = "\"t\":\"";
    private static final String T_FROM = "\",\"from\":\"";
    private static final String T_TO = "\",\"to\":\"";

    private void applyToNodes(String line) {
        String type = stringField(line, T_TYPE);
        if (type == null) return;
        String from = stringField(line, T_FROM);
        String to = stringField(line, T_TO);
        long now = System.currentTimeMillis();
        switch (type) {
            case "server_up" -> server(from, true, now);
            case "peer_alive" -> server(to, true, now);
            case "peer_dead" -> server(to, false, now);
            case "gossip_sent", "gossip_recv" -> {
                server(from, true, now);
                server(to, true, now);
            }
            case "forward_put", "forward_get", "rebalance" -> server(from, true, now);
            case "client_connected", "put", "get" -> {
                client(from, to, now);
                server(to, true, now);
            }
            case "chat_send", "chat_recv", "handshake" -> {
                client(from, null, now);
                client(to, null, now);
            }
            default -> {
                // Unknown type: keep the raw line in the buffer, ignore for nodes.
            }
        }
    }

    private void server(String id, boolean alive, long now) {
        if (id == null || id.isEmpty()) return;
        Node node = nodes.computeIfAbsent(id, key -> new Node(key, true, now));
        node.alive = alive;
        node.lastSeen = now;
    }

    private void client(String id, String serverId, long now) {
        if (id == null || id.isEmpty()) return;
        Node node = nodes.computeIfAbsent(id, key -> new Node(key, false, now));
        if (serverId != null && !serverId.isEmpty()) node.serverId = serverId;
        node.lastSeen = now;
    }

    private static String stringField(String line, String token) {
        int start = line.indexOf(token);
        if (start < 0) return null;
        start += token.length();
        StringBuilder out = new StringBuilder();
        for (int i = start; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') return out.toString();
            if (c == '\\' && i + 1 < line.length()) {
                char n = line.charAt(++i);
                switch (n) {
                    case '"' -> out.append('"');
                    case '\\' -> out.append('\\');
                    case 'n' -> out.append('\n');
                    case 'r' -> out.append('\r');
                    case 't' -> out.append('\t');
                    case 'u' -> {
                        if (i + 4 < line.length()) {
                            try {
                                out.append((char) Integer.parseInt(line.substring(i + 1, i + 5), 16));
                                i += 4;
                            } catch (NumberFormatException ignored) {
                                out.append(n);
                            }
                        } else {
                            out.append(n);
                        }
                    }
                    default -> out.append(n);
                }
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    synchronized String snapshotJson() {
        StringBuilder json = new StringBuilder(events.size() * 128 + 256);
        json.append("{\"servers\":[");
        boolean first = true;
        for (Node node : nodes.values()) {
            if (!node.server) continue;
            if (!first) json.append(',');
            first = false;
            json.append("{\"id\":\"")
                    .append(Events.escape(node.id))
                    .append("\",\"alive\":")
                    .append(node.alive)
                    .append(",\"lastSeen\":")
                    .append(node.lastSeen)
                    .append('}');
        }
        json.append("],\"clients\":[");
        first = true;
        for (Node node : nodes.values()) {
            if (node.server) continue;
            if (!first) json.append(',');
            first = false;
            json.append("{\"id\":\"")
                    .append(Events.escape(node.id))
                    .append("\",\"server\":\"")
                    .append(Events.escape(node.serverId))
                    .append("\",\"lastSeen\":")
                    .append(node.lastSeen)
                    .append('}');
        }
        json.append("],\"events\":[");
        first = true;
        for (Event event : events) {
            if (!first) json.append(',');
            first = false;
            json.append('[').append(event.seq).append(",\"").append(Events.escape(event.line)).append("\"]");
        }
        json.append("]}");
        return json.toString();
    }
}
