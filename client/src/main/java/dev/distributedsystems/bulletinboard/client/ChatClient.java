
package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.IChatClient;
import dev.distributedsystems.bulletinboard.api.IChatService;

import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Scanner;
import java.util.function.Consumer;

public class ChatClient extends UnicastRemoteObject implements IChatClient {

    private final String host;
    private final int port;

    private IChatService chatService;
    private String username;

    private final List<String> groups;
    private Consumer<String> messageHandler = System.out::println;

    private volatile boolean hasQuit = false;

    public ChatClient(String host, int port) throws RemoteException {
        super();
        this.host = host;
        this.port = port;
        this.groups = new ArrayList<>();
    }

    // ---------------- CONNECTION ----------------

    public IChatService connect(String username)
            throws RemoteException, NotBoundException {

        this.username = username;

        Registry registry = LocateRegistry.getRegistry(host, port);

        this.chatService =
                (IChatService) registry.lookup("ChatService");

        return chatService;
    }

    //chat func voor zowel de terminal als de GUI
    public void chat(String chatInput) throws RemoteException {
        if (chatInput == null || chatInput.isBlank() || hasQuit) {
            return;
        }

        String input = chatInput.trim();
        String[] parts = input.split("\\s+", 2);

        String command = parts[0];
        String arguments = parts.length > 1 ? parts[1].trim() : "";

        switch (command) {
            case "/h":
            case"/help":    printHelp(); break;
            case "/create": createGroup(arguments); break;
            case "/join":   joinGroup(arguments); break;
            case "/group":  sendGroup(arguments); break;
            case "/quit":   quit(); break;
            default:
                if (command.startsWith("/")) {
                    messageHandler.accept(
                            "Unknown command. Type /help for help."
                    );
                } else {
                    broadcast(input);
                }
                break;
        }
    }

    // Wordt aangeroepen nadat de gebruiker geregistreerd is.
    public void chatTerminal(Scanner scanner) throws RemoteException {

        Objects.requireNonNull(scanner);

        try {
            messageHandler.accept("Welcome to the chatroom!");
            chatService.broadcast(username, "entered the chatroom");
            while (!hasQuit && scanner.hasNextLine()) {
                String input = scanner.nextLine();
                chat(input);
            }
        } finally {
            try {
                // Automatisch afmelden wanneer de terminalinput stopt.
                if (!hasQuit && chatService != null) {
                    chatService.quit(this);
                    hasQuit = true;
                }
            } finally {
                UnicastRemoteObject.unexportObject(this, true);
            }
        }
    }

    private void broadcast(String message) throws RemoteException {
        chatService.broadcast(username, message);
    }

    private void createGroup(String name) throws RemoteException {
        if (name.isBlank()) {
            messageHandler.accept("Usage: /create <group>");
            return;
        }
        messageHandler.accept("Creating new group...");
        boolean success = chatService.createGroup(name);
        if (!success) {
            messageHandler.accept("Could not create group: " + name);
            return;
        }
        messageHandler.accept("Group successfully created.");
        boolean joined = chatService.joinGroup(name, this);
        if (joined) {
            if (!groups.contains(name)) {
                groups.add(name);
            }

            messageHandler.accept("Successfully joined group: " + name);
        } else {
            messageHandler.accept("Could not join group: " + name);
        }
    }

    private void joinGroup(String name) throws RemoteException {
        if (name.isBlank()) {
            messageHandler.accept("Usage: /join <group>");
            return;
        }
        messageHandler.accept("Joining group...");
        boolean success = chatService.joinGroup(name, this);
        if (success) {
            if (!groups.contains(name)) {
                groups.add(name);
            }
            messageHandler.accept("Successfully joined: " + name);
        } else {
            messageHandler.accept("Could not join group: " + name);
        }
    }

    private void sendGroup(String arguments) throws RemoteException {
        String[] parts = arguments.split("\\s+", 2);
        if (parts.length < 2 || parts[1].isBlank()) {
            messageHandler.accept("Usage: /group <group> <message>");
            return;
        }
        String groupname = parts[0];
        String message = parts[1];
        chatService.sendGroupMessage(username, groupname, message);
    }

    private void quit() throws RemoteException {
        if (chatService.quit(this)) {
            messageHandler.accept("Successfully quit. BYE!");
            hasQuit = true;
        }
    }

    private void printHelp() {
        String message = """
                ==================== HELP ====================
                /create <groep>       -> Maak een groep en word lid
                /join <groep>         -> Word lid van een bestaande groep
                /group <gr> <bericht> -> Stuur een bericht naar een groep
                /quit                 -> Verlaat de chat
                /h of /help           -> Toon deze help
                ==============================================
                """;

        messageHandler.accept(message);
    }

    public void setMessageHandler(Consumer<String> handler) {
        this.messageHandler = Objects.requireNonNull(handler);
    }

    @Override
    public void receiveMessage(String message) throws RemoteException {
        messageHandler.accept(message);
    }

    @Override
    public String getUsername() throws RemoteException {
        return username;
    }

    @Override
    public List<String> getGroups() throws RemoteException {
        return new ArrayList<>(groups);
    }
}
