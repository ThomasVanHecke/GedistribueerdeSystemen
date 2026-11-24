package dev.distributedsystems.bulletinboard.api;

import java.rmi.Remote;
import java.rmi.RemoteException;

/**
 * IChatService
 */
public interface IChatService extends Remote {
    void put(DoubleHashedLocation loc, EncryptedPayload message) throws RemoteException, DataSourceException;

    EncryptedPayload get(SingleHashedLocation loc) throws RemoteException, LocationEmptyException, DataSourceException;
}
