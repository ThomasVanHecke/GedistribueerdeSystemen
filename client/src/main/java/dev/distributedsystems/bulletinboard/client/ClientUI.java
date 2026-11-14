package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.IChatClient;
import dev.distributedsystems.bulletinboard.api.IChatService;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.IOException;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.UnknownHostException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.List;

public class ClientUI extends UnicastRemoteObject implements IChatClient {

    private JTextArea chatArea;
    private JTextField messageField;
    private IChatService chatService;
    private IChatClient client;
    private String group;

    public ClientUI(String name) throws RemoteException, NotBoundException, UnknownHostException {
        SwingUtilities.invokeLater(() -> InitializeUI(name));
    }

    private void shutdown() throws RemoteException {
        if(chatService!= null){
            chatService.quit(client);
        }
        System.exit(0);
    }

    public void InitializeUI(String name){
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
        JButton sendButton = new JButton("Send");
        sendButton.setEnabled(false);
        sendButton.addActionListener(e -> {
            chatArea.append("You: " + messageField.getText().trim() + "\n");
            try {
                client.receiveMessage(messageField.getText().trim());
            } catch (RemoteException ex) {
                throw new RuntimeException(ex);
            }
            messageField.setText("");
        });
        inputPanel.add(sendButton);

        JLabel usernameLabel = new JLabel("Username:");
        inputPanel.add(usernameLabel);

        JTextField usernameField = new JTextField();
        inputPanel.add(usernameField);

        JButton connectButton = createConnectButton(usernameField, sendButton);
        inputPanel.add(connectButton);

        JButton quitButton = new JButton("Quit");
        quitButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                try {
                    shutdown();
                } catch (RemoteException ex) {
                    throw new RuntimeException(ex);
                }
            }
        });

        inputPanel.add(quitButton);
        frame.setVisible(true);
    }

    private JButton createConnectButton(JTextField usernameField, JButton sendButton) {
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
                try {
                    shutdown();
                } catch (RemoteException ex) {
                    throw new RuntimeException(ex);
                }
            }
            try {
                ChatClient client = new ChatClient("localhost", 1099);
                client.chat();
                messageField.setEnabled(true);
                sendButton.setEnabled(true);
                messageField.requestFocus();
                chatArea.append("You're connected to chatService, initiate the conversation"+"\n");
            } catch (IOException ex) {
                ex.printStackTrace();
            } catch (NotBoundException ex) {
                throw new RuntimeException(ex);
            }

        });
        return connectButton;
    }

    @Override
    public void receiveMessage(String message) throws RemoteException {
    }

    @Override
    public String getUsername() throws RemoteException {
        return "";
    }

    @Override
    public List<String> getGroups() throws RemoteException {
        return List.of();
    }

    public static void main(String[] args) throws RemoteException, NotBoundException {
        new ClientUI("ClientUI");
    }

}