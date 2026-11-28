package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.DataSourceException;
import dev.distributedsystems.bulletinboard.api.DoubleHashedLocation;
import dev.distributedsystems.bulletinboard.api.EncryptedPayload;
import dev.distributedsystems.bulletinboard.api.EncryptionCodec;
import dev.distributedsystems.bulletinboard.api.Env;
import dev.distributedsystems.bulletinboard.api.IChatService;
import dev.distributedsystems.bulletinboard.api.IMembership;
import dev.distributedsystems.bulletinboard.api.Location;
import dev.distributedsystems.bulletinboard.api.LocationEmptyException;
import dev.distributedsystems.bulletinboard.api.Message;
import dev.distributedsystems.bulletinboard.api.ServerInfo;
import dev.distributedsystems.bulletinboard.api.SingleHashedLocation;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.*;
import javax.crypto.NoSuchPaddingException;

/**
 * Chat client. It bootstraps a membership stub from configured seeds, asks the
 * membership endpoint for one random server, and sends all operations to that
 * one server. The server performs any ring-based forwarding internally.
 */
public class ChatClient {

    private record Connection(IMembership membership, ServerInfo server, IChatService chatService) {}

    private final List<InetSocketAddress> seeds;
    private final SecureRandom random = new SecureRandom();
    private volatile Connection connection;
    private final EncryptionCodec<Message> codec = Env.getCodec();
    private volatile Location writeSeed;
    private volatile Location readSeed;

    public ChatClient() throws Exception {
        this.seeds = parseSeeds();
        connect();
    }

    public void connect() throws Exception {
        long deadline = System.currentTimeMillis() + Env.getInt("CONNECT_TIMEOUT_MS", 30_000);
        Exception lastFailure = null;

        while (true) {
            try {
                this.connection = resolveConnection(bootstrapMembershipFromSeeds());
                return;
            } catch (Exception e) {
                lastFailure = e;
                if (System.currentTimeMillis() >= deadline) {
                    throw lastFailure;
                }
                Thread.sleep(500);
            }
        }
    }

    public void reconnect() throws Exception {
        this.connection = resolveConnection(bootstrapMembershipFromSeeds());
    }

    /**
     * Renews the current connection through the current membership stub. It
     * retries three times with one second between attempts. If all attempts
     * fail, it falls back to the configured seeds.
     */
    public void renewConnection() throws Exception {
        Connection current = this.connection;
        if (current == null) {
            connect();
            return;
        }

        Exception lastFailure = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                ServerInfo server = current.membership().getServer();
                if (server.id().equals(current.server().id())) {
                    throw new RemoteException("membership selected the current server again");
                }

                IChatService chatService = lookupChatService(server);
                this.connection = new Connection(current.membership(), server, chatService);
                System.out.println("[client] renewed connection to " + server.id() + " at " + server.host() + ":"
                        + server.registryPort());
                return;
            } catch (Exception e) {
                lastFailure = e;
                Thread.sleep(1000);
            }
        }

        try {
            reconnect();
        } catch (Exception e) {
            throw new IllegalStateException("could not renew or reconnect", lastFailure != null ? lastFailure : e);
        }
    }

    public void put(DoubleHashedLocation location, EncryptedPayload payload)
            throws RemoteException, DataSourceException {
        try {
            this.connection.chatService().put(location, payload);
        } catch (RemoteException firstFailure) {
            renewAfterFailure(firstFailure);
            this.connection.chatService().put(location, payload);
        }
    }

    public EncryptedPayload get(SingleHashedLocation location)
            throws RemoteException, LocationEmptyException, DataSourceException {
        try {
            return this.connection.chatService().get(location);
        } catch (RemoteException firstFailure) {
            renewAfterFailure(firstFailure);
            return this.connection.chatService().get(location);
        }
    }

    public boolean verify()
            throws InterruptedException, NoSuchPaddingException, NoSuchAlgorithmException, InvalidKeyException {
        return testServer();
    }

    public void auto()
            throws InterruptedException, NoSuchPaddingException, NoSuchAlgorithmException, InvalidKeyException {
        long intervalMs = Env.getInt("AUTO_INTERVAL_MS", 5_000);
        while (true) {
            testServer();
            Thread.sleep(intervalMs);
        }
    }

    public void manual() {
        String role = Env.get("CLIENT_ROLE", "A");
        startChat(role, initialLocation());
        startChatPoller();

        Scanner scanner = new Scanner(System.in);
        while (true) {
            System.out.print("je bericht > ");
            String chatInput = scanner.nextLine().trim();

            String[] parts = chatInput.split(" ", 2);
            String command = parts[0];
            String message = (parts.length > 1) ? parts[1] : "";
            switch (command) {
                case "/bye" -> System.exit(0);
                case "/send" -> sendChatMessage(message);
                case "/receive" -> pollChat();
                case "/location" -> {
                    Location chosen = parseLocation(message);
                    if (chosen != null) startChat(role, chosen);
                }
                default -> {
                    System.out.println("fail");
                }
            }
        }
    }

    /**
     * Starts a chat at the given initial location. Role A writes on the chain
     * derived from the location tag "A" and follows the chain derived from
     * tag "B"; role B does the opposite. Every message embeds the sender's
     * next write location, so the follower always knows where the next
     * message will appear.
     */
    public void startChat(String role, Location base) {
        this.writeSeed = chainStart(base, role);
        this.readSeed = chainStart(base, otherRole(role));
        System.out.println("[chat] role=" + role + " writeSeed=" + writeSeed.toHex() + " readSeed=" + readSeed.toHex());
    }

    private static String otherRole(String role) {
        return "A".equalsIgnoreCase(role) ? "B" : "A";
    }

    private static Location chainStart(Location base, String role) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(role.getBytes(StandardCharsets.UTF_8));
            return new Location(digest.digest(base.seed()));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private Location initialLocation() {
        String configured = Env.get("LOCATION", "");
        if (!configured.isBlank()) {
            try {
                return Location.fromHex(configured);
            } catch (IllegalArgumentException e) {
                System.out.println("[chat] invalid LOCATION (expected 64 hex chars), generating a random one");
            }
        }

        Location base = Location.random(random);
        System.out.println("[chat] no LOCATION configured; generated LOCATION=" + base.toHex()
                + " (set LOCATION to this value in every client to join the same chat)");
        return base;
    }

    private Location parseLocation(String hex) {
        try {
            return Location.fromHex(hex);
        } catch (IllegalArgumentException e) {
            System.out.println("[chat] invalid location (expected 64 hex chars): " + hex);
            return null;
        }
    }

    public void sendChatMessage(String text) {
        try {
            Location next = Location.random(random);
            Message send = Message.fromString(text, next);
            put(writeSeed.toDoubleHashedLocation(), codec.encrypt(send));
            writeSeed = next;
            System.out.println("[chat] sent: " + text);
        } catch (Exception e) {
            System.out.println("[chat] send failed: " + e);
        }
    }

    /**
     * Polls the peer's chain once. Returns true when a new message was read.
     */
    public boolean pollChat() {
        Location current = readSeed;
        try {
            EncryptedPayload receivedPayload = get(current.toSingleHashedLocation());
            Message received = codec.decrypt(receivedPayload);
            readSeed = received.getNextLocation();
            System.out.println("[chat] peer: " + received.getMessage());
            return true;
        } catch (LocationEmptyException e) {
            return false;
        } catch (Exception e) {
            System.out.println("[chat] receive failed: " + e);
            return false;
        }
    }

    public void startChatPoller() {
        long intervalMs = Env.getInt("POLL_INTERVAL_MS", 1_000);
        Thread poller = new Thread(
                () -> {
                    while (true) {
                        pollChat();
                        try {
                            Thread.sleep(intervalMs);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                },
                "chat-poller");
        poller.setDaemon(true);
        poller.start();
    }

    private void renewAfterFailure(RemoteException firstFailure) throws RemoteException {
        try {
            renewConnection();
        } catch (Exception renewalFailure) {
            renewalFailure.addSuppressed(firstFailure);
            throw new RemoteException("renew connection failed", renewalFailure);
        }
    }

    private Connection resolveConnection(IMembership membership) throws Exception {
        ServerInfo server = membership.getServer();
        IChatService chatService = lookupChatService(server);
        System.out.println(
                "[client] connected to " + server.id() + " at " + server.host() + ":" + server.registryPort());
        return new Connection(membership, server, chatService);
    }

    private IMembership bootstrapMembershipFromSeeds() throws Exception {
        List<InetSocketAddress> shuffled = new ArrayList<>(this.seeds);
        Collections.shuffle(shuffled, this.random);

        Exception lastFailure = null;
        for (InetSocketAddress seed : shuffled) {
            try {
                Registry registry = LocateRegistry.getRegistry(seed.getHostString(), seed.getPort());
                return (IMembership) registry.lookup("membership");
            } catch (Exception e) {
                lastFailure = e;
            }
        }

        throw new IllegalStateException("no reachable membership seed", lastFailure);
    }

    private static IChatService lookupChatService(ServerInfo server) throws Exception {
        Registry registry = LocateRegistry.getRegistry(server.host(), server.registryPort());
        return (IChatService) registry.lookup("chatservice");
    }

    private static List<InetSocketAddress> parseSeeds() {
        int defaultPort = Env.getInt("SERVER_PORT", 1099);
        String configured = Env.get("CLIENT_SEEDS", "");
        List<InetSocketAddress> result = new ArrayList<>();

        if (configured.isBlank()) {
            result.add(new InetSocketAddress(Env.get("SERVER_HOST", "127.0.0.1"), defaultPort));
            return result;
        }

        for (String raw : configured.split(",")) {
            String entry = raw.trim();
            if (entry.isEmpty()) continue;

            String host = entry;
            int port = defaultPort;
            int separator = entry.lastIndexOf(':');
            if (separator > 0) {
                host = entry.substring(0, separator).trim();
                String portText = entry.substring(separator + 1).trim();
                try {
                    port = Integer.parseInt(portText);
                } catch (NumberFormatException e) {
                    System.out.println("[client] ignoring malformed seed '" + entry + "'");
                    continue;
                }
            }

            if (host.startsWith("[") && host.endsWith("]")) {
                host = host.substring(1, host.length() - 1);
            }
            if (host.isEmpty() || port < 1 || port > 65535) {
                System.out.println("[client] ignoring malformed seed '" + entry + "'");
                continue;
            }

            result.add(new InetSocketAddress(host, port));
        }

        if (result.isEmpty()) {
            result.add(new InetSocketAddress(Env.get("SERVER_HOST", "127.0.0.1"), defaultPort));
        }
        return result;
    }

    private boolean testServer() {
        String token = "token-" + UUID.randomUUID();

        try {
            //            KeyGenerator keyGen = KeyGenerator.getInstance("AES");
            //            keyGen.init(256);
            //            SecretKey aesKey = keyGen.generateKey();
            //
            //            EncryptionCodec<Message> codec = Message.getCodec(aesKey, random);
            Location prevLoc = Location.random(random);
            Location nextLoc = Location.random(random);
            Message send = Message.fromString(token, nextLoc);

            put(prevLoc.toDoubleHashedLocation(), codec.encrypt(send));

            EncryptedPayload receivedPayload = get(prevLoc.toSingleHashedLocation());
            Message received = codec.decrypt(receivedPayload);

            String status = received.equals(send) ? "OK" : "FAIL";
            System.out.println("CHAT " + status
                    + " server=" + this.connection.server().id()
                    + " index=" + prevLoc.toDoubleHashedLocation().asUnsigned()
                    + " value=" + received.getMessage());
            return received.equals(send);
        } catch (Exception e) {
            System.out.println("CHAT FAIL server="
                    + (this.connection == null
                            ? "none"
                            : this.connection.server().id())
                    + " error=" + e);
            return false;
        }
    }
}
