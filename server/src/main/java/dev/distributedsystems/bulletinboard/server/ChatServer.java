package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.Env;
import dev.distributedsystems.bulletinboard.api.IChatService;
import dev.distributedsystems.bulletinboard.api.IZookeeper;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.concurrent.CountDownLatch;

public class ChatServer {

    private ChatService service;
    private IChatService stub;
    private Mailbox mailbox;

    public void start() throws Exception {
        IZookeeper zooKeeper = connectZooKeeper();

        service = new ChatService();
        stub = (IChatService) UnicastRemoteObject.exportObject(service, 0);

        int index = zooKeeper.subscribe(stub);
        if (index < 0) {
            UnicastRemoteObject.unexportObject(service, true);
            throw new IllegalStateException("ZooKeeper refused the subscription");
        }

        int interval = Env.getInt("MAILBOX_INTERVAL", 100);
        int minMailbox = index * interval;
        int maxMailbox = minMailbox + interval - 1;
        String dbPath = Env.get("MAILBOX_DB", "mailbox-" + index + ".db");

        try {
            mailbox = new Mailbox(dbPath);
            service.setMailbox(mailbox);
        } catch (RuntimeException e) {
            zooKeeper.unsubscribe(index);
            UnicastRemoteObject.unexportObject(service, true);
            throw e;
        }

        System.out.println("[server] registered index=" + index
                + " range=[" + minMailbox + "," + maxMailbox + "]"
                + " db=" + dbPath
                + " stub=" + stub);

        // The RMI runtime keeps the process alive, but waiting here makes the
        // server's main thread explicit about its lifetime.
        new CountDownLatch(1).await();
    }

    private static IZookeeper connectZooKeeper() throws Exception {
        String host = Env.get("ZOOKEEPER_HOST", "localhost");
        int port = Env.getInt("ZOOKEEPER_PORT", 1099);

        while (true) {
            try {
                Registry registry = LocateRegistry.getRegistry(host, port);
                IZookeeper zooKeeper = (IZookeeper) registry.lookup("zookeeper");
                System.out.println("[server] connected to ZooKeeper at " + host + ":" + port);
                return zooKeeper;
            } catch (Exception e) {
                System.out.println("[server] waiting for ZooKeeper at " + host + ":" + port + ": " + e);
                Thread.sleep(1000);
            }
        }
    }
}
