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
import java.util.Scanner;

public class ChatClient extends UnicastRemoteObject implements IChatClient {
    private final String host;
    private final int port;
    private IChatService chatService;
    private String username;
    private Scanner scanner;
    private List<String> groups;
    boolean hasQuit;

    public ChatClient(String host, int port) throws RemoteException, NotBoundException, UnknownHostException, IOException {
        super();
        this.host = host;
        this.port = port;
        this.scanner = new Scanner(System.in);
        this.groups = new ArrayList<String>();
    }

    public void connect() throws RemoteException, NotBoundException {
        Registry registry = LocateRegistry.getRegistry(this.host, this.port);
        this.chatService = (IChatService) registry.lookup("ChatService");
    }

    public void chat() throws RemoteException, IOException, NotBoundException {
        connect();
        String input = askUsername();
        boolean isRegistered = this.chatService.register(this);
        while (!isRegistered) {
            System.out.println("Username already exists, pls provide a new username.");
            String newInput = askUsername();
            isRegistered = this.chatService.register(this);
        }
        hasQuit = false;
        this.chatService.broadcast(this.username, "entered the chatroom");
        System.out.println("Welcome to the chatroom");

        while (!hasQuit && this.scanner.hasNextLine()) {
            String chatInput = this.scanner.nextLine().trim();
            if (chatInput.isEmpty()) {
                continue;
            }

            // Splits op de eerste spatie om het commando te scheiden van eventuele argumenten
            String command = chatInput.split(" ", 2)[0];
            switch(command){
                case "/h":
                case "/help":
                    printHelp();
                    break;
                case "/create":
                    createGroup(chatInput);
                    break;
                case "/join":
                    joinGroup(chatInput);
                    break;
                case "/group":
                    sendGroup(chatInput);
                    break;
                case "/quit":
                    quit();
                    break;
                default:
                    broadcast(chatInput);
                    break;
            }
        }
        UnicastRemoteObject.unexportObject(this, true);
    }

    private void broadcast(String chatInput) throws RemoteException {
        //String message = removePrefix(chatInput, "/bc");
        this.chatService.broadcast(this.username, chatInput);
    }

    private void quit() throws RemoteException {
        if (this.chatService.quit(this)) {
            System.out.println("Successfully quited, BYE!");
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
        System.out.println("Joining group...");
        String groupname = removePrefix(chatInput, "/join");
        boolean success = this.chatService.joinGroup(groupname, this);
        if (success) {
            this.groups.add(groupname);
            System.out.println("Successfully joined: " + groupname);
        }
    }

    private void createGroup(String chatInput) throws RemoteException {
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
    }

    private void printHelp() {
        System.out.println("==================== HELP ====================");
        System.out.println("/bc <bericht>        -> Stuur een bericht naar iedereen (broadcast)");
        System.out.println("/create <groep>      -> Maak een nieuwe groep aan en word meteen lid");
        System.out.println("/join <groep>        -> Word lid van een bestaande groep");
        System.out.println("/group <gr> <bericht>-> Stuur een privebericht naar een specifieke groep");
        System.out.println("/quit                -> Verlaat de chat en sluit af");
        System.out.println("/h of /help          -> Toon dit overzicht van commando's");
        System.out.println("==============================================");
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
