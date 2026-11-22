package dev.distributedsystems.bulletinboard.zookeeper;

import dev.distributedsystems.bulletinboard.api.Env;
import dev.distributedsystems.bulletinboard.api.IChatService;
import dev.distributedsystems.bulletinboard.api.IZookeeper;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/**
 * ZooKeeper-like registry. It keeps the list of chat servers and assigns each
 * subscribing server the first free index.
 */
public final class Zookeeper implements IZookeeper {

    public static final int DEFAULT_PORT = 1099;
    public static final String BINDING = "zookeeper";

    private static final List<IChatService> servers = new ArrayList<>();

    // Strong references keep the registry and the exported object alive.
    private static Registry registry;
    private static Zookeeper instance;
    private static IZookeeper stub;

    private Zookeeper() {}

    public static void start() throws Exception {
        int registryPort = Env.getInt("ZOOKEEPER_PORT", DEFAULT_PORT);
        int exportPort = Env.getInt("ZOOKEEPER_EXPORT_PORT", 0);

        instance = new Zookeeper();
        registry = LocateRegistry.createRegistry(registryPort);
        stub = (IZookeeper) UnicastRemoteObject.exportObject(instance, exportPort);
        registry.rebind(BINDING, stub);

        System.out.println("[zookeeper] ready on port " + registryPort + ", stub=" + stub);
        new CountDownLatch(1).await();
    }

    @Override
    public int subscribe(IChatService serverStub) throws RemoteException {
        if (serverStub == null) return -1;

        // synchronized, because static attribute. Multiple Zookeeper objects can modify this variable
        synchronized (servers) {
            for (int i = 0; i < servers.size(); i++) {
                if (servers.get(i) == null) {
                    servers.set(i, serverStub);
                    System.out.println("[zookeeper] server subscribed at index " + i);
                    return i;
                }
            }

            servers.add(serverStub);
            int index = servers.size() - 1;
            System.out.println("[zookeeper] server subscribed at index " + index);
            return index;
        }
    }

    @Override
    public boolean unsubscribe(int idx) throws RemoteException {
        synchronized (servers) {
            if (idx < 0 || idx >= servers.size()) return false;
            servers.set(idx, null);
            System.out.println("[zookeeper] server unsubscribed at index " + idx);
            return true;
        }
    }

    @Override
    public int serverCount() throws RemoteException {
        synchronized (servers) {
            return servers.size();
        }
    }

    @Override
    public List<IChatService> getServers() throws RemoteException {
        synchronized (servers) {
            return new ArrayList<>(servers);
        }
    }
}
