package dev.distributedsystems.bulletinboard.client;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.Objects;
import java.util.Scanner;

import dev.distributedsystems.bulletinboard.api.IChatService;

public class App {
    static String HOST = "localhost";
    static int PORT = 1099;

    public static void main(String[] args) {
        try {
            if (args.length != 0){
                if (Objects.equals(args[0], "ter")) {
                    ChatClient chatClient = new ChatClient(HOST, PORT);
                    Scanner sc = new Scanner(System.in);
                    System.out.print("Provide username: ");
                    String username = sc.nextLine().trim();
                    // username wordt gezet
                    IChatService chatService = chatClient.connect(username); 
                    chatService.register(chatClient);
                    chatClient.chatTerminal(sc);
                }
                else if (Objects.equals(args[0], "gui")) {
                    new ClientUI("Client", HOST, PORT);
                }
            }
            else {
                System.out.println("Usage: java App [ter] [gui]");
            }
        } catch (Exception e) {
            // TODO: handle exception
            e.printStackTrace();
        }
    }
}
