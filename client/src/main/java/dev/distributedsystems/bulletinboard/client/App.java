package dev.distributedsystems.bulletinboard.client;

import java.util.Objects;
import java.util.Scanner;
import dev.distributedsystems.bulletinboard.api.Env;

public class App {
  public static void main(String[] args) throws Exception {
        if (args.length != 0){
            if (Objects.equals(args[0], "ter")) {
                String mode = Env.get("MODE", "auto");
                ChatClient chatClient = new ChatClient(
                        Env.get("ZOOKEEPER_HOST", "localhost"),
                        Env.getInt("ZOOKEEPER_PORT", 1099));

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
            else if (Objects.equals(args[0], "gui")) {
                new ClientUI("Client",Env.get("ZOOKEEPER_HOST", "localhost"),
                        Env.getInt("ZOOKEEPER_PORT", 1099));
            }
        }
        else {
            System.out.println("Usage: java App [ter] [gui]");
        }
    }
}
