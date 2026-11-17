package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.EncryptedPayload;
import dev.distributedsystems.bulletinboard.api.Env;
import dev.distributedsystems.bulletinboard.api.IChatService;
import dev.distributedsystems.bulletinboard.api.IZookeeper;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.crypto.*;

/**
 * Minimal chat client: discovers server stubs through ZooKeeper, routes a
 * mailbox index to the owning server, stores a message and reads it back.
 */
public class ChatClient {

    private final IZookeeper zooKeeper;
    private final List<IChatService> servers = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService discovery;
    private final SecureRandom random = new SecureRandom();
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

    public boolean verify()
            throws InterruptedException, NoSuchPaddingException, NoSuchAlgorithmException, InvalidKeyException {
        if (!waitForServers(60_000)) {
            System.out.println("CHAT FAIL no servers discovered");
            return false;
        }
        return testServers();
    }

    public void auto()
            throws InterruptedException, NoSuchPaddingException, NoSuchAlgorithmException, InvalidKeyException {
        long intervalMs = Env.getInt("AUTO_INTERVAL_MS", 5_000);
        while (true) {
            refreshServers();
            testServers();
            Thread.sleep(intervalMs);
        }
    }

    private static IZookeeper connect(String host, int port) throws Exception {
        long deadline = System.currentTimeMillis() + 30_000;

        while (true) {
            try {
                Registry registry = LocateRegistry.getRegistry(host, port);
                IZookeeper zooKeeper = (IZookeeper) registry.lookup("zookeeper");
                System.out.println("[client] connected to ZooKeeper at " + host + ":" + port);
                return zooKeeper;
            } catch (Exception e) {
                if (System.currentTimeMillis() >= deadline) throw e;
                System.out.println("[client] waiting for ZooKeeper at " + host + ":" + port + ": " + e);
                Thread.sleep(500);
            }
        }
    }

    private void refreshServers() {
        try {
            int count = zooKeeper.serverCount();
            List<IChatService> all = zooKeeper.getServers();

            if (count > servers.size()) {
                System.out.println("[client] ZooKeeper reports " + count + " server slot(s)");
            }

            // server was added/started
            while (servers.size() < all.size()) servers.add(null);
            // server was removed/crashed
            while (servers.size() > all.size()) servers.remove(servers.size() - 1);

            for (int i = 0; i < all.size(); i++) {
                IChatService stub = all.get(i);
                IChatService cached = servers.get(i);

                if (stub == null) {
                    if (cached != null) {
                        servers.set(i, null);
                        System.out.println("[client] server index=" + i + " disappeared");
                    }
                } else if (!stub.equals(cached)) {
                    servers.set(i, stub);
                    System.out.println("[client] discovered server index=" + i + " stub=" + stub);
                }
            }
        } catch (RemoteException e) {
            System.out.println("[client] discovery failed: " + e);
        }
    }

    private boolean waitForServers(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;

        while (System.currentTimeMillis() < deadline) {
            refreshServers();
            if (hasAnyServer()) return true;
            Thread.sleep(500);
        }

        return hasAnyServer();
    }

    private boolean hasAnyServer() {
        for (IChatService server : servers) {
            if (server != null) return true;
        }
        return false;
    }

    private boolean testServers() throws NoSuchAlgorithmException {
        boolean tested = false;
        boolean allOk = true;

        KeyGenerator keyGen = KeyGenerator.getInstance("AES");
        keyGen.init(256);
        SecretKey aesKey = keyGen.generateKey();

        for (int serverIdx = 0; serverIdx < servers.size(); serverIdx++) {
            IChatService server = servers.get(serverIdx);
            if (server == null) continue;

            tested = true;

            String token = "token-" + UUID.randomUUID();

            EncryptionCodec<Message> codec = Message.getCodec(aesKey, random);
            Location prevLoc = Location.random(random);
            Location nextLoc = Location.random(random);
            Message send = Message.fromString(token, nextLoc);

            try {
                server.put(prevLoc.toDoubleHashedLocation(), codec.encrypt(send));

                EncryptedPayload receivedPayload = server.get(prevLoc.toSingleHashedLocation());
                Message received = codec.decrypt(receivedPayload);

                String status = "OK";
                if (!received.equals(send)) {
                    status = "FAIL";
                }
                System.out.println("CHAT " + status + " serverIdx=" + serverIdx
                        + " index=" + prevLoc.toDoubleHashedLocation().asUnsigned()
                        + " value=" + received.getMessage());

            } catch (Exception e) {
                System.out.println("CHAT FAIL serverIdx=" + serverIdx + " server=" + serverIdx + " error=" + e);
                allOk = false;
            }
        }

        if (!tested) {
            System.out.println("CHAT FAIL no registered servers");
            return false;
        }

        return allOk;
    }
}
