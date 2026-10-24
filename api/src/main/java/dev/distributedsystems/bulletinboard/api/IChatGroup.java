package dev.distributedsystems.bulletinboard.api;

import java.rmi.RemoteException;

/**
 * IChatGroup
 */
public interface IChatGroup {
  public void receiveMessage(String message) throws RemoteException;
  public boolean containsUser(String username) throws RemoteException;
  public boolean joinGroup(IChatClient client) throws RemoteException;
  public boolean leaveGroup(IChatClient client) throws RemoteException;
}
