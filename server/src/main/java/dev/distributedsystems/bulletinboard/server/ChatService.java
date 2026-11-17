package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.IChatClient;
import dev.distributedsystems.bulletinboard.api.IChatGroup;
import dev.distributedsystems.bulletinboard.api.IChatService;
import dev.distributedsystems.bulletinboard.api.MessageType;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.Map;
import java.util.List;

/**
 * ChatService
 */
public class ChatService extends UnicastRemoteObject implements IChatService {
  private final List<IChatClient> activeClients;
  private final Map<String, IChatGroup> activeGroups;

  public ChatService(List<IChatClient> activeClients, Map<String, IChatGroup> activeGroups) throws RemoteException {
    this.activeClients = activeClients;
    this.activeGroups = activeGroups;
  }

  public boolean register(IChatClient client) throws RemoteException {
    boolean isRegistered = false;
    if (isUsernameUnique(client.getUsername())) {
      isRegistered = this.activeClients.add(client);
      System.out.println(client.getUsername() + " has joined the chat.");
    }
    return isRegistered;
  }

  public boolean quit(IChatClient client) throws RemoteException {
    boolean hasQuit = false;
    boolean hasQuitGroups;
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
    System.out.println(client.getUsername() + " has left the chat.");
    return hasQuit && hasQuitGroups;
  }

  public void broadcast(String sender, String message) throws RemoteException {
    String build = buildMessage(MessageType.BROADCAST, sender, message);
    for (IChatClient ic: this.activeClients) {
      ic.receiveMessage(build);
    }
  }
  
  public boolean sendPrivateMessage(String sender, String receiver, String message) throws RemoteException {
    boolean isSent = false;
    String build = buildMessage(MessageType.PRIVATE, sender, message);
    IChatClient IReceiver = getChatClient(receiver);
    if (IReceiver != null) {
      IReceiver.receiveMessage(build);
      isSent = true;
    }
    return isSent;
  }

  public boolean sendGroupMessage(String sender, String group, String message) throws RemoteException {
    boolean isSent = false;
    String build = buildMessage(MessageType.GROUP, sender, group, message);
    IChatGroup IGroup = getChatGroup(group);
    if (IGroup != null) {
      IGroup.receiveMessage(build);
      isSent = true;
    }

    return isSent;
  }

  public boolean createGroup(String name) throws RemoteException {
    boolean isCreated = false;
    if (!this.activeGroups.containsKey(name)) {
      this.activeGroups.put(name, new ChatGroup(name));
      isCreated = true;
    }
    return isCreated;
  }

  public boolean joinGroup(String name, IChatClient client) throws RemoteException {
    boolean hasJoined = false;
    IChatGroup IGroup = getChatGroup(name);
    if (IGroup != null) {
      if (!IGroup.containsUser(client.getUsername())) {
        IGroup.joinGroup(client);
        hasJoined = true;
      }
    }
    return hasJoined;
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
      case MessageType.BROADCAST:
        typePrefix = "BROADCAST";
        break;

      case MessageType.PRIVATE:
        typePrefix = "PRIVATE";
        break;

      case MessageType.GROUP:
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
