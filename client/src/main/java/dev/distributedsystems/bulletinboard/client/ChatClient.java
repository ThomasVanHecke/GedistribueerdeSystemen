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
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * Chat client. It bootstraps a membership stub from configured seeds, asks the
 * membership endpoint for one random server, and sends all operations to that
 * one server. The server performs any ring-based forwarding internally.
 *
 * <p>The client chats through contacts. Each contact has its own symmetric key
 * and its own pair of mailbox seeds; the three-way handshake is:</p>
 *
 * <pre>
 *   A (initiator)                 B (responder)
 *   HELLO at A.seed  -----------> poll B.peerSeed
 *                                 ACK at B.seed   -----------> poll A.peerSeed
 *   ACK at A.seed    -----------> poll B.peerSeed
 * </pre>
 *
 * <p>Every message embeds the sender's next write location, so the receiver
 * always knows where the following message will appear.</p>
 */
public class ChatClient {

    private record Connection(IMembership membership, ServerInfo server, IChatService chatService) {}

    //interface specifieke input provider -> GUI en console geven eigen implementatie
    @FunctionalInterface
    public interface InputHandler{
        String requestInput(String prompt) throws Exception;
    }

    @FunctionalInterface
    public interface ContactSetupHandler{
        String requestPeerSeed(
                String contactName,
                String contactKey,
                String ownWriteSeed
        ) throws Exception;
    }

    private static final List<String> WITTY_SENTENCES = List.of(
            "I would agree with you, but then we'd both be wrong.",
            "I'm not lazy, I'm on energy-saving mode.",
            "Why don't scientists trust atoms? Because they make up everything.",
            "I'm reading a book about anti-gravity; it's impossible to put down.",
            "The early bird might get the worm, but the second mouse gets the cheese.",
            "I used to think I was indecisive, but now I'm not so sure.",
            "My password is the last eight digits of pi.",
            "I'm on a seafood diet: I see food and I eat it.",
            "Yesterday I did nothing, and today I'm finishing what I started.",
            "I told my computer I needed a break, and it said no problem.");

    private final List<InetSocketAddress> seeds;
    private final SecureRandom random;
    private final SecureRandom cryptoRandom = new SecureRandom();
    private final BufferedReader in;
    private final Map<String, Contact> contacts = new ConcurrentHashMap<>();
    private final AtomicBoolean pollerStarted = new AtomicBoolean();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "contact-poller");
        thread.setDaemon(true);
        return thread;
    });

    private volatile Consumer<String> messageHandler = System.out::println;

    private volatile Connection connection;

    private volatile InputHandler inputHandler = this::readLine;
    private volatile ContactSetupHandler contactSetupHandler;

    public ChatClient() throws Exception {
        this(true);
    }

    public ChatClient(boolean connectImmediately) throws Exception {
        this.in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        this.random = createLocationRandom();
        this.seeds = parseSeeds();

        if (connectImmediately){
            connect();
        }
    }


    /**
     * The location RNG can be made reproducible per client with
     * {@code CLIENT_<profile>_SECURE_RANDOM_SEED} or the global
     * {@code SECURE_RANDOM_SEED}. AES-GCM IVs deliberately use a separate,
     * OS-seeded RNG so two clients sharing a location seed can never reuse a
     * GCM nonce.
     */
    private static SecureRandom createLocationRandom() {
        String profile = Env.get("CLIENT_PROFILE", "").trim().toUpperCase(Locale.ROOT);
        String configured = profile.isEmpty() ? "" : Env.get("CLIENT_" + profile + "_SECURE_RANDOM_SEED", "");
        if (configured.isBlank()) {
            configured = Env.get("SECURE_RANDOM_SEED", "");
        }
        if (configured.isBlank()) {
            return new SecureRandom();
        }

        byte[] seed = configured.getBytes(StandardCharsets.UTF_8);
        try {
            SecureRandom secureRandom = SecureRandom.getInstance("SHA1PRNG");
            secureRandom.setSeed(seed);
            return secureRandom;
        } catch (NoSuchAlgorithmException e) {
            return new SecureRandom(seed);
        }
    }
    /**
     * The location RNG can be made reproducible per client with
     * {@code CLIENT_<profile>_SECURE_RANDOM_SEED} or the global
     * {@code SECURE_RANDOM_SEED}. AES-GCM IVs deliberately use a separate,
     * OS-seeded RNG so two clients sharing a location seed can never reuse a
     * GCM nonce.
     */
    private static SecureRandom createLocationRandom() {
        String profile = Env.get("CLIENT_PROFILE", "").trim().toUpperCase(Locale.ROOT);
        String configured = profile.isEmpty() ? "" : Env.get("CLIENT_" + profile + "_SECURE_RANDOM_SEED", "");
        if (configured.isBlank()) {
            configured = Env.get("SECURE_RANDOM_SEED", "");
        }
        if (configured.isBlank()) {
            return new SecureRandom();
        }

        byte[] seed = configured.getBytes(StandardCharsets.UTF_8);
        try {
            SecureRandom secureRandom = SecureRandom.getInstance("SHA1PRNG");
            secureRandom.setSeed(seed);
            return secureRandom;
        } catch (NoSuchAlgorithmException e) {
            return new SecureRandom(seed);
        }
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
                // if (server.id().equals(current.server().id())) {
                //     throw new RemoteException("membership selected the current server again");
                // }

                IChatService chatService = lookupChatService(server);
                this.connection = new Connection(current.membership(), server, chatService);
                messageHandler.accept("[client] renewed connection to " + server.id() + " at " + server.host() + ":"
                        + server.registryPort());
                return;
            } catch (Exception e) {
                lastFailure = e;
                if (attempt < 2) Thread.sleep(1000);
            }
        }

        try {
            reconnect();
        } catch (Exception e) {
            throw new IllegalStateException("could not renew or reconnect", lastFailure);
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

    public boolean verify() {
        return testServer();
    }

    public void auto() throws InterruptedException {
        long intervalMs = Env.getInt("AUTO_INTERVAL_MS", 5_000);
        while (true) {
            testServer();
            Thread.sleep(intervalMs);
        }
    }

    public void manual() throws Exception {
        loadPreconfiguredContact();
        startPollerOnce();
        messageHandler.accept("[client] manual mode; type /help for commands");

        while (true) {
            String line;
            try {
                line = readLine("> ");
            } catch (IOException e) {
                messageHandler.accept("[client] input closed");
                return;
            }
            if (line.isBlank()) {
                continue;
            }

            String[] parts = line.split("\\s+", 2);
            String command = parts[0];
            String rest = parts.length > 1 ? parts[1] : "";
            try {
                switch (command) {
                    case "/quit", "/exit" -> {
                        return;
                    }
                    case "/add_contact" -> handleAddContact(rest);
                    case "/send" -> handleSend(rest);
                    case "/contacts" -> printContacts();
                    case "/help" -> printHelp();
                    default -> messageHandler.accept("unknown command: " + command);
                }
            } catch (Exception e) {
                messageHandler.accept("[" + command + "] " + e.getMessage());
            }
        }
    }

    public void simulate() throws Exception {
        loadPreconfiguredContact();
        startPollerOnce();

        long intervalMs = Env.getInt("SIMULATE_INTERVAL_MS", 3_000);
        String self = selfName();
        boolean warned = false;
        messageHandler.accept("[simulate] " + self + " starting");

        while (true) {
            List<Map.Entry<String, Contact>> ready = contacts.entrySet().stream()
                    .filter(entry -> entry.getValue().canCommunicate())
                    .toList();
            if (ready.isEmpty()) {
                if (!warned) {
                    messageHandler.accept("[simulate] waiting for a confirmed contact");
                    warned = true;
                }
                Thread.sleep(500);
                continue;
            }

            warned = false;
            Map.Entry<String, Contact> target = ready.get(random.nextInt(ready.size()));
            String sentence = WITTY_SENTENCES.get(random.nextInt(WITTY_SENTENCES.size()));
            try {
                sendMessage(target.getKey(), sentence);
            } catch (Exception e) {
                messageHandler.accept("[simulate] send failed: " + e);
            }
            Thread.sleep(intervalMs);
        }
    }


    public void GUIconnect() throws Exception {
        connect();
        loadPreconfiguredContact();
        startPollerOnce();
    }

    public void GUISendMessage(String message) {
        if (message.isBlank()) {
            return;
        }

        String[] parts = message.split("\\s+", 2);
        String command = parts[0];
        String rest = parts.length > 1 ? parts[1] : "";
        try {
            switch (command) {
                case "/quit", "/exit" -> shutdown();
                case "/add_contact" -> handleAddContact(rest);
                case "/send" -> handleSend(rest);
                case "/contacts" -> printContacts();
                case "/help" -> printHelp();
                default -> messageHandler.accept("unknown command: " + command);
            }
        } catch (Exception e) {
            messageHandler.accept("[" + command + "] " + e.getMessage());
        }
    }

    public void setMessageHandler(Consumer<String> handler) {
        messageHandler = Objects.requireNonNull(handler);
    }

    public void setInputHandler(InputHandler handler){
        this.inputHandler = Objects.requireNonNull(handler);
    }

    public void setContactSetupHandler(ContactSetupHandler handler){
        this.contactSetupHandler = Objects.requireNonNull(handler);
    }

    private void shutdown(){
        System.exit(0);
    }

    private void handleAddContact(String rest) throws Exception {
        String[] args = rest.isBlank() ? new String[0] : rest.split("\\s+");
        switch (args.length) {
            case 1 -> addContactInitiator(args[0]);
            case 3 -> addContactJoiner(args[0], args[1], args[2]);
            default -> messageHandler.accept("usage: /add_contact <name> | /add_contact <name> <key-hex> <seed-hex>");
        }
    }

    private void addContactInitiator(String name) throws Exception {
        requireNewName(name);
        String algorithm = chooseAlgorithm();
        KeyGenerator keyGen = KeyGenerator.getInstance(algorithm);
        keyGen.init(256);
        SecretKey key = keyGen.generateKey();

        Location ownSeed = Location.random(random);

        String keyHex = HexFormat.of().formatHex(key.getEncoded());
        String ownSeedHex = ownSeed.toHex();

        String peerSeedHex;

        if (contactSetupHandler != null) {
            peerSeedHex = contactSetupHandler.requestPeerSeed(
                    name,
                    keyHex,
                    ownSeedHex
            );
        } else {
            messageHandler.accept("CONTACT_KEY=" + keyHex);
            messageHandler.accept("WRITE_SEED=" + ownSeedHex);
            peerSeedHex = readLine("Paste " + name + " WRITE_SEED: ");
        }

        if (peerSeedHex == null || peerSeedHex.isBlank()) {
            messageHandler.accept("[contact] add-contact cancelled");
            return;
        }

        Location peerSeed = Location.fromHex(peerSeedHex.trim());

        contacts.put(name, new Contact(key, ownSeed, peerSeed, true));
        sendHello(name);
        scheduleTimeout(name);
        messageHandler.accept("[contact] HELLO sent to " + name + "; waiting for ACK");
    }

    private void addContactJoiner(String name, String keyHex, String seedHex) throws Exception {
        requireNewName(name);
        SecretKey key = parseAesKey(keyHex);
        Location peerSeed = Location.fromHex(seedHex);
        Location ownSeed = Location.random(random);

        messageHandler.accept("WRITE_SEED=" + ownSeed.toHex());
        messageHandler.accept("[contact] give this WRITE_SEED to " + name);

        contacts.put(name, new Contact(key, ownSeed, peerSeed, false));
        scheduleTimeout(name);
        messageHandler.accept("[contact] waiting for HELLO from " + name);
    }

    private void handleSend(String rest) throws Exception {
        String[] args = rest.split("\\s+", 2);
        if (args.length < 2 || args[0].isBlank() || args[1].isBlank()) {
            messageHandler.accept("usage: /send <name> <message>");
            return;
        }
        sendMessage(args[0], args[1]);
    }

    private void printContacts() {
        if (contacts.isEmpty()) {
            messageHandler.accept("[contacts] none");
            return;
        }
        contacts.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            Contact contact = entry.getValue();
            messageHandler.accept(String.format(
                    "[contacts] %s ready=%s seed=%s peerSeed=%s",
                    entry.getKey(),
                    contact.canCommunicate(),
                    contact.seed().toHex().substring(0, 8),
                    contact.peerSeed().toHex().substring(0, 8)));
        });
    }

    private void printHelp() {
        messageHandler.accept(
                """
                /add_contact <name>                  start a handshake and print key/seed
                /add_contact <name> <key> <seed>     join with the peer's key and seed
                /send <name> <message>               send an encrypted message
                /contacts                            list contacts and handshake state
                /quit                                exit
                """
        );
    }

    private void loadPreconfiguredContact() {
        String profile = Env.get("CLIENT_PROFILE", "").trim().toUpperCase(Locale.ROOT);
        if (profile.isEmpty()) {
            return;
        }

        String prefix = "CLIENT_" + profile + "_";
        String self = Env.get(prefix + "NAME", profile);
        String contactName = Env.get(prefix + "CONTACT", "").trim();
        String keyHex = Env.get("CONTACT_KEY", "").trim();
        String writeSeedHex = Env.get(prefix + "WRITE_SEED", "").trim();
        String peerSeedHex = Env.get(prefix + "PEER_SEED", "").trim();
        boolean initiator = Boolean.parseBoolean(Env.get(prefix + "INITIATOR", "false"));

        if (contactName.isEmpty() || keyHex.isEmpty() || writeSeedHex.isEmpty() || peerSeedHex.isEmpty()) {
            messageHandler.accept("[contact] incomplete " + prefix + " configuration; no preconfigured contact");
            return;
        }

        try {
            SecretKey key = parseAesKey(keyHex);
            Location writeSeed = Location.fromHex(writeSeedHex);
            Location peerSeed = Location.fromHex(peerSeedHex);
            contacts.put(contactName, new Contact(key, writeSeed, peerSeed, initiator));
            scheduleTimeout(contactName);
            messageHandler.accept(
                    "[contact] preconfigured " + self + " -> " + contactName + " (initiator=" + initiator + ")");
            if (initiator) {
                sendHello(contactName);
            }
        } catch (Exception e) {
            messageHandler.accept("[contact] cannot load " + prefix + " configuration: " + e.getMessage());
        }
    }

    private void sendHello(String name) throws Exception {
        Contact contact = contacts.get(name);
        if (contact == null) {
            throw new IllegalArgumentException("unknown contact " + name);
        }

        // Keep the same next location across retries. The peer may already have
        // read the first HELLO and advanced its peerSeed to this location.
        Location next;
        synchronized (contact) {
            next = contact.helloNext();
            if (next == null) {
                next = Location.random(random);
                contact.setHelloNext(next);
            }
        }

        Message hello = Message.fromString("HELLO", next);
        put(contact.handshakeSeed().toDoubleHashedLocation(), codec(contact).encrypt(hello));
        contact.setSeed(next);
    }

    private void sendAck(String name) throws Exception {
        Contact contact = contacts.get(name);
        if (contact == null) {
            throw new IllegalArgumentException("unknown contact " + name);
        }
        Location next = Location.random(random);
        Message ack = Message.fromString("ACK", next);
        put(contact.seed().toDoubleHashedLocation(), codec(contact).encrypt(ack));
        contact.setSeed(next);
    }

    private void sendMessage(String name, String text) throws Exception {
        Contact contact = contacts.get(name);
        if (contact == null) {
            throw new IllegalArgumentException("unknown contact " + name);
        }
        if (!contact.canCommunicate()) {
            throw new IllegalStateException("handshake with " + name + " is not complete");
        }

        Location next = Location.random(random);
        Message message = Message.fromString(text, next);
        put(contact.seed().toDoubleHashedLocation(), codec(contact).encrypt(message));
        contact.setSeed(next);
        messageHandler.accept("[chat] " + selfName() + " -> " + name + ": " + text);
    }

    private EncryptionCodec<Message> codec(Contact contact) {
        return Message.getCodec(contact.key(), cryptoRandom);
    }

    private void startPollerOnce() {
        if (pollerStarted.compareAndSet(false, true)) {
            long intervalMs = Env.getInt("POLL_INTERVAL_MS", 1_000);
            scheduler.scheduleWithFixedDelay(this::pollAll, 0, intervalMs, TimeUnit.MILLISECONDS);
        }
    }

    private void pollAll() {
        for (Map.Entry<String, Contact> entry : List.copyOf(contacts.entrySet())) {
            poll(entry.getKey(), entry.getValue());
        }
    }

    private void poll(String name, Contact contact) {
        try {
            EncryptedPayload payload = get(contact.peerSeed().toSingleHashedLocation());
            Message message = codec(contact).decrypt(payload);
            Location next = message.getNextLocation();
            String text = message.getMessage();

            if (!contact.canCommunicate()) {
                if ("HELLO".equals(text)) {
                    if (!contact.initiator()) {
                        sendAck(name);
                    }
                    contact.setPeerSeed(next);
                    return;
                }
                if ("ACK".equals(text)) {
                    if (contact.initiator()) {
                        sendAck(name);
                    }
                    contact.setPeerSeed(next);
                    contact.setCanCommunicate(true);
                    messageHandler.accept("[contact] " + name + " is ready");
                    return;
                }
                contact.setPeerSeed(next);
                messageHandler.accept("[contact " + name + "] unexpected handshake message: " + text);
                return;
            }

            contact.setPeerSeed(next);
            messageHandler.accept("[" + name + "] " + text);
        } catch (LocationEmptyException ignored) {
            // No message at this location yet.
        } catch (Exception e) {
            messageHandler.accept("[contact " + name + "] poll failed: " + e);
        }
    }

    private void scheduleTimeout(String name) {
        long timeoutMs = Env.getInt("HANDSHAKE_TIMEOUT_MS", 60_000);
        scheduler.schedule(() -> handleHandshakeTimeout(name), timeoutMs, TimeUnit.MILLISECONDS);
    }

    private void handleHandshakeTimeout(String name) {
        Contact contact = contacts.get(name);
        if (contact == null || contact.canCommunicate()) {
            return;
        }

        if (!contact.initiator()) {
            messageHandler.accept("[contact] handshake with " + name + " timed out");
            return;
        }

        messageHandler.accept("[contact] handshake with " + name + " timed out; resending HELLO");
        try {
            sendHello(name);
            messageHandler.accept("[contact] HELLO resent to " + name);
        } catch (Exception e) {
            messageHandler.accept("[contact] HELLO retry to " + name + " failed: " + e);
        }

        if (!contact.canCommunicate()) {
            scheduleTimeout(name);
        }
    }

    private void requireNewName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("contact name is required");
        }
        if (contacts.containsKey(name)) {
            throw new IllegalArgumentException("contact " + name + " already exists");
        }
    }

    private String chooseAlgorithm() throws Exception {
        String choice = requestInput("""
                Choose a symmetric encryption algorithm: (default: 1)
                [1] AES
                >\s""");
        if (choice == null) throw new IllegalArgumentException("cancelled");
        if (choice.isBlank() || "1".equals(choice)) {
            return "AES";
        }
        throw new IllegalArgumentException("unsupported algorithm: " + choice);
    }

    private static SecretKey parseAesKey(String hex) {
        byte[] bytes = HexFormat.of().parseHex(hex.trim());
        if (bytes.length != 16 && bytes.length != 24 && bytes.length != 32) {
            throw new IllegalArgumentException("AES key must be 16, 24, or 32 bytes");
        }
        return new SecretKeySpec(bytes, "AES");
    }

    private static SecretKey generateAesKey() throws NoSuchAlgorithmException {
        KeyGenerator keyGen = KeyGenerator.getInstance("AES");
        keyGen.init(256);
        return keyGen.generateKey();
    }

    private String selfName() {
        String profile = Env.get("CLIENT_PROFILE", "").trim().toUpperCase(Locale.ROOT);
        if (profile.isEmpty()) {
            return "client";
        }
        return Env.get("CLIENT_" + profile + "_NAME", profile);
    }

    private String requestInput(String prompt) throws Exception{
        InputHandler handler = inputHandler;
        if (handler == null) {
            throw new IllegalStateException("input handler is not configured");
        }
        return handler.requestInput(prompt);
    }

    private String readLine(String prompt) throws IOException {
        System.out.print(prompt);
        String line = in.readLine();
        if (line == null) {
            throw new IOException("stdin closed");
        }
        return line.trim();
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
        messageHandler.accept(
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

    private List<InetSocketAddress> parseSeeds() {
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
                    messageHandler.accept("[client] ignoring malformed seed '" + entry + "'");
                    continue;
                }
            }

            if (host.startsWith("[") && host.endsWith("]")) {
                host = host.substring(1, host.length() - 1);
            }
            if (host.isEmpty() || port < 1 || port > 65535) {
                messageHandler.accept("[client] ignoring malformed seed '" + entry + "'");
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
            SecretKey key = generateAesKey();
            EncryptionCodec<Message> codec = Message.getCodec(key, cryptoRandom);
            Location prevLoc = Location.random(random);
            Location nextLoc = Location.random(random);
            Message send = Message.fromString(token, nextLoc);

            put(prevLoc.toDoubleHashedLocation(), codec.encrypt(send));

            EncryptedPayload receivedPayload = get(prevLoc.toSingleHashedLocation());
            Message received = codec.decrypt(receivedPayload);

            String status = received.equals(send) ? "OK" : "FAIL";
            messageHandler.accept("CHAT " + status
                    + " server=" + this.connection.server().id()
                    + " index=" + prevLoc.toDoubleHashedLocation().asUnsigned()
                    + " value=" + received.getMessage());
            return received.equals(send);
        } catch (Exception e) {
            messageHandler.accept("CHAT FAIL server="
                    + (this.connection == null
                    ? "none"
                    : this.connection.server().id())
                    + " error=" + e);
            return false;
        }
    }
}
