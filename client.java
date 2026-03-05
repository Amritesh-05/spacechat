import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.io.*;
import java.net.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.Timer;

public class client {

    private JFrame frame;
    private JPanel chatPanel;
    private JTextField messageField;
    private JLabel userCountLabel;
    private JLabel typingLabel;

    private PrintWriter out;
    private BufferedReader in;
    private Socket socket;

    private String username;
    private String roomCode;
    private String roomName;
    private String adminName;

    private JScrollPane scrollPane;

    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm");

    // Delivered ticks support: msgId -> TickLabel
    private final Map<String, JLabel> tickById = new HashMap<>();
    private final Map<String, JLabel> timeById = new HashMap<>();

    // Typing support
    private javax.swing.Timer typingStopTimer;
    private boolean typingSent = false;
    private final Set<String> typers = new HashSet<>();

    // Modern palette
    private final Color BG_COLOR = new Color(245, 246, 250);
    private final Color ACCENT_COLOR = new Color(72, 52, 212);
    private final Color SENT_BUBBLE = new Color(104, 109, 224);
    private final Color RECEIVED_BUBBLE = Color.WHITE;
    private final Color NOTIF_COLOR = new Color(120, 120, 120);

    public client() {
        connectToServer();
        setupUI();
        startListening();
        setupTypingLogic();
    }

    private boolean isAdmin() {
        return username != null && username.equals(adminName);
    }

    private void setupUI() {
        frame = new JFrame("ChatSpace");
        frame.setSize(450, 750);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.getContentPane().setBackground(BG_COLOR);
        frame.setLayout(new BorderLayout());

        // Header
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(Color.WHITE);
        header.setBorder(new CompoundBorder(
                new MatteBorder(0, 0, 1, 0, new Color(230, 230, 230)),
                new EmptyBorder(15, 20, 15, 20)
        ));

        JPanel infoPanel = new JPanel(new GridLayout(4, 1, 2, 2));
        infoPanel.setOpaque(false);

        JLabel nameLabel = new JLabel(roomName);
        nameLabel.setFont(new Font("SansSerif", Font.BOLD, 18));

        JLabel adminLabel = new JLabel("Admin: " + adminName);
        adminLabel.setFont(new Font("SansSerif", Font.ITALIC, 12));
        adminLabel.setForeground(Color.GRAY);

        JLabel passLabel = new JLabel("Room Pass: " + roomCode);
        passLabel.setFont(new Font("Monospaced", Font.BOLD, 12));
        passLabel.setForeground(ACCENT_COLOR);

        typingLabel = new JLabel(" ");
        typingLabel.setFont(new Font("SansSerif", Font.PLAIN, 12));
        typingLabel.setForeground(new Color(80, 80, 80));

        infoPanel.add(nameLabel);
        infoPanel.add(adminLabel);
        infoPanel.add(passLabel);
        infoPanel.add(typingLabel);

        userCountLabel = new JLabel("● 1 Online");
        userCountLabel.setForeground(new Color(39, 174, 96));
        userCountLabel.setFont(new Font("SansSerif", Font.BOLD, 12));
        userCountLabel.setCursor(new Cursor(Cursor.HAND_CURSOR));
        userCountLabel.setToolTipText(isAdmin() ? "Click to manage users" : "Online users");

        JButton roomBtn = new JButton(isAdmin() ? "End" : "Leave");
        roomBtn.setFocusPainted(false);
        roomBtn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        roomBtn.setBorder(new EmptyBorder(8, 14, 8, 14));
        roomBtn.setFont(new Font("SansSerif", Font.BOLD, 12));
        roomBtn.setBackground(isAdmin() ? new Color(231, 76, 60) : new Color(240, 240, 240));
        roomBtn.setForeground(isAdmin() ? Color.WHITE : Color.BLACK);

        JPanel rightHeader = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        rightHeader.setOpaque(false);
        rightHeader.add(userCountLabel);
        rightHeader.add(roomBtn);

        header.add(infoPanel, BorderLayout.WEST);
        header.add(rightHeader, BorderLayout.EAST);

        // Chat area
        chatPanel = new JPanel();
        chatPanel.setLayout(new BoxLayout(chatPanel, BoxLayout.Y_AXIS));
        chatPanel.setBackground(BG_COLOR);
        chatPanel.setBorder(new EmptyBorder(10, 10, 10, 10));

        scrollPane = new JScrollPane(chatPanel);
        scrollPane.setBorder(null);
        scrollPane.getVerticalScrollBar().setUnitIncrement(16);
        scrollPane.getViewport().setBackground(BG_COLOR);

        // Input area
        JPanel inputArea = new JPanel(new BorderLayout(10, 0));
        inputArea.setBackground(Color.WHITE);
        inputArea.setBorder(new EmptyBorder(15, 15, 15, 15));

        messageField = new JTextField();
        messageField.setFont(new Font("SansSerif", Font.PLAIN, 14));
        messageField.setBorder(new CompoundBorder(
                new LineBorder(new Color(230, 230, 230), 1, true),
                new EmptyBorder(10, 15, 10, 15)
        ));

        JButton sendBtn = new JButton("➤");
        sendBtn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        sendBtn.setBackground(ACCENT_COLOR);
        sendBtn.setForeground(Color.WHITE);
        sendBtn.setFocusPainted(false);
        sendBtn.setFont(new Font("SansSerif", Font.BOLD, 18));
        sendBtn.setBorder(new EmptyBorder(8, 18, 8, 18));

        inputArea.add(messageField, BorderLayout.CENTER);
        inputArea.add(sendBtn, BorderLayout.EAST);

        frame.add(header, BorderLayout.NORTH);
        frame.add(scrollPane, BorderLayout.CENTER);
        frame.add(inputArea, BorderLayout.SOUTH);

        sendBtn.addActionListener(e -> sendMessage());
        messageField.addActionListener(e -> sendMessage());

        // Admin manage users
        userCountLabel.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (isAdmin()) out.println("LIST");
            }
        });

        // End / Leave
        roomBtn.addActionListener(e -> {
            if (isAdmin()) {
                int ok = JOptionPane.showConfirmDialog(frame, "End the room for everyone?", "Confirm", JOptionPane.YES_NO_OPTION);
                if (ok == JOptionPane.YES_OPTION) out.println("END");
            } else {
                try { socket.close(); } catch (IOException ignored) {}
                frame.dispose();
                System.exit(0);
            }
        });

        frame.setLocationRelativeTo(null);
        frame.setVisible(true);

        addNotification("You joined the room.");
    }

    private void setupTypingLogic() {
        typingStopTimer = new javax.swing.Timer(900, e -> {
            if (typingSent) {
                out.println("TYPING:" + username + ":0");
                typingSent = false;
            }
        });
        typingStopTimer.setRepeats(false);

        messageField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            private void changed() {
                String txt = messageField.getText();
                if (txt != null && !txt.isEmpty()) {
                    if (!typingSent) {
                        out.println("TYPING:" + username + ":1");
                        typingSent = true;
                    }
                    typingStopTimer.restart();
                } else {
                    // user cleared input
                    if (typingSent) {
                        out.println("TYPING:" + username + ":0");
                        typingSent = false;
                    }
                    typingStopTimer.stop();
                }
            }
            public void insertUpdate(javax.swing.event.DocumentEvent e) { changed(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { changed(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { changed(); }
        });
    }

    // -------- Message rendering --------

    private void addNotification(String message) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 2));
        row.setOpaque(false);

        JLabel notif = new JLabel(message);
        notif.setFont(new Font("SansSerif", Font.BOLD, 11));
        notif.setForeground(NOTIF_COLOR);
        notif.setBorder(new EmptyBorder(8, 0, 8, 0));
        row.add(notif);

        chatPanel.add(row);
        chatPanel.add(Box.createVerticalStrut(6));
        scrollToBottom();
    }

    private void addOutgoingBubblePending(String msgId, String text) {
        // Sender bubble with pending tick ✓
        JPanel row = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        row.setOpaque(false);
        row.setMaximumSize(new Dimension(1000, 240));

        JPanel bubble = new JPanel(new BorderLayout());
        bubble.setOpaque(true);
        bubble.setBackground(SENT_BUBBLE);

        JLabel msgLabel = new JLabel("<html><div style='width: 220px;'>" + escapeHtml(text) + "</div></html>");
        msgLabel.setFont(new Font("SansSerif", Font.PLAIN, 13));
        msgLabel.setForeground(Color.WHITE);
        msgLabel.setBorder(new EmptyBorder(10, 14, 6, 14));

        // Bottom row: time + ticks (time empty until ack)
        JPanel meta = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        meta.setOpaque(false);

        JLabel time = new JLabel(" ");
        time.setFont(new Font("SansSerif", Font.PLAIN, 10));
        time.setForeground(new Color(235, 235, 235));

        JLabel tick = new JLabel("✓"); // pending
        tick.setFont(new Font("SansSerif", Font.BOLD, 12));
        tick.setForeground(new Color(235, 235, 235));

        meta.add(time);
        meta.add(tick);

        JPanel inner = new JPanel(new BorderLayout());
        inner.setOpaque(false);
        inner.add(msgLabel, BorderLayout.CENTER);
        inner.add(meta, BorderLayout.SOUTH);

        bubble.add(inner, BorderLayout.CENTER);

        bubble.setBorder(new CompoundBorder(
                new LineBorder(SENT_BUBBLE, 1, true),
                new EmptyBorder(0, 0, 0, 0)
        ));

        row.add(bubble);

        chatPanel.add(row);
        chatPanel.add(Box.createVerticalStrut(6));

        tickById.put(msgId, tick);
        timeById.put(msgId, time);

        scrollToBottom();
    }

    private void addIncomingBubble(String sender, String text, long ts) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        row.setOpaque(false);
        row.setMaximumSize(new Dimension(1000, 240));

        row.add(makeAvatar(sender));

        JPanel bubble = new JPanel(new BorderLayout());
        bubble.setOpaque(true);
        bubble.setBackground(RECEIVED_BUBBLE);

        String time = timeFmt.format(new Date(ts));

        JLabel msgLabel = new JLabel("<html><div style='width: 220px;'>"
                + "<b>" + escapeHtml(sender) + "</b>: " + escapeHtml(text)
                + "<div style='text-align:right; font-size:10px; margin-top:6px; color:#888;'>" + time + "</div>"
                + "</div></html>");

        msgLabel.setFont(new Font("SansSerif", Font.PLAIN, 13));
        msgLabel.setForeground(Color.BLACK);
        msgLabel.setBorder(new EmptyBorder(10, 14, 10, 14));

        bubble.add(msgLabel, BorderLayout.CENTER);

        bubble.setBorder(new CompoundBorder(
                new LineBorder(new Color(220, 220, 220), 1, true),
                new EmptyBorder(0, 0, 0, 0)
        ));

        row.add(bubble);

        chatPanel.add(row);
        chatPanel.add(Box.createVerticalStrut(6));

        scrollToBottom();
    }

    private void ackOutgoingMessage(String msgId, long ts) {
        JLabel tick = tickById.get(msgId);
        JLabel time = timeById.get(msgId);
        if (tick != null) tick.setText("✓✓");     // delivered (server echo)
        if (time != null) time.setText(timeFmt.format(new Date(ts)));
    }

    private void scrollToBottom() {
        chatPanel.revalidate();
        chatPanel.repaint();
        SwingUtilities.invokeLater(() -> {
            JScrollBar vertical = scrollPane.getVerticalScrollBar();
            vertical.setValue(vertical.getMaximum());
        });
    }

    private JComponent makeAvatar(String name) {
        String letter = (name == null || name.trim().isEmpty())
                ? "?"
                : ("" + Character.toUpperCase(name.trim().charAt(0)));

        JLabel avatar = new JLabel(letter, SwingConstants.CENTER);
        avatar.setPreferredSize(new Dimension(28, 28));
        avatar.setFont(new Font("SansSerif", Font.BOLD, 12));
        avatar.setOpaque(true);
        avatar.setForeground(Color.WHITE);
        avatar.setBackground(colorFromName(name));
        avatar.setBorder(new LineBorder(new Color(0, 0, 0, 0), 1, true));
        return avatar;
    }

    private Color colorFromName(String s) {
        int h = (s == null ? 0 : s.hashCode());
        int r = 80 + Math.abs(h % 120);
        int g = 80 + Math.abs((h / 7) % 120);
        int b = 80 + Math.abs((h / 13) % 120);
        return new Color(r, g, b);
    }

    private String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // -------- Networking --------

    private void connectToServer() {
        username = JOptionPane.showInputDialog(null, "Enter your name:", "ChatSpace", JOptionPane.PLAIN_MESSAGE);
        if (username == null || username.trim().isEmpty()) System.exit(0);
        username = username.trim();

        try {
            socket = new Socket("localhost", 1234);
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream()), true);
            in = new BufferedReader(new InputStreamReader(socket.getInputStream()));

            String[] options = {"Create Room", "Join Room"};
            int choice = JOptionPane.showOptionDialog(
                    null, "Select Option", "ChatSpace",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE,
                    null, options, options[0]
            );
            if (choice == JOptionPane.CLOSED_OPTION) System.exit(0);

            if (choice == 0) {
                roomName = JOptionPane.showInputDialog(null, "Enter Room Name:", "Create Room", JOptionPane.PLAIN_MESSAGE);
                if (roomName == null || roomName.trim().isEmpty()) System.exit(0);
                roomName = roomName.trim();

                out.println("CREATE:" + roomName + ":" + username);

                String line = in.readLine();
                String[] resp = line.split(":", 4);
                if (resp.length < 4 || !resp[0].equals("CREATED")) throw new IOException("Bad response: " + line);

                roomCode = resp[1];
                roomName = resp[2];
                adminName = resp[3];

            } else {
                roomCode = JOptionPane.showInputDialog(null, "Enter Room Code:", "Join Room", JOptionPane.PLAIN_MESSAGE);
                if (roomCode == null || roomCode.trim().isEmpty()) System.exit(0);
                roomCode = roomCode.trim().toUpperCase();

                out.println("JOIN:" + roomCode + ":" + username);

                String line = in.readLine();
                String[] resp = line.split(":", 4);
                if (resp[0].equals("ERROR")) {
                    JOptionPane.showMessageDialog(null, resp.length >= 2 ? resp[1] : "Room not found.");
                    System.exit(0);
                }
                if (resp.length < 4 || !resp[0].equals("JOINED")) throw new IOException("Bad response: " + line);

                roomCode = resp[1];
                roomName = resp[2];
                adminName = resp[3];
            }

        } catch (Exception e) {
            JOptionPane.showMessageDialog(null, "Server not found / protocol mismatch.\n" + e.getMessage());
            System.exit(0);
        }
    }

    private void startListening() {
        new Thread(() -> {
            try {
                String msg;
                while ((msg = in.readLine()) != null) {
                    final String line = msg;

                    SwingUtilities.invokeLater(() -> {
                        if (line.startsWith("USER_COUNT:")) {
                            userCountLabel.setText("● " + line.split(":", 2)[1] + " Online");

                        } else if (line.startsWith("NOTIF:")) {
                            addNotification(line.substring(6));

                        } else if (line.startsWith("TYPING:")) {
                            // TYPING:<username>:1/0
                            String[] p = line.split(":", 3);
                            if (p.length == 3) {
                                String who = p[1];
                                boolean on = "1".equals(p[2]);
                                if (!who.equals(username)) {
                                    if (on) typers.add(who);
                                    else typers.remove(who);
                                    updateTypingLabel();
                                }
                            }

                        } else if (line.startsWith("MSG:")) {
                            // MSG:<ts>:<id>:<username>:<text>
                            String[] p = line.split(":", 5);
                            if (p.length == 5) {
                                long ts = Long.parseLong(p[1]);
                                String id = p[2];
                                String sender = p[3];
                                String text = p[4];

                                // stop showing "typing" for that sender once message arrives
                                typers.remove(sender);
                                updateTypingLabel();

                                if (sender.equals(username)) {
                                    // this is the echo ack for my message id
                                    ackOutgoingMessage(id, ts);
                                } else {
                                    addIncomingBubble(sender, text, ts);
                                }
                            }

                        } else if (line.startsWith("USERS:")) {
                            if (isAdmin()) showAdminUsersDialog(line.substring(6));

                        } else if (line.startsWith("KICKED:")) {
                            JOptionPane.showMessageDialog(frame, line.substring(7));
                            System.exit(0);

                        } else if (line.startsWith("ENDED:")) {
                            JOptionPane.showMessageDialog(frame, line.substring(6));
                            System.exit(0);

                        } else if (line.startsWith("ERROR:")) {
                            JOptionPane.showMessageDialog(frame, line.substring(6));
                        }
                    });
                }
            } catch (IOException ignored) {}
        }, "listener-thread").start();
    }

    private void updateTypingLabel() {
        if (typers.isEmpty()) {
            typingLabel.setText(" ");
            return;
        }
        // show first one, keep it clean
        String who = typers.iterator().next();
        typingLabel.setText(who + " is typing...");
    }

    private void showAdminUsersDialog(String payload) {
        String[] names = payload.isEmpty() ? new String[0] : payload.split("\\|");

        DefaultListModel<String> model = new DefaultListModel<>();
        for (String n : names) model.addElement(n);

        JList<String> list = new JList<>(model);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFont(new Font("SansSerif", Font.PLAIN, 13));

        JScrollPane sp = new JScrollPane(list);
        sp.setPreferredSize(new Dimension(260, 220));

        JButton removeBtn = new JButton("Remove");
        removeBtn.setEnabled(false);

        list.addListSelectionListener(e -> {
            String selected = list.getSelectedValue();
            removeBtn.setEnabled(selected != null && !selected.equals(adminName));
        });

        removeBtn.addActionListener(e -> {
            String selected = list.getSelectedValue();
            if (selected == null) return;

            int ok = JOptionPane.showConfirmDialog(frame,
                    "Remove " + selected + " from the room?",
                    "Confirm",
                    JOptionPane.YES_NO_OPTION);

            if (ok == JOptionPane.YES_OPTION) {
                out.println("KICK:" + selected);
            }
        });

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        btns.add(removeBtn);

        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.add(new JLabel("Online users (Admin panel):"), BorderLayout.NORTH);
        panel.add(sp, BorderLayout.CENTER);
        panel.add(btns, BorderLayout.SOUTH);

        JOptionPane.showMessageDialog(frame, panel, "Manage Users", JOptionPane.PLAIN_MESSAGE);
    }

    // -------- Sending --------

    private String newMsgId() {
        return Long.toHexString(System.nanoTime()) + "-" + (int)(Math.random() * 100000);
    }

    private void sendMessage() {
        String text = messageField.getText().trim();
        if (text.isEmpty()) return;

        // When user sends, also stop typing state
        if (typingSent) {
            out.println("TYPING:" + username + ":0");
            typingSent = false;
            typingStopTimer.stop();
        }

        String id = newMsgId();

        // show pending bubble immediately with ✓
        addOutgoingBubblePending(id, text);

        // send to server: MSG:<id>:<username>:<text>
        out.println("MSG:" + id + ":" + username + ":" + text);

        messageField.setText("");
    }

    public static void main(String[] args) {
        try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) {}
        SwingUtilities.invokeLater(client::new);
    }
}