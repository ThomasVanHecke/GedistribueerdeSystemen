package dev.distributedsystems.bulletinboard.api;

import java.rmi.Remote;
import java.rmi.RemoteException;

/**
 * IChatService
 */
public interface IChatService extends Remote {
  // TODO: MessageException
  public void add(int mailbox, Message message) throws RemoteException;
  public Message get(int mailbox, String tag) throws RemoteException;
}
