package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.Env;
import dev.distributedsystems.bulletinboard.api.IMembership;
import dev.distributedsystems.bulletinboard.api.ServerInfo;
import java.rmi.RemoteException;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Public membership endpoint. Returns one random alive server so clients do
 * not need to know the size of the cluster.
 */
final class MembershipEndpoint implements IMembership {
    private final GossipManager gossip;
    private final ServerInfo self;

    MembershipEndpoint(GossipManager gossip, ServerInfo self) {
        this.gossip = gossip;
        this.self = self;
    }

    @Override
    public ServerInfo getServer() throws RemoteException {
        if (Boolean.parseBoolean(Env.get("MEMBERSHIP_RETURN_SELF", "false"))) {
            return this.self;
        }
        List<ServerInfo> servers = gossip.getAliveServers();
        if (servers.isEmpty()) {
            throw new RemoteException("no servers available");
        }
        return servers.get(ThreadLocalRandom.current().nextInt(servers.size()));
    }
}
