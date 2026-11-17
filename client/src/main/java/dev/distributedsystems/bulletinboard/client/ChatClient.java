package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.Env;
import dev.distributedsystems.bulletinboard.api.IChatService;
import dev.distributedsystems.bulletinboard.api.IZookeeper;
import dev.distributedsystems.bulletinboard.api.Message;

import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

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
    private static Consumer<String> messageHandler = System.out::println;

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

    public boolean verify() throws InterruptedException {
        if (!waitForServers(60_000)) {
            messageHandler.accept("CHAT FAIL no servers discovered");
            return false;
        }
        return testServers();
    }

    public void auto() throws InterruptedException {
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
                messageHandler.accept("[client] connected to ZooKeeper at " + host + ":" + port);
                return zooKeeper;
            } catch (Exception e) {
                if (System.currentTimeMillis() >= deadline) throw e;
                messageHandler.accept("[client] waiting for ZooKeeper at " + host + ":" + port + ": " + e);
                Thread.sleep(500);
            }
        }
    }

    private void refreshServers() {
        try {
            int count = zooKeeper.serverCount();
            List<IChatService> all = zooKeeper.getServers();

            if (count > servers.size()) {
                messageHandler.accept("[client] ZooKeeper reports " + count + " server slot(s)");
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
                        messageHandler.accept("[client] server index=" + i + " disappeared");
                    }
                } else if (!stub.equals(cached)) {
                    servers.set(i, stub);
                    messageHandler.accept("[client] discovered server index=" + i + " stub=" + stub);
                }
            }
        } catch (RemoteException e) {
            messageHandler.accept("[client] discovery failed: " + e);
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

    private boolean testServers() {
        boolean tested = false;
        boolean allOk = true;

        for (int serverIdx = 0; serverIdx < servers.size(); serverIdx++) {
            IChatService server = servers.get(serverIdx);
            if (server == null) continue;

            tested = true;
            int mailboxIdx = serverIdx * interval + random.nextInt(interval);
            int routedServerIdx = mailboxIdx / interval;
            String tag = "tag-" + UUID.randomUUID();
            String token = "token-" + UUID.randomUUID();

            try {
                server.add(mailboxIdx, new Message(token, mailboxIdx, tag));
                Message received = server.get(mailboxIdx, tag);

                boolean ok = routedServerIdx == serverIdx
                        && received != null
                        && token.equals(received.get_value());

                if (ok) {
                    messageHandler.accept("CHAT OK serverIdx=" + serverIdx
                            + " mailboxIdx=" + mailboxIdx
                            + " tag=" + tag
                            + " value=" + received.get_value());
                } else {
                    messageHandler.accept("CHAT FAIL serverIdx=" + serverIdx
                            + " mailboxIdx=" + mailboxIdx
                            + " tag=" + tag
                            + " received=" + received);
                    allOk = false;
                }
            } catch (RemoteException e) {
                messageHandler.accept("CHAT FAIL serverIdx=" + serverIdx
                        + " mailboxIdx=" + mailboxIdx
                        + " tag=" + tag
                        + " error=" + e);
                allOk = false;
            }
        }

        if (!tested) {
            messageHandler.accept("CHAT FAIL: no registered servers");
            return false;
        }

        return allOk;
    }

    public void setMessageHandler(Consumer<String> handler) {
        messageHandler = Objects.requireNonNull(handler);
    }
}