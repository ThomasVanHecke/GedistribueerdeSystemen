package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.Env;

public class App {
    public static void main(String[] args) throws Exception {
        String mode = Env.get("MODE", "verify");
        ChatClient chatClient =
                new ChatClient(Env.get("ZOOKEEPER_HOST", "localhost"), Env.getInt("ZOOKEEPER_PORT", 1099));

        chatClient.startDiscovery();

        switch (mode) {
            case "verify" -> System.exit(chatClient.verify() ? 0 : 1);
            case "auto" -> chatClient.auto();
            default -> {
                System.err.println("unknown MODE '" + mode + "' (expected verify or auto)");
                System.exit(2);
            }
        }
    }
}
