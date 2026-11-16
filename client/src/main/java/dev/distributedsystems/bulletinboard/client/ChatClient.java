package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.IChatClient;
import dev.distributedsystems.bulletinboard.api.IChatService;

import java.io.IOException;
import java.net.UnknownHostException;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.ArrayList;
import java.util.List;

public class ChatClient extends UnicastRemoteObject implements IChatClient {
    private final String host;
    private final int port;
    private IChatService chatService;
    private String username;
    private final List<String> groups;
    private java.util.function.Consumer<String> messageHandler = System.out::println;
    boolean hasQuit;

    public ChatClient(String host, int port) throws RemoteException, NotBoundException, UnknownHostException, IOException {
        super();
        this.host = host;
        this.port = port;
        this.groups = new ArrayList<String>();
    }

    public IChatService connect(String username) throws RemoteException, NotBoundException {
        this.username = username;
        Registry registry = LocateRegistry.getRegistry(this.host, this.port);
        return this.chatService = (IChatService) registry.lookup("ChatService");
    }

    public void chat(String chatInput) throws IOException {
        chatInput = chatInput.trim();
        if (chatInput.isEmpty()) return;

        String command = chatInput.split(" ", 2)[0];
        switch (command) {
            case "/h":
            case "/help":   printHelp(); break;
            case "/create": createGroup(chatInput); break;
            case "/join":   joinGroup(chatInput); break;
            case "/group":  sendGroup(chatInput); break;
            case "/quit":   quit(); break;
            default:        broadcast(chatInput); break;
        }
    }

    private void broadcast(String chatInput) throws RemoteException {
        //String message = removePrefix(chatInput, "/bc");
        this.chatService.broadcast(this.username, chatInput);
    }

    private void quit() throws RemoteException {
        if (this.chatService.quit(this)) {
            messageHandler.accept("Successfully quited, BYE!");
            hasQuit = true;
        }
    }

    private void sendGroup(String chatInput) throws RemoteException {
        chatInput.trim();
        String[] structure = removePrefix(chatInput, "/group").split(" ", 2);
        String groupname = structure[0];
        String message = structure[1];
        this.chatService.sendGroupMessage(this.username, groupname, message);
    }

    private void joinGroup(String chatInput) throws RemoteException {
        messageHandler.accept("Joining group...");
        String groupname = removePrefix(chatInput, "/join");
        boolean success = this.chatService.joinGroup(groupname, this);
        if (success) {
            this.groups.add(groupname);
            messageHandler.accept("Successfully joined: " + groupname);
        }
    }

    private void createGroup(String chatInput) throws RemoteException {
        messageHandler.accept("Creating new group...");
        String name = removePrefix(chatInput, "/create");
        boolean success = this.chatService.createGroup(name);
        if (success) {
            messageHandler.accept("Group successfully created");
        }
        success = this.chatService.joinGroup(name, this);
        if (success) {
            messageHandler.accept("Successfully joined the group");
            this.groups.add(name);
        }
    }

    private void printHelp() {
        String message = """
            ==================== HELP ====================
            /bc <bericht>        -> Stuur een bericht naar iedereen (broadcast)
            /create <groep>      -> Maak een nieuwe groep aan en word meteen lid
            /join <groep>        -> Word lid van een bestaande groep
            /group <gr> <bericht>-> Stuur een privebericht naar een specifieke groep
            /quit                -> Verlaat de chat en sluit af
            /h of /help          -> Toon dit overzicht van commando's
            ==============================================""";
        messageHandler.accept(message);
    }

    //TODO: Check dat als bvb /create ook effectief een arg wordt gegeven
    // Anders kan het zijn dat met de +1 er een out-of-bounds is.
    public String removePrefix(String input, String prefix) {
        String res;
        if (input.isEmpty() || prefix.isEmpty()) {
            res = "";
        } else {
            res = input.substring(prefix.length() + 1);
        }
        return res;
    }

    //Message Handler nodig voor de UI up te daten.
    public void setMessageHandler(java.util.function.Consumer<String> handler){
        this.messageHandler = handler;
    }

    public void receiveMessage(String message) throws RemoteException {
        messageHandler.accept(message);
    }

    public String getUsername() throws RemoteException {
        return this.username;
    }

    public List<String> getGroups() throws RemoteException {
      return this.groups;
    }
}
