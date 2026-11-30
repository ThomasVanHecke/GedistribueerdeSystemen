
package dev.distributedsystems.bulletinboard.client;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.lang.reflect.InvocationTargetException;

public class ClientUI {

    private JTextArea chatArea;
    private JTextField messageField;
    private JButton sendButton;
    private volatile ChatClient client;

    public ClientUI() {
        SwingUtilities.invokeLater(this::initializeUI);
    }

    private void shutdown() {
        System.exit(0);
    }

    private void initializeUI() {
        JFrame frame = new JFrame("Bullet");
        frame.setLocationRelativeTo(null);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(600, 500);
        frame.getContentPane().setLayout(new BorderLayout());

        chatArea = new JTextArea();
        chatArea.setLineWrap(true);
        chatArea.setWrapStyleWord(true);
        chatArea.setEditable(false);

        frame.add(new JScrollPane(chatArea), BorderLayout.CENTER);

        JPanel inputPanel = new JPanel(new GridLayout(0, 2, 5, 5));
        frame.getContentPane().add(inputPanel, BorderLayout.SOUTH);

        messageField = new JTextField();
        messageField.setEnabled(false);
        inputPanel.add(messageField);

        sendButton = new JButton("Send");
        sendButton.setEnabled(false);
        inputPanel.add(sendButton);

        JButton connectButton = createConnectButton(frame);
        inputPanel.add(connectButton);

        JButton quitButton = new JButton("Quit");
        quitButton.addActionListener(e -> shutdown());
        inputPanel.add(quitButton);

        messageField.addActionListener(e -> sendMessage());
        sendButton.addActionListener(e -> sendMessage());

        frame.setVisible(true);
    }

    private JButton createConnectButton(JFrame frame) {
        JButton button = new JButton("Connect");

        button.addActionListener(e -> {
            button.setEnabled(false);
            appendMessage("[GUI] Connecting...");

            Thread worker = new Thread(() -> {
                try {
                    ChatClient newClient = new ChatClient(false);

                    newClient.setMessageHandler(this::appendMessage);

                    // AES is momenteel de ondersteunde keuze.
                    // Zo verschijnt er geen aparte algoritme-popup.
                    newClient.setInputHandler(prompt -> "1");

                    // Eigen GUI-dialoog voor het uitwisselen van contactgegevens.
                    newClient.setContactSetupHandler(
                            (contactName, contactKey, ownWriteSeed) ->
                                    requestContactSetupOnEdt(
                                            frame,
                                            contactName,
                                            contactKey,
                                            ownWriteSeed
                                    )
                    );

                    // Verbinding gebeurt op de achtergrond.
                    newClient.GUIconnect();
                    client = newClient;

                    SwingUtilities.invokeLater(() -> {
                        messageField.setEnabled(true);
                        sendButton.setEnabled(true);
                        messageField.requestFocusInWindow();

                        appendMessage(
                                "[GUI] Connected. Type /help for commands."
                        );
                    });

                } catch (Exception ex) {
                    appendMessage(
                            "[GUI] Connection failed: " + ex.getMessage()
                    );

                    SwingUtilities.invokeLater(
                            () -> button.setEnabled(true)
                    );
                }
            }, "gui-connect-worker");

            worker.setDaemon(true);
            worker.start();
        });

        return button;
    }

    private String requestContactSetupOnEdt(
            JFrame frame,
            String contactName,
            String contactKey,
            String ownWriteSeed
    ) throws InterruptedException, InvocationTargetException {

        if (SwingUtilities.isEventDispatchThread()) {
            return showContactSetupDialog(
                    frame, contactName, contactKey, ownWriteSeed
            );
        }

        final String[] result = new String[1];

        SwingUtilities.invokeAndWait(() ->
                result[0] = showContactSetupDialog(
                        frame, contactName, contactKey, ownWriteSeed
                )
        );

        return result[0];
    }

    private String showContactSetupDialog(
            JFrame frame,
            String contactName,
            String contactKey,
            String ownWriteSeed
    ) {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));

        panel.add(new JLabel(
                "Add contact: " + contactName
        ));

        panel.add(Box.createVerticalStrut(10));

        panel.add(new JLabel(
                "Share this encryption key with your contact:"
        ));

        JTextField keyField = createReadOnlyField(contactKey);
        panel.add(createCopyRow("Contact key:", keyField));

        panel.add(Box.createVerticalStrut(10));

        panel.add(new JLabel(
                "Share this WRITE_SEED with your contact:"
        ));

        JTextField seedField = createReadOnlyField(ownWriteSeed);
        panel.add(createCopyRow("Your WRITE_SEED:", seedField));

        panel.add(Box.createVerticalStrut(15));

        panel.add(new JLabel(
                "Paste the WRITE_SEED received from "
                        + contactName + ":"
        ));

        JTextField peerSeedField = new JTextField(42);
        panel.add(peerSeedField);

        int result = JOptionPane.showConfirmDialog(
                frame,
                panel,
                "Add contact",
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE
        );

        if (result != JOptionPane.OK_OPTION) {
            appendMessage("[GUI] Add contact cancelled.");
            return null;
        }

        String peerSeed = peerSeedField.getText().trim();

        if (peerSeed.isBlank()) {
            appendMessage("[GUI] No peer WRITE_SEED provided.");
            return null;
        }

        return peerSeed;
    }

    private JTextField createReadOnlyField(String value) {
        JTextField field = new JTextField(value, 42);
        field.setEditable(false);
        return field;
    }

    private JPanel createCopyRow(String label, JTextField field) {
        JPanel row = new JPanel(new BorderLayout(5, 5));

        row.add(new JLabel(label), BorderLayout.NORTH);
        row.add(field, BorderLayout.CENTER);

        JButton copyButton = new JButton("Copy");
        copyButton.addActionListener(e -> {
            StringSelection selection =
                    new StringSelection(field.getText());

            Toolkit.getDefaultToolkit()
                    .getSystemClipboard()
                    .setContents(selection, null);

            appendMessage("[GUI] " + label + " copied to clipboard.");
        });

        row.add(copyButton, BorderLayout.EAST);

        return row;
    }

    private void sendMessage() {
        ChatClient activeClient = client;

        if (activeClient == null) {
            appendMessage("[GUI] Connect first.");
            return;
        }

        String command = messageField.getText().trim();

        if (command.isBlank()) {
            return;
        }

        messageField.setEnabled(false);
        sendButton.setEnabled(false);

        Thread worker = new Thread(() -> {
            activeClient.GUISendMessage(command);

            SwingUtilities.invokeLater(() -> {
                messageField.setText("");
                messageField.setEnabled(true);
                sendButton.setEnabled(true);
                messageField.requestFocusInWindow();
            });
        }, "gui-command-worker");

        worker.setDaemon(true);
        worker.start();
    }

    private void appendMessage(String message) {
        SwingUtilities.invokeLater(() -> {
            chatArea.append(message + "\n");
            chatArea.setCaretPosition(
                    chatArea.getDocument().getLength()
            );
        });
    }
}
