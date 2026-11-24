package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.DataSourceException;
import dev.distributedsystems.bulletinboard.api.DoubleHashedLocation;
import dev.distributedsystems.bulletinboard.api.EncryptedPayload;
import dev.distributedsystems.bulletinboard.api.IChatStorage;
import dev.distributedsystems.bulletinboard.api.LocationEmptyException;
import dev.distributedsystems.bulletinboard.api.SingleHashedLocation;
import java.rmi.RemoteException;

/**
 * Internal peer-only storage endpoint. Delegates to ChatService's local
 * operations so forwarded requests never re-enter the ring.
 */
final class ChatStorageService implements IChatStorage {
    private final ChatService chatService;

    ChatStorageService(ChatService chatService) {
        this.chatService = chatService;
    }

    @Override
    public void putLocal(DoubleHashedLocation location, EncryptedPayload payload)
            throws RemoteException, DataSourceException {
        chatService.putLocal(location, payload);
    }

    @Override
    public EncryptedPayload getLocal(SingleHashedLocation location)
            throws RemoteException, LocationEmptyException, DataSourceException {
        return chatService.getLocal(location);
    }
}
