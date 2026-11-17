package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.*;
import java.rmi.RemoteException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * ChatService
 */
public class ChatService implements IChatService {

    private final CountDownLatch mailboxReady = new CountDownLatch(1);
    private volatile Mailbox mailbox;

    public ChatService() {}

    /**
     * Called by the server after ZooKeeper has assigned this server an index.
     */
    public void setMailbox(Mailbox mailbox) {
        this.mailbox = mailbox;
        this.mailboxReady.countDown();
    }

    @Override
    public void put(DoubleHashedLocation location, EncryptedPayload payload) throws RemoteException {
        requireMailbox().put(location, payload);
    }

    @Override
    public EncryptedPayload get(SingleHashedLocation location) throws RemoteException {
        return requireMailbox().get(location.toDoubleHashedLocation());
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
