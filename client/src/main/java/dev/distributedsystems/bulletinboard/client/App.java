package dev.distributedsystems.bulletinboard.client;

public class App {
    public static void main(String[] args) {
        try {
            ChatClient chatClient = new ChatClient("localhost", 1099);
            chatClient.chat();
        } catch (Exception e) {
            // TODO: handle exception
            e.printStackTrace();
        }
    }
}
