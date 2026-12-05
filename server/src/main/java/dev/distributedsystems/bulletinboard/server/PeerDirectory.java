package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.IChatStorage;
import dev.distributedsystems.bulletinboard.api.ServerInfo;
import java.util.List;

/**
 * Server-side view used by ChatService to resolve the mailbox owner.
 */
interface PeerDirectory {
    ServerInfo self();

    List<ServerInfo> servers();

    boolean isAlive(String serverId);

    IChatStorage storageFor(ServerInfo server);
}
