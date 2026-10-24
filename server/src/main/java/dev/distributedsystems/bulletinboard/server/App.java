package dev.distributedsystems.bulletinboard.server;

public class App {
  public static void main(String[] args) {
    int port = args.length > 0 ? Integer.parseInt(args[0]) : 1099; 
    ChatServer chatServer = new ChatServer(port);
    chatServer.start();
  }
}
