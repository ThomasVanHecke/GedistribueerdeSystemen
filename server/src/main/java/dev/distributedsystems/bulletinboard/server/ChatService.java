package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.DataSourceException;
import dev.distributedsystems.bulletinboard.api.DoubleHashedLocation;
import dev.distributedsystems.bulletinboard.api.EncryptedPayload;
import dev.distributedsystems.bulletinboard.api.Env;
import dev.distributedsystems.bulletinboard.api.IChatService;
import dev.distributedsystems.bulletinboard.api.IChatStorage;
import dev.distributedsystems.bulletinboard.api.LocationEmptyException;
import dev.distributedsystems.bulletinboard.api.ServerInfo;
import dev.distributedsystems.bulletinboard.api.SingleHashedLocation;
import java.math.BigInteger;
import java.rmi.RemoteException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Public client-facing chat service. It routes each operation to the mailbox
 * owner on the consistent-hash ring and forwards internally when necessary.
 */
public class ChatService implements IChatService {

    private final CountDownLatch mailboxReady = new CountDownLatch(1);
    private volatile Mailbox mailbox;
    private volatile PeerDirectory directory;

    private final ChallengeService challengeService;
    // TODO: maybe refactor this as ENV?
    private static final int REPLICATION_FACTOR = 3;
    private static final int WRITE_QUORUM = 2;
    private static final int READ_QUORUM = 2;

    private record Hint(DoubleHashedLocation location, EncryptedPayload payload) {}

    private static final int DEFAULT_HINT_REPLAY_INTERVAL_MS = 60_000;

    private final ConcurrentMap<String, ConcurrentLinkedQueue<Hint>> hints = new ConcurrentHashMap<>();
    private final AtomicBoolean hintReplayStarted = new AtomicBoolean();
    private final ScheduledExecutorService hintReplayer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "hint-replayer");
        thread.setDaemon(true);
        return thread;
    });

    private void recordHint(String targetServerId, DoubleHashedLocation location, EncryptedPayload payload) {
        // compute() keeps adding a hint and removing an empty queue for the same
        // target mutually exclusive, so a concurrently replayed target cannot
        // lose the hint that was just recorded.
        this.hints.compute(targetServerId, (key, queue) -> {
            if (queue == null) queue = new ConcurrentLinkedQueue<>();
            queue.add(new Hint(location, payload));
            return queue;
        });
        System.out.println("[put] recording hint for " + targetServerId + " (offline) @ " + location.asUnsigned());
    }

    public ChatService(ChallengeService challengeService) {
        this.challengeService = challengeService;
    }

    /**
     * Called by the server after its local mailbox has been created.
     */
    public void setMailbox(Mailbox mailbox) {
        this.mailbox = mailbox;
        this.mailboxReady.countDown();
    }

    /**
     * Called by the server after the membership/peer directory is available.
     */
    public void setPeerDirectory(PeerDirectory directory) {
        this.directory = directory;
    }

    /**
     * Starts the background task that replays hinted handoffs once their
     * target peer is alive again. Runs every {@code HINT_REPLAY_INTERVAL_MS}
     * (default one minute).
     */
    void startHintReplay() {
        if (!this.hintReplayStarted.compareAndSet(false, true)) return;

        int configured = Env.getInt("HINT_REPLAY_INTERVAL_MS", DEFAULT_HINT_REPLAY_INTERVAL_MS);
        long interval = configured > 0 ? configured : DEFAULT_HINT_REPLAY_INTERVAL_MS;
        System.out.println("[hints] starting hint replayer every " + interval + "ms");

        this.hintReplayer.scheduleWithFixedDelay(this::replayHintsSafely, interval, interval, TimeUnit.MILLISECONDS);
    }

    void stopHintReplay() {
        if (!this.hintReplayStarted.compareAndSet(true, false)) return;
        this.hintReplayer.shutdownNow();
        System.out.println("[hints] hint replayer stopped");
    }

    private void replayHintsSafely() {
        try {
            replayHints();
        } catch (RuntimeException e) {
            System.err.println("[hints] replay tick failed: " + e);
            e.printStackTrace();
        }
    }

    private void replayHints() {
        PeerDirectory peers = this.directory;
        if (peers == null) {
            System.out.println("[hints] no peer directory available; skipping replay");
            return;
        }
        if (this.hints.isEmpty()) return;

        int pending = 0;
        for (ConcurrentLinkedQueue<Hint> queue : this.hints.values()) {
            pending += queue.size();
        }
        System.out.println("[hints] replay tick: " + this.hints.size() + " target(s), " + pending + " pending hint(s)");

        Map<String, ServerInfo> ring = new HashMap<>();
        for (ServerInfo server : peers.servers()) {
            ring.put(server.id(), server);
        }

        for (Map.Entry<String, ConcurrentLinkedQueue<Hint>> entry : this.hints.entrySet()) {
            String targetId = entry.getKey();
            ConcurrentLinkedQueue<Hint> queue = entry.getValue();

            if (queue.isEmpty()) {
                this.hints.computeIfPresent(targetId, (id, current) -> current.isEmpty() ? null : current);
                continue;
            }

            ServerInfo target = ring.get(targetId);
            if (target == null) {
                System.out.println(
                        "[hints] peer " + targetId + " is no longer on the ring; keeping " + queue.size() + " hint(s)");
                continue;
            }

            if (!peers.isAlive(targetId)) {
                System.out.println("[hints] peer " + targetId + " is still DEAD; keeping " + queue.size() + " hint(s)");
                continue;
            }

            IChatStorage storage = peers.storageFor(target);
            if (storage == null) {
                System.out.println("[hints] peer " + targetId + " is ALIVE but its storage stub is not resolved yet;"
                        + " keeping " + queue.size() + " hint(s)");
                continue;
            }

            int replayed = 0;
            int failed = 0;
            while (true) {
                Hint hint = queue.peek();
                if (hint == null) break;

                try {
                    storage.putLocal(hint.location(), hint.payload());
                    queue.poll();
                    replayed++;
                    System.out.println(
                            "[hints] replayed hint @" + hint.location().asUnsigned() + " to " + targetId);
                } catch (RemoteException | DataSourceException e) {
                    failed++;
                    System.err.println("[hints] failed to replay hint @"
                            + hint.location().asUnsigned() + " to " + targetId + ": " + e.getMessage());
                    break;
                }
            }

            System.out.println("[hints] peer " + targetId + ": replayed " + replayed + ", failed " + failed
                    + ", remaining " + queue.size());
            this.hints.computeIfPresent(targetId, (id, current) -> current.isEmpty() ? null : current);
        }
    }

    @Override
    public Challenge getChallenge(ChallengeRequest request) throws RemoteException {
        return challengeService.issueChallenge(request);
    }

    @Override
    public void put(ChallengeResponse response) throws RemoteException, DataSourceException, InvalidChallengeException {
        if (!challengeService.verifyChallenge(response)) {
            throw new InvalidChallengeException("Invalid challenge");
        }

        DoubleHashedLocation location = response.challenge().req().loc();
        EncryptedPayload payload = response.payload();

        PeerDirectory peers = this.directory;
        List<ServerInfo> owners = ownersFor(location.asUnsigned(), peers, REPLICATION_FACTOR);
        if (owners.isEmpty()) {
            System.err.println("[put] no peers where found to store the message! storing it locally");
            putLocal(location, payload);
            return;
        }

        int requiredWrites = Math.min(WRITE_QUORUM, owners.size());
        int successes = 0;
        // System.out.println("[put] writing to " + owners.size() + " owner(s) (quorum=" + requiredWrites + ")");

        for (ServerInfo owner : owners) {
            try {
                if (owner.id().equals(peers.self().id())) {
                    putLocal(location, payload);
                    // System.out.println("[put] stored locally on self (" + owner.id() + ")");
                } else {
                    if (peers.isAlive(owner.id())) {
                        IChatStorage storage = peers.storageFor(owner);
                        if (storage == null) throw new RemoteException("unavailable");
                        storage.putLocal(location, payload);
                    } else {
                        throw new RemoteException("peer is dead");
                    }
                    // System.out.println("[put] stored remotely on " + owner.id());
                }
                successes++;
            } catch (RemoteException e) {
                recordHint(owner.id(), location, payload);
            }
        }

        if (successes < requiredWrites) {
            System.err.println("[put] write quorum not reached: " + successes + "/" + requiredWrites);
            throw new DataSourceException("Write quorum not reached: " + successes + "/" + requiredWrites);
        }
        // System.out.println("[put] completed (" + successes + "/" + owners.size() + " succeeded)");
    }

    @Override
    public EncryptedPayload get(SingleHashedLocation location)
            throws RemoteException, LocationEmptyException, DataSourceException {
        PeerDirectory peers = this.directory;
        List<ServerInfo> owners = ownersFor(location.toDoubleHashedLocation().asUnsigned(), peers, REPLICATION_FACTOR);
        if (owners.isEmpty()) {
            return getLocal(location);
        }

        int requiredReads = Math.min(READ_QUORUM, owners.size());
        int responses = 0;
        EncryptedPayload found = null;
        // System.out.println("[get] reading from " + owners.size() + " owner(s) (quorum=" + requiredReads + ")");

        for (ServerInfo owner : owners) {
            try {
                EncryptedPayload candidate;
                if (owner.id().equals(peers.self().id())) {
                    candidate = getLocal(location);
                } else {
                    if (peers.isAlive(owner.id())) {
                        IChatStorage storage = peers.storageFor(owner);
                        if (storage == null) throw new RemoteException("unavailable");
                        candidate = storage.getLocal(location);
                    } else {
                        throw new RemoteException("peer is dead");
                    }
                }
                responses++;
                // System.out.println("[get] payload found on " + owner.id());
                // TODO: add timestamps as we can overwrite locations ig
                if (found == null) {
                    found = candidate;
                }
            } catch (LocationEmptyException e) {
                responses++;
                // System.out.println("[get] location empty on " + owner.id());
            } catch (RemoteException e) {
                // Skip unresponsive node
                System.err.println("[get] failed to reach " + owner.id() + ": " + e.getMessage());
            }

            if (responses >= requiredReads && found != null) {
                // System.out.println("[get] read quorum reached (" + responses + "/" + requiredReads + "), returning
                // payload");
                return found;
            }
        }

        if (found != null) {
            // We have found a payload but there where not enough replicas
            // just return this is best effort
            // System.err.println("[get] returning best-effort payload without full quorum (" + responses + "/"
            //        + requiredReads + ")");
            return found; // or if responses >= requiredReads
        }

        if (responses >= requiredReads) {
            // System.out.println("[get] location empty across quorum (" + responses + "/" + requiredReads + ")");
            throw new LocationEmptyException();
        }
        System.err.println("[get] read quorum not reached: " + responses + "/" + requiredReads);
        throw new DataSourceException("Read quorum not reached: " + responses + "/" + requiredReads);
    }

    void putLocal(DoubleHashedLocation location, EncryptedPayload payload) throws RemoteException, DataSourceException {
        requireMailbox().put(location, payload);
    }

    EncryptedPayload getLocal(SingleHashedLocation location)
            throws RemoteException, LocationEmptyException, DataSourceException {
        return requireMailbox().get(location.toDoubleHashedLocation());
    }

    private static ServerInfo ownerFor(BigInteger key, PeerDirectory directory) {
        if (directory == null) return null;

        List<ServerInfo> servers = directory.servers();
        if (servers == null || servers.isEmpty()) return null;

        return new ConsistentHashRing(servers).owner(key);
    }

    private static List<ServerInfo> ownersFor(BigInteger key, PeerDirectory directory, int k) {
        if (directory == null) return null;

        List<ServerInfo> servers = directory.servers();
        if (servers == null || servers.isEmpty()) return null;

        return new ConsistentHashRing(servers).owners(key, k);
    }

    private Mailbox requireMailbox() throws RemoteException {
        try {
            if (!this.mailboxReady.await(5, TimeUnit.SECONDS)) {
                throw new RemoteException("server not ready");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RemoteException("interrupted while waiting for the mailbox", e);
        }

        Mailbox ready = this.mailbox;
        if (ready == null) throw new RemoteException("server not ready");
        return ready;
    }
}
