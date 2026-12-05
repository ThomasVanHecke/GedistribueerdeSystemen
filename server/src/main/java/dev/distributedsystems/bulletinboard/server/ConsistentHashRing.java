package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.ServerInfo;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/**
 * Deterministic consistent-hash ring over the current membership view.
 */
final class ConsistentHashRing {
    private static final int VIRTUAL_NODES = 64;

    private final NavigableMap<BigInteger, ServerInfo> ring = new TreeMap<>();

    ConsistentHashRing(List<ServerInfo> servers) {
        for (ServerInfo server : servers) {
            if (server.registryPort() <= 0) continue;
            for (int i = 0; i < VIRTUAL_NODES; i++) {
                ring.put(hash(server.id() + "#" + i), server);
            }
        }
    }

    ServerInfo owner(BigInteger key) {
        if (ring.isEmpty()) return null;
        var entry = ring.ceilingEntry(key);
        if (entry == null) entry = ring.firstEntry();
        return entry.getValue();
    }

    List<ServerInfo> owners(BigInteger key, int k) {
        if (ring.isEmpty() || k <= 0) return List.of();

        List<ServerInfo> result = new ArrayList<>(k);
        Set<String> seen = new HashSet<>();
        for (ServerInfo srv : ring.tailMap(key, true).values()) {
            if (seen.add(srv.id())) {
                result.add(srv);
                if (result.size() == k) return result;
            }
        }

        for (ServerInfo srv : ring.headMap(key, false).values()) {
            if (seen.add(srv.id())) {
                result.add(srv);
                if (result.size() == k) return result;
            }
        }

        return result;
    }

    private static BigInteger hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return new BigInteger(1, digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
