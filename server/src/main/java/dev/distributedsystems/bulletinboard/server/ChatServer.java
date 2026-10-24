package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.IChatClient;
import dev.distributedsystems.bulletinboard.api.IChatGroup;

import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ChatServer extends Thread {
  private int port;
  private List<IChatClient> activeClients ;
  private Map<String, IChatGroup> activeGroups;

  public ChatServer(int port) {
    this.port = port;
    this.activeClients = new ArrayList<IChatClient>();
    this.activeGroups = new HashMap<String, IChatGroup>();
  }
  
  @Override
  public void run() {
    try {
      Registry registry = LocateRegistry.createRegistry(this.port);
      registry.bind("ChatService", new ChatService(this.activeClients, this.activeGroups));
      System.out.println("ChatServer running on port " + this.port);
    } catch (Exception e) {
      e.printStackTrace();
    }

  }
}
