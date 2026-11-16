package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.IChatClient;
import dev.distributedsystems.bulletinboard.api.IChatGroup;
import dev.distributedsystems.bulletinboard.api.IChatService;
import dev.distributedsystems.bulletinboard.api.Mailbox;
import dev.distributedsystems.bulletinboard.api.Message;
import dev.distributedsystems.bulletinboard.api.MessageException;
import dev.distributedsystems.bulletinboard.api.MessageType;

import java.rmi.RemoteException;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * ChatService
 */
public class ChatService implements IChatService {

  private final List<IChatClient> activeClients;
  private final Map<String, IChatGroup> activeGroups;

  private final CountDownLatch mailboxReady = new CountDownLatch(1);
  private volatile Mailbox mailbox;

  public ChatService(List<IChatClient> activeClients, Map<String, IChatGroup> activeGroups) {
    this.activeClients = activeClients;
    this.activeGroups = activeGroups;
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

  @Override
  public boolean register(IChatClient client) throws RemoteException {
    boolean isRegistered = false;
    if (isUsernameUnique(client.getUsername())) {
      isRegistered = this.activeClients.add(client);
    }
    return isRegistered;
  }

  @Override
  public boolean quit(IChatClient client) throws RemoteException {
    boolean hasQuit = false;
    boolean hasQuitGroups = false;
    if (this.activeClients.contains(client)) {
      hasQuit = this.activeClients.remove(client);
    }
    List<String> groups = client.getGroups();
    for (String group : groups) {
      IChatGroup chatGroup = this.activeGroups.get(group);
      if (chatGroup.containsUser(client.getUsername())) {
        chatGroup.leaveGroup(client);
      }
    }
    hasQuitGroups = true;
    return hasQuit && hasQuitGroups;
  }

  @Override
  public void broadcast(String sender, String message) throws RemoteException {
    String build = buildMessage(MessageType.BROADCAST, sender, message);
    for (IChatClient ic : this.activeClients) {
      ic.receiveMessage(build);
    }
  }

  @Override
  public boolean sendPrivateMessage(String sender, String receiver, String message)
      throws RemoteException {
    boolean isSent = false;
    String build = buildMessage(MessageType.PRIVATE, sender, message);
    IChatClient iReceiver = getChatClient(receiver);
    if (iReceiver != null) {
      iReceiver.receiveMessage(build);
      isSent = true;
    }
    return isSent;
  }

  @Override
  public boolean sendGroupMessage(String sender, String group, String message)
      throws RemoteException {
    boolean isSent = false;
    String build = buildMessage(MessageType.GROUP, sender, group, message);
    IChatGroup iGroup = getChatGroup(group);
    if (iGroup != null) {
      iGroup.receiveMessage(build);
      isSent = true;
    }

    return isSent;
  }

  @Override
  public boolean createGroup(String name) throws RemoteException {
    boolean isCreated = false;
    if (!this.activeGroups.containsKey(name)) {
      this.activeGroups.put(name, new ChatGroup(name));
      isCreated = true;
    }
    return isCreated;
  }

  @Override
  public boolean joinGroup(String name, IChatClient client) throws RemoteException {
    boolean hasJoined = false;
    IChatGroup iGroup = getChatGroup(name);
    if (iGroup != null) {
      if (!iGroup.containsUser(client.getUsername())) {
        iGroup.joinGroup(client);
        hasJoined = true;
      }
    }
    return hasJoined;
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

  private boolean isUsernameUnique(String username) throws RemoteException {
    boolean isUnique = true;
    int idx = 0;
    while (isUnique && idx < this.activeClients.size()) {
      if (username.equals(this.activeClients.get(idx).getUsername())) {
        isUnique = false;
      }
      idx++;
    }
    return isUnique;
  }

  private String buildMessage(MessageType type, String sender, String message) {
    String typePrefix = getTypePrefix(type);
    return "[" + typePrefix + "]" + " " + "[" + sender + "]" + " " + message;
  }

  private String buildMessage(MessageType type, String sender, String group, String message) {
    String typePrefix = getTypePrefix(type);
    return "[" + typePrefix + ": " + group + "]" + " " + "[" + sender + "]" + " " + message;
  }

  private String getTypePrefix(MessageType type) {
    String typePrefix;
    switch (type) {
      case BROADCAST:
        typePrefix = "BROADCAST";
        break;

      case PRIVATE:
        typePrefix = "PRIVATE";
        break;

      case GROUP:
        typePrefix = "GROUP";
        break;

      default:
        typePrefix = "UNKNOWN";
        break;
    }
    return typePrefix;
  }

  private IChatClient getChatClient(String username) throws RemoteException {
    boolean isFound = false;
    IChatClient client = null;
    int idx = 0;
    while (!isFound && idx < this.activeClients.size()) {
      IChatClient c = this.activeClients.get(idx);
      if (username.equals(c.getUsername())) {
        isFound = true;
        client = c;
      }
      idx++;
    }
    return client;
  }

  private IChatGroup getChatGroup(String group) throws RemoteException {
    return this.activeGroups.get(group);
  }
}
