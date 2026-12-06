package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.Env;
import dev.distributedsystems.bulletinboard.api.Events;
import dev.distributedsystems.bulletinboard.api.IChatService;
import dev.distributedsystems.bulletinboard.api.IChatStorage;
import dev.distributedsystems.bulletinboard.api.IMembership;
import dev.distributedsystems.bulletinboard.api.ServerInfo;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.rmi.NoSuchObjectException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class ChatServer implements PeerDirectory {
    private static final String CHATSERVICE_BINDING = "chatservice";
    private static final String MEMBERSHIP_BINDING = "membership";
    private static final String CHATSTORAGE_BINDING = "chatstorage";
    private static final int PEER_REGISTRY_OFFSET = 100;
    private static final long PEER_REFRESH_INTERVAL_MS = 3000;

    private ServerInfo self;
    private ChatService service;
    private MembershipEndpoint membership;
    private ChatStorageService storage;
    private Mailbox mailbox;
    private Registry registry;
    private Registry peerRegistry;
    private IChatService chatServiceStub;
    private IMembership membershipStub;
    private IChatStorage chatStorageStub;
    private GossipManager gossiper;
    private PeerTimeoutSocketFactory peerRmiSockets;
    private ChallengeService challengeService;

    private final ConcurrentHashMap<String, PeerConnection> peerConnections = new ConcurrentHashMap<>();
    private final ScheduledExecutorService peerUpdater = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "peer-updater");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean stopped = new AtomicBoolean();
    private final Set<String> knownServerIds = ConcurrentHashMap.newKeySet();

    private record PeerConnection(ServerInfo info, IChatService chatService, IChatStorage storage) {}

    public ChatServer() throws RemoteException, SocketException {
        SecureRandom rng = new SecureRandom();
        byte[] serverSecret = new byte[32];
        rng.nextBytes(serverSecret);
        challengeService = new ChallengeService(serverSecret, 60 * 1000, 16);

        try {
            int serverIndex = Env.getInt("SERVER_INDEX", 0);
            if (serverIndex < 0) {
                throw new IllegalArgumentException("SERVER_INDEX must be >= 0");
            }

            // Server index is a convenience for running several servers on one
            // host. Containers and pods keep the default index and get a distinct
            // network identity through SERVER_HOST instead.
            int gossipPort = Env.getInt("SERVER_GOSSIP_PORT", 5001 + serverIndex);
            int registryPort = Env.getInt("SERVER_REGISTRY_PORT", 1099 + serverIndex * 10);
            int chatStubPort = Env.getInt("SERVER_CHATSERVICE_STUB_PORT", 1100 + serverIndex * 10);
            int peerRegistryPort = registryPort + PEER_REGISTRY_OFFSET;
            if (peerRegistryPort > 65535) {
                throw new IllegalArgumentException("SERVER_REGISTRY_PORT + 100 is not a valid port");
            }

            String configuredHost = Env.get("SERVER_HOST", "127.0.0.1");
            String serverHost = "auto".equalsIgnoreCase(configuredHost) ? detectAdvertisedHost() : configuredHost;

            // RMI stubs must advertise the address other peers can actually reach.
            if (System.getProperty("java.rmi.server.hostname") == null) {
                System.setProperty("java.rmi.server.hostname", serverHost);
            }

            int seedPort = Env.getInt("SERVER_SEED_PORT", 5001);
            this.self = new ServerInfo(serverHost, gossipPort, registryPort);
            this.knownServerIds.add(this.self.id());
            List<InetSocketAddress> seedServers = parseSeedServers(serverHost, seedPort);

            // Internal peer RMI calls must not block on the OS TCP timeouts when
            // a server becomes unresponsive; a failed call records a hint.
            this.peerRmiSockets = new PeerTimeoutSocketFactory(Env.getInt("PEER_RMI_TIMEOUT_MS", 3000));

            this.registry = LocateRegistry.createRegistry(registryPort);
            this.service = new ChatService(challengeService);
            this.chatServiceStub = (IChatService) UnicastRemoteObject.exportObject(this.service, chatStubPort);
            this.registry.rebind(CHATSERVICE_BINDING, this.chatServiceStub);

            this.gossiper = new GossipManager(this.self, seedServers);

            // Public client-facing membership endpoint. The client gets one
            // random server and never sees the full membership list.
            this.membership = new MembershipEndpoint(this.gossiper, this.self);
            this.membershipStub = (IMembership)
                    UnicastRemoteObject.exportObject(this.membership, Env.getInt("SERVER_MEMBERSHIP_STUB_PORT", 0));
            this.registry.rebind(MEMBERSHIP_BINDING, this.membershipStub);

            // Internal peer-only registry. It is deliberately not exposed through
            // the public registry, so clients only see chatservice and membership.
            this.peerRegistry = LocateRegistry.createRegistry(peerRegistryPort);
            this.storage = new ChatStorageService(this.service);
            this.chatStorageStub = (IChatStorage)
                    UnicastRemoteObject.exportObject(storage, 0, this.peerRmiSockets, this.peerRmiSockets);
            this.peerRegistry.rebind(CHATSTORAGE_BINDING, this.chatStorageStub);

            this.service.setPeerDirectory(this);
            this.gossiper.onMembershipChange(this::refreshPeers);

            // Membership events can arrive before a peer's RMI registry is ready,
            // and container DNS may not resolve a new service immediately. Retry
            // unresolved peers until they become reachable.
            this.peerUpdater.scheduleWithFixedDelay(
                    () -> {
                        if (!this.stopped.get()) {
                            refreshSeedService();
                            updatePeerServices(this.gossiper.getAliveServers());
                        }
                    },
                    PEER_REFRESH_INTERVAL_MS,
                    PEER_REFRESH_INTERVAL_MS,
                    TimeUnit.MILLISECONDS);
        } catch (RemoteException | SocketException e) {
            stop();
            throw e;
        }
    }

    @Override
    public ServerInfo self() {
        return this.self;
    }

    @Override
    public List<ServerInfo> servers() {
        // Ring membership: includes DEAD peers on purpose so their hash ranges
        // (and the hints written for them) stay stable until they return.
        return this.gossiper.getServers();
    }

    @Override
    public IChatStorage storageFor(ServerInfo server) {
        PeerConnection connection = this.peerConnections.get(server.id());
        return connection == null ? null : connection.storage();
    }

    @Override
    public boolean isAlive(String serverId) {
        return this.gossiper.isAlive(serverId);
    }

    /**
     * Re-resolves SERVER_SEED_SERVICE on every reconciliation tick so pods
     * added later by the Kubernetes HPA become discoverable.
     */
    private void refreshSeedService() {
        String seedService = Env.get("SERVER_SEED_SERVICE", "");
        if (seedService.isBlank()) return;

        int port = Env.getInt("SERVER_SEED_SERVICE_PORT", Env.getInt("SERVER_SEED_PORT", 5001));
        if (port < 1 || port > 65535) return;

        try {
            List<InetSocketAddress> seeds = new ArrayList<>();
            for (InetAddress address : InetAddress.getAllByName(seedService)) {
                seeds.add(new InetSocketAddress(address, port));
            }
            this.gossiper.addSeeds(seeds);
        } catch (UnknownHostException e) {
            // DNS may not be ready yet; retry on the next tick.
        }
    }

    private static String detectAdvertisedHost() {
        try {
            InetAddress local = InetAddress.getLocalHost();
            if (!local.isLoopbackAddress() && !local.isAnyLocalAddress()) {
                return local.getHostAddress();
            }
        } catch (UnknownHostException ignored) {
            // Fall through to loopback.
        }
        return "127.0.0.1";
    }

    /**
     * Parses SERVER_SEEDS as a comma-separated list of host[:gossipPort]
     * entries. Falls back to SERVER_SEED_HOST/SERVER_SEED_PORT when unset.
     *
     * SERVER_SEED_SERVICE can additionally name a DNS name that resolves to
     * multiple addresses, such as a Kubernetes headless Service.
     */
    private static List<InetSocketAddress> parseSeedServers(String defaultHost, int defaultSeedPort) {
        List<InetSocketAddress> seeds = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        String configured = Env.get("SERVER_SEEDS", "");
        if (configured.isBlank()) {
            addSeed(
                    seeds,
                    seen,
                    Env.get("SERVER_SEED_HOST", defaultHost),
                    Env.getInt("SERVER_SEED_PORT", defaultSeedPort));
        } else {
            for (String raw : configured.split(",")) {
                String entry = raw.trim();
                if (entry.isEmpty()) continue;

                String host = entry;
                int port = defaultSeedPort;
                int separator = entry.lastIndexOf(':');
                if (separator > 0) {
                    host = entry.substring(0, separator).trim();
                    String portText = entry.substring(separator + 1).trim();
                    try {
                        port = Integer.parseInt(portText);
                    } catch (NumberFormatException e) {
                        System.out.println("[server] ignoring malformed seed '" + entry + "'");
                        continue;
                    }
                }

                if (host.startsWith("[") && host.endsWith("]")) {
                    host = host.substring(1, host.length() - 1);
                }
                if (host.isEmpty() || port < 1 || port > 65535) {
                    System.out.println("[server] ignoring malformed seed '" + entry + "'");
                    continue;
                }

                addSeed(seeds, seen, host, port);
            }
        }

        String seedService = Env.get("SERVER_SEED_SERVICE", "");
        if (!seedService.isBlank()) {
            int servicePort = Env.getInt("SERVER_SEED_SERVICE_PORT", defaultSeedPort);
            if (servicePort < 1 || servicePort > 65535) {
                System.out.println("[server] ignoring malformed seed service port " + servicePort);
            } else {
                try {
                    for (InetAddress address : InetAddress.getAllByName(seedService)) {
                        addSeed(seeds, seen, address.getHostAddress(), servicePort);
                    }
                } catch (UnknownHostException e) {
                    System.out.println("[server] cannot resolve seed service '" + seedService + "': " + e.getMessage());
                }
            }
        }

        return seeds;
    }

    private static void addSeed(List<InetSocketAddress> seeds, Set<String> seen, String host, int port) {
        try {
            // Resolve names early so membership IDs use the reachable IP rather
            // than a DNS alias. This is what lets RMI registry lookups work after
            // the initial gossip exchange.
            for (InetAddress address : InetAddress.getAllByName(host)) {
                String resolvedHost = address.getHostAddress();
                String key = resolvedHost + ":" + port;
                if (seen.add(key)) {
                    seeds.add(new InetSocketAddress(address, port));
                }
            }
        } catch (UnknownHostException e) {
            // Keep the unresolved name so GossipManager can retry DNS later.
            String key = host + ":" + port;
            if (seen.add(key)) {
                seeds.add(InetSocketAddress.createUnresolved(host, port));
            }
            System.out.println("[server] seed '" + host + "' is not resolvable yet; will retry");
        }
    }

    public void start() throws Exception {
        if (!this.started.compareAndSet(false, true)) return;

        Runtime.getRuntime().addShutdownHook(new Thread(this::stop, "chatserver-shutdown"));

        // Windows can't handle the ":" in the file name so replacing it with an "_" in the path.
        String safeId = this.gossiper.getId().replace(":", "_");
        mailbox = new Mailbox(Env.get("MAILBOX_DB", "mailbox-" + safeId + ".db"));
        this.service.setMailbox(mailbox);
        this.gossiper.start();
        this.service.startHintReplay();
        Events.emit("server_up", this.self.id(), null, "registry=" + this.self.registryPort());
    }

    /**
     * Returns the current gossip ring membership, including peers that are
     * currently DEAD but still own their hash ranges.
     */
    public List<ServerInfo> getServers() {
        return this.gossiper.getServers();
    }

    /**
     * Returns the currently resolved public IChatService stubs for known peers.
     */
    public Map<String, IChatService> getPeerServices() {
        Map<String, IChatService> peers = new HashMap<>();
        for (Map.Entry<String, PeerConnection> entry : this.peerConnections.entrySet()) {
            peers.put(entry.getKey(), entry.getValue().chatService());
        }
        return Map.copyOf(peers);
    }

    private void refreshPeers(List<ServerInfo> servers) {
        if (this.stopped.get()) return;

        Set<String> added = detectNewServers();
        if (!added.isEmpty()) {
            if (added.size() > 1) {
                System.err.println("[rebalance] WARNING: " + added.size()
                        + " servers joined at once; scale up one at a time for the supported migration path");
            }
            System.out.println("[rebalance] new identity detected; scheduling mailbox copy to " + added);
            this.service.triggerRebalance(added);
        } else if (this.service.hasPendingRebalance()) {
            // A target came back or another membership change happened while
            // copies were still pending.
            this.service.triggerRebalance(Set.of());
        }

        try {
            this.peerUpdater.execute(() -> updatePeerServices(servers));
        } catch (RejectedExecutionException ignored) {
            // The updater is shutting down.
        }
    }

    /**
     * Returns identities that joined after this server. Resurrected peers are
     * not new: dead peers are kept in membership, so a comeback does not
     * change ownership and needs no migration by itself. The incarnation check
     * also keeps a freshly started node from treating the older peers it
     * discovers as migration targets.
     */
    private Set<String> detectNewServers() {
        Set<String> added = new HashSet<>();
        for (ServerInfo info : this.gossiper.getServers()) {
            if (!this.knownServerIds.add(info.id())) continue;
            if (this.gossiper.startedAfterSelf(info.id())) {
                added.add(info.id());
                System.out.println("[membership] new server joined the ring: " + info.id());
            }
        }
        return added;
    }

    private void updatePeerServices(List<ServerInfo> servers) {
        Set<String> active = new HashSet<>();

        for (ServerInfo info : servers) {
            if (this.stopped.get()) return;
            if (info.id().equals(this.gossiper.getId())) continue;
            if (info.registryPort() <= 0) continue;

            int storageRegistryPort = info.registryPort() + PEER_REGISTRY_OFFSET;
            if (storageRegistryPort > 65535) continue;

            active.add(info.id());
            PeerConnection current = this.peerConnections.get(info.id());
            // if (current != null && current.info().equals(info)) continue;

            try {
                Registry remoteRegistry =
                        LocateRegistry.getRegistry(info.host(), info.registryPort(), this.peerRmiSockets);
                IChatService chatService = (IChatService) remoteRegistry.lookup(CHATSERVICE_BINDING);

                Registry remoteStorageRegistry =
                        LocateRegistry.getRegistry(info.host(), storageRegistryPort, this.peerRmiSockets);
                IChatStorage storage = (IChatStorage) remoteStorageRegistry.lookup(CHATSTORAGE_BINDING);

                this.peerConnections.put(info.id(), new PeerConnection(info, chatService, storage));
                // System.out.println(
                //        "[server] resolved peer " + info.id() + " at " + info.host() + ":" + info.registryPort());
            } catch (Exception e) {
                if (current != null) this.peerConnections.remove(info.id(), current);
                System.out.println("[server] unable to resolve peer " + info.id() + ": " + e.getMessage());
            }
        }

        this.peerConnections.keySet().retainAll(active);
    }

    /**
     * Stops the gossip loop and releases the RMI and database resources.
     */
    public void stop() {
        if (!this.stopped.compareAndSet(false, true)) return;

        if (this.service != null) {
            this.service.stopHintReplay();
            this.service.stopRebalance();
        }
        if (this.gossiper != null) {
            this.gossiper.stop();
        }
        this.peerUpdater.shutdownNow();
        this.peerConnections.clear();

        if (this.mailbox != null) {
            this.mailbox.close();
        }
        unexport(this.chatServiceStub);
        unexport(this.membershipStub);
        unexport(this.chatStorageStub);
        unexport(this.peerRegistry);
        unexport(this.registry);
    }

    private static void unexport(Object remote) {
        if (remote == null) return;
        try {
            UnicastRemoteObject.unexportObject((java.rmi.Remote) remote, true);
        } catch (NoSuchObjectException ignored) {
            // Already unexported.
        } catch (ClassCastException ignored) {
            // Not a Remote object (e.g. a registry implementation).
        }
    }
}
