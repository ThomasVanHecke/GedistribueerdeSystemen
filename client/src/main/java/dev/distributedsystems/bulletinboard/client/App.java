package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.Env;

public class App {
    public static void main(String[] args) throws Exception {
        String mode = Env.get("MODE", "manual");
        ChatClient chatClient = new ChatClient();

        switch (mode) {
            case "verify" -> System.exit(chatClient.verify() ? 0 : 1);
            case "auto" -> chatClient.auto();
            case "manual" -> chatClient.manual();
            case "simulate" -> chatClient.simulate();
            default -> {
                System.err.println("unknown MODE '" + mode + "' (expected verify, auto, manual, or simulate)");
                System.exit(2);
            }
        }
    }
}
