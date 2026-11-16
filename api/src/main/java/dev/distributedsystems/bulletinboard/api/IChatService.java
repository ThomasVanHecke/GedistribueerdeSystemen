package dev.distributedsystems.bulletinboard.api;

import java.rmi.Remote;
import java.rmi.RemoteException;

/**
 * IChatService
 */
public interface IChatService extends Remote {
  public boolean register(IChatClient client) throws RemoteException;
  public boolean quit(IChatClient client) throws RemoteException;
  public void broadcast(String sender, String message) throws RemoteException;
  public boolean sendPrivateMessage(String sender, String receiver, String message) throws RemoteException;
  public boolean sendGroupMessage(String sender, String group, String message) throws RemoteException;
  public boolean createGroup(String name) throws RemoteException;
  public boolean joinGroup(String name, IChatClient client) throws RemoteException; 
  // TODO: MessageException
  public void add(int mailbox, Message message) throws RemoteException;
  public Message get(int mailbox, String tag) throws RemoteException;
}
