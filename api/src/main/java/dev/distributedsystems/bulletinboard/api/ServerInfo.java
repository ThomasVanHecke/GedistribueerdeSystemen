package dev.distributedsystems.bulletinboard.api;

import java.io.Serializable;

/**
 * Immutable identity and reachable endpoints of a server.
 */
public record ServerInfo(String id, String host, int gossipPort, int registryPort) implements Serializable {

    public ServerInfo(String host, int gossipPort, int registryPort) {
        this(host + ":" + gossipPort, host, gossipPort, registryPort);
    }
}
