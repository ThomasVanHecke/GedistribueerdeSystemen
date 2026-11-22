package dev.distributedsystems.bulletinboard.api;

import java.rmi.Remote;
import java.rmi.RemoteException;

/**
 * Client-facing membership endpoint. The server selects a random alive server
 * so clients never need to know how many servers exist.
 */
public interface IMembership extends Remote {
    ServerInfo getServer() throws RemoteException;
}
