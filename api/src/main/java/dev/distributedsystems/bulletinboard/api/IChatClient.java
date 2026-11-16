package dev.distributedsystems.bulletinboard.api;

import java.rmi.NotBoundException;
import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;

/**
 * IChatClient
 */
public interface IChatClient extends Remote {
    public void receiveMessage(String message) throws RemoteException;
    public String getUsername() throws RemoteException; 
    public List<String> getGroups() throws RemoteException;
    public void connect() throws RemoteException, NotBoundException;
}
