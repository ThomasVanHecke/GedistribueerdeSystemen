package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.*;
import java.math.BigInteger;
import java.rmi.RemoteException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Public client-facing chat service. It routes each operation to the mailbox
 * owner on the consistent-hash ring and forwards internally when necessary.
 */
public class ChatService implements IChatService {

    private final CountDownLatch mailboxReady = new CountDownLatch(1);
    private volatile Mailbox mailbox;
    private volatile PeerDirectory directory;

    private final ChallengeService challengeService;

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
        ServerInfo owner = ownerFor(location.asUnsigned(), peers);

        if (owner == null || owner.id().equals(peers.self().id())) {
            putLocal(location, payload);
            return;
        }

        IChatStorage storage = peers.storageFor(owner);
        if (storage == null) {
            throw new RemoteException("owner unavailable: " + owner.id());
        }
        storage.putLocal(location, payload);
    }

    @Override
    public EncryptedPayload get(SingleHashedLocation location)
            throws RemoteException, LocationEmptyException, DataSourceException {
        PeerDirectory peers = this.directory;
        ServerInfo owner = ownerFor(location.toDoubleHashedLocation().asUnsigned(), peers);

        if (owner == null || owner.id().equals(peers.self().id())) {
            return getLocal(location);
        }

        IChatStorage storage = peers.storageFor(owner);
        if (storage == null) {
            throw new RemoteException("owner unavailable: " + owner.id());
        }
        return storage.getLocal(location);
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
