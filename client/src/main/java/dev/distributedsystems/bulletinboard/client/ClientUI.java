package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.IChatClient;
import dev.distributedsystems.bulletinboard.api.IChatService;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.UnknownHostException;
import java.rmi.server.UnicastRemoteObject;

public class ClientUI{

    private String host;
    private int port;

    private JTextArea chatArea;
    private JTextField messageField;
    private JButton sendButton;

    private IChatService chatService;
    private ChatClient client;
    private String group;

    public ClientUI(String name, String host, int port) throws RemoteException, NotBoundException, UnknownHostException {
        SwingUtilities.invokeLater(() -> {
            try {
                InitializeUI(name, host, port);
            } catch (IOException | NotBoundException e) {
                throw new RuntimeException(e);
            }
        });
    }

    private void shutdown() throws RemoteException {
        if(chatService!= null){
            chatService.quit(client);
        }
        System.exit(0);
    }

    public void InitializeUI(String name, String host, int port) throws IOException, NotBoundException {

        this.host = host;
        this.port = port;

        JFrame frame = new JFrame();
        frame.setTitle(name);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(600, 500);
        frame.getContentPane().setLayout(new BorderLayout());

        chatArea = new JTextArea();
        chatArea.setLineWrap(true);
        chatArea.setWrapStyleWord(true);
        chatArea.setEditable(false);
        JScrollPane scrollPane = new JScrollPane(chatArea);
        frame.add(scrollPane, BorderLayout.CENTER);

        JPanel inputPanel = new JPanel();
        frame.getContentPane().add(inputPanel, BorderLayout.SOUTH);
        inputPanel.setLayout(new GridLayout(0, 2, 0, 0));

        messageField = new JTextField();
        messageField.setEnabled(false);
        inputPanel.add(messageField);
        sendButton = new JButton("Send");
        sendButton.setEnabled(false);
        inputPanel.add(sendButton);

        JLabel usernameLabel = new JLabel("Username:");
        inputPanel.add(usernameLabel);

        JTextField usernameField = new JTextField();
        inputPanel.add(usernameField);

        JButton connectButton = createConnectButton(usernameField);
        inputPanel.add(connectButton);

        sendButton.addActionListener(e -> {
            try {
                client.chat(messageField.getText().trim());
            } catch (IOException ex) {
                throw new RuntimeException(ex);
            }
            messageField.setText("");
        });

        JButton quitButton = new JButton("Quit");
        quitButton.addActionListener(e -> {
            try {
                shutdown();
            } catch (RemoteException ex) {
                throw new RuntimeException(ex);
            }
        });

        inputPanel.add(quitButton);
        frame.setVisible(true);
    }

    private JButton createConnectButton(JTextField usernameField) {
        JButton connectButton = new JButton("Connect");
        connectButton.addActionListener(e -> {
            String usernameInput = usernameField.getText();
            if (!usernameInput.isEmpty()) {
                connectButton.setEnabled(false);
                connectButton.setVisible(false);
                usernameField.setEditable(false);
            }
            else {
                chatArea.append("Please enter a username" + "\n");
//                try {
//                    shutdown();
//                } catch (RemoteException ex) {
//                    throw new RuntimeException(ex);
//                }
                return;
            }
            connectButton.setEnabled(false);
            usernameField.setEnabled(false);
            try {
                client = new ChatClient(host, port);
                client.setMessageHandler(msg -> SwingUtilities.invokeLater(() -> chatArea.append(msg + "\n")));
                chatService = client.connect(usernameInput);
                boolean ok = chatService.register(client);
                if (!ok) {
                    chatArea.append("Username already taken\n");
                    return;
                }
                messageField.setEnabled(true);
                sendButton.setEnabled(true);
                messageField.requestFocus();
                chatArea.append("You're connected to chatService, initiate the conversation"+"\n");
            }
              catch (NotBoundException | IOException ex) {
                throw new RuntimeException(ex);
            }
        });
        return connectButton;
    }
}