package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.IChatService;
import dev.distributedsystems.bulletinboard.api.Mailbox;
import dev.distributedsystems.bulletinboard.api.Message;
import dev.distributedsystems.bulletinboard.api.MessageException;

import java.rmi.RemoteException;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * ChatService
 */
public class ChatService extends UnicastRemoteObject implements IChatService {
  private List<IChatClient> activeClients;
  private Map<String, IChatGroup> activeGroups;

  public ChatService(List<IChatClient> activeClients, Map<String, IChatGroup> activeGroups) throws RemoteException {
    this.activeClients = activeClients;
    this.activeGroups = activeGroups;
  }

  public boolean register(IChatClient client) throws RemoteException {
    boolean isRegistered = false;
    if (isUsernameUnique(client.getUsername())) {
      isRegistered = this.activeClients.add(client);
    }
    return isRegistered;
  }

  public boolean quit(IChatClient client) throws RemoteException {
    boolean hasQuit = false;
    boolean hasQuitGroups = false;
    if (this.activeClients.contains(client)) {
      hasQuit = this.activeClients.remove(client);
    }
    List<String> groups = client.getGroups();
    for (String group: groups) {
      IChatGroup IGroup = this.activeGroups.get(group);
      if (IGroup.containsUser(client.getUsername())) {
        IGroup.leaveGroup(client);
      }
    }
    hasQuitGroups = true;
    return hasQuit && hasQuitGroups;
  }

  public ChatService() {
  }

  /**
   * Called by the server after ZooKeeper has assigned this server an index.
   */
  public void setMailbox(Mailbox mailbox) {
    this.mailbox = mailbox;
    this.mailboxReady.countDown();
  }

  @Override
  public void add(int mailbox, Message message) throws RemoteException {
    try {
      requireMailbox().add(mailbox, message);
    } catch (SQLException | MessageException e) {
      throw new RemoteException("add failed", e);
    }
  }

  @Override
  public Message get(int mailbox, String tag) throws RemoteException {
    try {
      List<Message> messages = requireMailbox().get(mailbox, tag);
      return messages.isEmpty() ? null : messages.get(0);
    } catch (SQLException | MessageException e) {
      throw new RemoteException("get failed", e);
    }
  }

  private Mailbox requireMailbox() throws RemoteException {
    try {
      if (!this.mailboxReady.await(5, TimeUnit.SECONDS)) {
        throw new RemoteException("server not ready");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new RemoteException("interrupted while waiting for the mailbox", e);
    }

    Mailbox ready = this.mailbox;
    if (ready == null) throw new RemoteException("server not ready");
    return ready;
  }

}
