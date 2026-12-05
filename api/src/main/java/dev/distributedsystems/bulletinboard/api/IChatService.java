package dev.distributedsystems.bulletinboard.api;

import java.rmi.Remote;
import java.rmi.RemoteException;

/**
 * IChatService
 */
public interface IChatService extends Remote {
    Challenge getChallenge(ChallengeRequest request) throws RemoteException;

    void put(ChallengeResponse response) throws RemoteException, DataSourceException;

    EncryptedPayload get(SingleHashedLocation loc) throws RemoteException, LocationEmptyException, DataSourceException;
}
