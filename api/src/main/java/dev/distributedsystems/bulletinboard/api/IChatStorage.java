package dev.distributedsystems.bulletinboard.api;

import java.rmi.Remote;
import java.rmi.RemoteException;

/**
 * Internal peer-to-peer storage contract. This interface is bound in a
 * server-only registry and is never exposed through the public registry.
 */
public interface IChatStorage extends Remote {
    void putLocal(DoubleHashedLocation location, EncryptedPayload payload) throws RemoteException, DataSourceException;

    EncryptedPayload getLocal(SingleHashedLocation location)
            throws RemoteException, LocationEmptyException, DataSourceException;
}
