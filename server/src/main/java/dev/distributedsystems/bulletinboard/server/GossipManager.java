package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.Events;
import dev.distributedsystems.bulletinboard.api.ServerInfo;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public class GossipManager {
    private static final long GOSSIP_INTERVAL_MS = 1000;
    private static final long FAIL_TIMEOUT_MS = 5000;
    private static final int MAX_PAYLOAD_BYTES = 4096;
    private static final char FIELD_SEPARATOR = ';';
    private static final String RECORD_SEPARATOR = "\n";

    private final String selfId;
    private final int port;
    private final DatagramSocket socket;
    private final ConcurrentHashMap<String, ServerState> membership = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<Consumer<List<ServerInfo>>> membershipListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<ServerInfo> seeds = new CopyOnWriteArrayList<>();
    private final Set<String> seedIds = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);
    private final Random random = new Random();
    private final ServerState selfState;

    private enum MergeResult {
        NONE,
        HEARTBEAT,
        MEMBERSHIP
    }

    /**
     * Mutable, thread-safe liveness state for one immutable {@link ServerInfo}.
     */
    private static final class ServerState {
        private volatile ServerInfo info;
        private volatile long incarnation;
        private volatile long heartbeat;
        private volatile long lastUpdated;
        private volatile Status status;

        private ServerState(ServerInfo info, long incarnation, long heartbeat) {
            this.info = info;
            this.incarnation = incarnation;
            this.heartbeat = heartbeat;
            this.lastUpdated = System.currentTimeMillis();
            this.status = Status.ALIVE;
        }

        private synchronized void beat(long now) {
            this.heartbeat++;
            this.lastUpdated = now;
            this.status = Status.ALIVE;
        }

        private synchronized MergeResult merge(
                ServerInfo incomingInfo, long incomingIncarnation, long incomingHeartbeat, long now) {
            boolean newer = incomingIncarnation > this.incarnation
                    || (incomingIncarnation == this.incarnation && incomingHeartbeat > this.heartbeat);
            if (!newer) return MergeResult.NONE;

            boolean membershipChanged = !this.info.equals(incomingInfo)
                    || this.incarnation != incomingIncarnation
                    || this.status != Status.ALIVE;

            this.info = incomingInfo;
            this.incarnation = incomingIncarnation;
            this.heartbeat = incomingHeartbeat;
            this.lastUpdated = now;
            this.status = Status.ALIVE;

            return membershipChanged ? MergeResult.MEMBERSHIP : MergeResult.HEARTBEAT;
        }

        private synchronized void markDead() {
            this.status = Status.DEAD;
        }

        private boolean isAlive() {
            return this.status == Status.ALIVE;
        }

        private boolean isDiscovered() {
            return this.incarnation > 0;
        }

        private ServerInfo info() {
            return this.info;
        }

        private long incarnation() {
            return this.incarnation;
        }

        private long heartbeat() {
            return this.heartbeat;
        }

        private long lastUpdated() {
            return this.lastUpdated;
        }
    }

    public GossipManager(ServerInfo self, List<InetSocketAddress> seedPeers) throws SocketException {
        this.selfId = self.id();
        this.port = self.gossipPort();
        this.socket = new DatagramSocket(this.port);
        this.selfState = new ServerState(self, System.currentTimeMillis(), 0);
        this.membership.put(this.selfId, this.selfState);

        addSeeds(seedPeers);
    }

    /**
     * Adds seed endpoints discovered later, for example when a Kubernetes
     * headless Service DNS record changes as pods are added.
     */
    public void addSeeds(List<InetSocketAddress> seedPeers) {
        for (InetSocketAddress seed : seedPeers) {
            addSeed(new ServerInfo(seed.getHostString(), seed.getPort(), 0));
        }
    }

    private void addSeed(ServerInfo seed) {
        if (seed.id().equals(this.selfId)) return;
        if (this.seedIds.add(seed.id())) {
            this.seeds.add(seed);
        }
        ensureSeed(seed);
    }

    private ServerState ensureSeed(ServerInfo seed) {
        if (seed.id().equals(this.selfId)) return null;

        ServerState existing = this.membership.get(seed.id());
        if (existing != null) return existing;

        ServerState created = new ServerState(seed, 0, 0);
        ServerState raced = this.membership.putIfAbsent(seed.id(), created);
        return raced != null ? raced : created;
    }

    public void start() {
        Thread listener = new Thread(this::receiveLoop, "gossip-listener-" + this.port);
        listener.setDaemon(true);
        listener.start();

        scheduler.scheduleAtFixedRate(this::gossipTick, 0, GOSSIP_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    public List<ServerInfo> getServers() {
        return snapshot(false);
    }

    public List<ServerInfo> getAliveServers() {
        return snapshot(true);
    }

    public boolean isAlive(String serverId) {
        if (serverId == null) return false;
        ServerState state = this.membership.get(serverId);
        return state != null && state.isAlive();
    }

    /**
     * True when the peer's incarnation is newer than this server's own. The
     * incarnation is stamped at startup, so this distinguishes a peer that
     * joined later from peers that were already running when this server
     * started. Used to make only the existing side drive a scale-up copy.
     */
    public boolean startedAfterSelf(String serverId) {
        ServerState state = this.membership.get(serverId);
        return state != null && state.incarnation() > this.selfState.incarnation();
    }

    private List<ServerInfo> snapshot(boolean aliveOnly) {
        List<ServerInfo> servers = new ArrayList<>();
        for (ServerState state : this.membership.values()) {
            if (aliveOnly && !state.isAlive()) continue;
            if (state.isDiscovered() && state.info().registryPort() > 0) {
                servers.add(state.info());
            }
        }
        servers.sort(Comparator.comparing(ServerInfo::id));
        return List.copyOf(servers);
    }

    /**
     * Registers a listener that is called whenever a server joins, leaves, or
     * changes its advertised endpoints. The listener is also called immediately
     * with the current server list.
     */
    public void onMembershipChange(Consumer<List<ServerInfo>> listener) {
        if (listener == null) return;
        this.membershipListeners.add(listener);
        listener.accept(getAliveServers());
    }

    private void notifyMembershipChanged() {
        if (this.membershipListeners.isEmpty()) return;

        List<ServerInfo> snapshot = getAliveServers();
        for (Consumer<List<ServerInfo>> listener : this.membershipListeners) {
            try {
                listener.accept(snapshot);
            } catch (RuntimeException e) {
                System.err.println("[" + this.selfId + "] membership listener failed: " + e);
            }
        }
    }

    private void gossipTick() {
        try {
            long now = System.currentTimeMillis();

            this.selfState.beat(now);

            // Dead peers intentionally stay in membership and on the ring. Only
            // their liveness status changes, so hinted handoffs can be replayed
            // when they come back. A restarted peer replaces its entry through a
            // newer incarnation instead of being removed here.
            boolean membershipChanged = false;
            for (Map.Entry<String, ServerState> entry : this.membership.entrySet()) {
                String serverId = entry.getKey();
                if (serverId.equals(this.selfId)) continue;

                ServerState state = entry.getValue();
                long age = now - state.lastUpdated();
                if (age > FAIL_TIMEOUT_MS && state.isAlive()) {
                    state.markDead();
                    if (state.isDiscovered()) {
                        membershipChanged = true;
                        System.out.printf("[%s] Marked peer DEAD (kept on ring): %s%n", this.selfId, serverId);
                        Events.emit("peer_dead", this.selfId, serverId, null);
                    }
                }
            }
            if (membershipChanged) notifyMembershipChanged();

            // Always gossip to configured seeds, even while they are marked DEAD.
            // This makes discovery independent of server start order and lets an
            // isolated node rejoin when a seed comes back.
            List<ServerState> targets = new ArrayList<>();
            for (ServerInfo seed : this.seeds) {
                ServerState seedState = ensureSeed(seed);
                if (seedState != null) targets.add(seedState);
            }

            List<ServerState> candidates = new ArrayList<>();
            for (ServerState state : this.membership.values()) {
                if (!state.info().id().equals(this.selfId) && state.isAlive()) {
                    candidates.add(state);
                }
            }

            if (!candidates.isEmpty()) {
                ServerState target = candidates.get(random.nextInt(candidates.size()));
                boolean alreadyTargeted = false;
                for (ServerState existing : targets) {
                    if (existing.info().id().equals(target.info().id())) {
                        alreadyTargeted = true;
                        break;
                    }
                }
                if (!alreadyTargeted) targets.add(target);
            }

            for (ServerState target : targets) {
                try {
                    sendGossip(target);
                } catch (IOException e) {
                    if (!this.seedIds.contains(target.info().id())) {
                        System.out.printf(
                                "[%s] gossip to %s failed: %s%n",
                                this.selfId, target.info().id(), e.getMessage());
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void sendGossip(ServerState target) throws IOException {
        ByteArrayOutputStream payload = new ByteArrayOutputStream(MAX_PAYLOAD_BYTES);
        appendGossipRecord(payload, this.selfState);

        // Dead peers are gossiped as well (with their last known incarnation and
        // heartbeat) so every server keeps the same ring. Otherwise a node that
        // joins after a peer died would compute a different ring. Seeds that
        // have never responded are not part of the ring yet and are skipped.
        for (ServerState state : this.membership.values()) {
            if (state == this.selfState || !state.isDiscovered()) continue;
            appendGossipRecord(payload, state);
        }

        byte[] data = payload.toByteArray();
        if (data.length == 0) return;

        ServerInfo targetInfo = target.info();
        DatagramPacket packet = new DatagramPacket(
                data, data.length, InetAddress.getByName(targetInfo.host()), targetInfo.gossipPort());
        this.socket.send(packet);
        Events.emit("gossip_sent", this.selfId, targetInfo.id(), null);
    }

    private void appendGossipRecord(ByteArrayOutputStream payload, ServerState state) {
        ServerInfo info = state.info();
        String record = info.id()
                + FIELD_SEPARATOR
                + info.host()
                + FIELD_SEPARATOR
                + info.gossipPort()
                + FIELD_SEPARATOR
                + info.registryPort()
                + FIELD_SEPARATOR
                + state.incarnation()
                + FIELD_SEPARATOR
                + state.heartbeat()
                + RECORD_SEPARATOR;

        byte[] bytes = record.getBytes(StandardCharsets.UTF_8);
        if (payload.size() + bytes.length > MAX_PAYLOAD_BYTES) return;
        payload.writeBytes(bytes);
    }

    private void receiveLoop() {
        byte[] buffer = new byte[MAX_PAYLOAD_BYTES];
        while (!this.socket.isClosed()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                socket.receive(packet);
                String payload = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
                Events.emit("gossip_recv", firstRecordId(payload), this.selfId, null);
                mergeState(payload);
            } catch (IOException e) {
                if (!this.socket.isClosed()) e.printStackTrace();
            }
        }
    }

    private static String firstRecordId(String payload) {
        int newline = payload.indexOf('\n');
        String first = newline < 0 ? payload : payload.substring(0, newline);
        return first.split(String.valueOf(FIELD_SEPARATOR), 2)[0].trim();
    }

    private void mergeState(String payload) {
        long now = System.currentTimeMillis();
        boolean[] membershipChanged = {false};

        for (String line : payload.split(RECORD_SEPARATOR)) {
            if (line.isBlank()) continue;

            String[] fields = line.split(String.valueOf(FIELD_SEPARATOR), -1);
            if (fields.length != 6) continue;

            String id = fields[0].trim();
            String host = fields[1].trim();
            int gossipPort;
            int registryPort;
            long incarnation;
            long heartbeat;
            try {
                gossipPort = Integer.parseInt(fields[2].trim());
                registryPort = Integer.parseInt(fields[3].trim());
                incarnation = Long.parseLong(fields[4].trim());
                heartbeat = Long.parseLong(fields[5].trim());
            } catch (NumberFormatException e) {
                continue;
            }

            if (id.isEmpty() || host.isEmpty()) continue;
            if (!isValidPort(gossipPort) || !isValidPortOrZero(registryPort)) continue;
            if (incarnation <= 0 || heartbeat < 0) continue;
            if (!id.equals(host + ":" + gossipPort)) continue;
            if (id.equals(this.selfId)) continue;

            ServerInfo incomingInfo = new ServerInfo(id, host, gossipPort, registryPort);
            this.membership.compute(id, (key, existing) -> {
                if (existing == null) {
                    System.out.printf("[%s] Discovered new server via gossip: %s%n", selfId, id);
                    membershipChanged[0] = true;
                    Events.emit("peer_alive", selfId, id, null);
                    return new ServerState(incomingInfo, incarnation, heartbeat);
                }

                // Accept higher incarnations, or newer heartbeats within the same
                // incarnation. This lets a restarted server replace its old state.
                MergeResult result = existing.merge(incomingInfo, incarnation, heartbeat, now);
                if (result == MergeResult.MEMBERSHIP) {
                    membershipChanged[0] = true;
                }
                return existing;
            });
        }

        if (membershipChanged[0]) notifyMembershipChanged();
    }

    private static boolean isValidPort(int port) {
        return port > 0 && port <= 65535;
    }

    private static boolean isValidPortOrZero(int port) {
        return port >= 0 && port <= 65535;
    }

    public void stop() {
        scheduler.shutdownNow();
        socket.close();
    }

    public String getId() {
        return this.selfId;
    }
}
