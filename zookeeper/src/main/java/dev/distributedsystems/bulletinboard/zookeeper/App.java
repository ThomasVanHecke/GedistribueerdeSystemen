package dev.distributedsystems.bulletinboard.zookeeper;

/**
 * Entry point of the ZooKeeper registry process.
 */
public final class App {
    private App() {}

    public static void main(String[] args) throws Exception {
        Zookeeper.start();
    }
}
