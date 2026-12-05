package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.Env;

public class App {
    public static void main(String[] args) throws Exception {
        String mode = Env.get("MODE", "manual");

        switch (mode) {
            case "verify" -> System.exit(new ChatClient().verify() ? 0 : 1);
            case "auto" -> new ChatClient().auto();
            case "manual" -> new ChatClient().manual();
            case "simulate" -> new ChatClient().simulate();
            case "gui" -> new ClientUI();
            default -> {
                System.err.println("unknown MODE '" + mode + "' (expected verify, auto, manual, or simulate)");
                System.exit(2);
            }
        }
    }
}
