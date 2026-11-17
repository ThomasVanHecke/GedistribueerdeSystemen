package dev.distributedsystems.bulletinboard.client;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.Objects;
import java.util.Scanner;

import dev.distributedsystems.bulletinboard.api.IChatService;

public class App {
    public static void main(String[] args) {
        try {
            if (args.length != 0){
                if (Objects.equals(args[0], "ter")) {
                    ChatClient chatClient = new ChatClient("localhost", 1099);
                    BufferedReader br = new BufferedReader(new InputStreamReader(System.in));
                    System.out.print("Provide username: ");
                    String username = br.readLine();
                    // username wordt gezet
                    IChatService chatService = chatClient.connect(username); 
                    chatService.register(chatClient);
                    chatClient.chat("initial");
                }
                else if (Objects.equals(args[0], "gui")) {
                    new ClientUI("Client", "localhost", 1099);
                }
            }
            else {
                System.out.println("Usage: java App [ter] [gui]");
            }

//            ChatClient chatClient = new ChatClient("localhost", 1099);
//            chatClient.connect();
//            chatClient.chat();
        } catch (Exception e) {
            // TODO: handle exception
            e.printStackTrace();
        }
    }
}
