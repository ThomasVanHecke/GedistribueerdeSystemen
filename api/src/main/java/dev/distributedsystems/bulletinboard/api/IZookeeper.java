package dev.distributedsystems.bulletinboard.api;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;

/**
 * IZookeeper
 */
public interface IZookeeper extends Remote {

    /**
     * Registers a server stub and returns the index assigned to it.
     *
     * @return the assigned server index, or -1 if the subscription failed
     */
    public int subscribe(IChatService stub) throws RemoteException;

    public boolean unsubscribe(int idx) throws RemoteException;

    public int serverCount() throws RemoteException;

    public List<IChatService> getServers() throws RemoteException;
}
