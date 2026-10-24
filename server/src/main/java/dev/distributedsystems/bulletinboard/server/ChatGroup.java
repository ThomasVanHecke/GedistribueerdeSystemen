package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.IChatClient;
import dev.distributedsystems.bulletinboard.api.IChatGroup;

import java.rmi.RemoteException;
import java.util.ArrayList;
import java.util.List;

/**
 * ChatGroup
 */
public class ChatGroup implements IChatGroup{
  private String name;
  private List<IChatClient> activeClients;

  public ChatGroup(String name) throws RemoteException {
    this.name = name;
    this.activeClients = new ArrayList<IChatClient>();
  }

  public void receiveMessage(String message) throws RemoteException {
    for (IChatClient ic: activeClients) {
      ic.receiveMessage(message);
    }
  }

  public boolean containsUser(String username) throws RemoteException {
    boolean isFound = false;
    int idx = 0;
    while (!isFound && idx < this.activeClients.size()) {
      if (username.equals(this.activeClients.get(idx).getUsername())) {
        isFound = true;
      }
      idx++;
    }
    return isFound;
  }

  public boolean joinGroup(IChatClient client) throws RemoteException {
    boolean hasJoined = false;
    if (!this.activeClients.contains(client)) {
      this.activeClients.add(client);
      hasJoined = true;
    }
    return hasJoined;
  }

  public boolean leaveGroup(IChatClient client) throws RemoteException {
    boolean hasLeaved = false;
    if (this.activeClients.contains(client)) {
      hasLeaved = this.activeClients.remove(client);
    }
    return hasLeaved;
  }

  public String getGroupname() {
    return this.name;
  }

}
