package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.Env;
import dev.distributedsystems.bulletinboard.api.IChatService;
import dev.distributedsystems.bulletinboard.api.IZookeeper;
import dev.distributedsystems.bulletinboard.api.Message;

import java.io.IOException;
import java.net.UnknownHostException;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Minimal chat client: discovers server stubs through ZooKeeper, routes a
 * mailbox index to the owning server, stores a message and reads it back.
 */
public class ChatClient {

  private final IZookeeper zooKeeper;
  private final List<IChatService> servers = new CopyOnWriteArrayList<>();
  private final ScheduledExecutorService discovery;
  private final Random random = new Random();
  private final int interval;

  public ChatClient(String host, int port) throws Exception {
    this.zooKeeper = connect(host, port);
    this.interval = Env.getInt("MAILBOX_INTERVAL", 100);
    this.discovery = Executors.newSingleThreadScheduledExecutor(r -> {
      Thread thread = new Thread(r, "zookeeper-discovery");
      thread.setDaemon(true);
      return thread;
    });
  }

  public void startDiscovery() {
    long period = Env.getInt("DISCOVERY_INTERVAL_MS", 30_000);
    discovery.scheduleAtFixedRate(this::refreshServers, 0, period, TimeUnit.MILLISECONDS);
  }

    public void chat() throws RemoteException, IOException {
        String input = askUsername();
        boolean isRegistered = this.chatService.register(this);
        while (!isRegistered) {
            System.out.println("Username already exists, pls provide a new username.");
            String newInput = askUsername();
            isRegistered = this.chatService.register(this);
        }
        System.out.println("Welcome to the chatroom");
        this.chatService.broadcast(this.username, "entered the chatroom");
        boolean hasQuit = false;
        while (!hasQuit && this.scanner.hasNextLine()) {
            String chatInput = this.scanner.nextLine();
            if (chatInput.startsWith("/bc")) {
                String message = removePrefix(chatInput, "/bc");
                this.chatService.broadcast(this.username, message);
            } 
            else if (chatInput.startsWith("/h")) {
                System.out.println("/bc -> broadcast");
            } else if (chatInput.startsWith("/create")) {
                System.out.println("Creating new group...");
                String name = removePrefix(chatInput, "/create");
                boolean success = this.chatService.createGroup(name);
                if (success) {
                    System.out.println("Group successfully created");
                }
                success = this.chatService.joinGroup(name, this);
                if (success) {
                    System.out.println("Successfully joined the group");
                    this.groups.add(name);
                }
            } else if (chatInput.startsWith("/join")) {
                System.out.println("Joining group...");
                String groupname = removePrefix(chatInput, "/join");
                boolean success = this.chatService.joinGroup(groupname, this);
                if (success) {
                  this.groups.add(groupname);
                  System.out.println("Successfully joined: " + groupname);
                }
            } else if (chatInput.startsWith("/group")) {
                chatInput.trim();
                String[] structure = removePrefix(chatInput, "/group").split(" ", 2);
                String groupname = structure[0];
                String message = structure[1];
                this.chatService.sendGroupMessage(this.username, groupname, message);
            } else if (chatInput.startsWith("/quit")) {
              if (this.chatService.quit(this)) {
                System.out.println("Successfully quited, BYE!");
                hasQuit = true;
              }
            }
            else {
                System.out.println("Command not found, try /h for help");
            }
        }
        UnicastRemoteObject.unexportObject(this, true);
    }

    public String removePrefix(String input, String prefix) {
        String res;
        if (input.isEmpty() || prefix.isEmpty()) {
            res = "";
        } else {
            res = input.substring(prefix.length() + 1);
        }
        return res;
    }

    private String askUsername() {
        System.out.print("Username: ");
        // Once System.in closed, cannot be reopended => NoSuchElementException
        this.scanner = new Scanner(System.in);
        this.username = scanner.nextLine();
        return this.username;
    }

    public void receiveMessage(String message) throws RemoteException {
        System.out.println(message);
    }

    public String getUsername() throws RemoteException {
        return this.username;
    }

    public List<String> getGroups() throws RemoteException {
      return this.groups;
    }
}
