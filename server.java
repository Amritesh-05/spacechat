import java.io.*;
import java.net.*;
import java.util.*;

public class server {

    private static class Room {
        final String code;
        final String name;
        final String admin;

        final Set<ClientHandler> clients = new HashSet<>();
        final Map<String, String> msgOwnerById = new HashMap<>(); // msgId -> sender

        Room(String code, String name, String admin) {
            this.code = code;
            this.name = name;
            this.admin = admin;
        }
    }

    private static final Map<String, Room> rooms = new HashMap<>();
    private static final Random random = new Random();

    public static void main(String[] args) {
        System.out.println("Advanced Multi-Room Server Started on port 1234...");

        try (ServerSocket serverSocket = new ServerSocket(1234)) {
            while (true) {
                Socket socket = serverSocket.accept();
                new ClientHandler(socket).start();
            }
        } catch (IOException e) {
            System.out.println("Server error: " + e.getMessage());
        }
    }

    private static String generateRoomCode() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) sb.append(chars.charAt(random.nextInt(chars.length())));
        return sb.toString();
    }

    private static class ClientHandler extends Thread {
        private final Socket socket;
        private PrintWriter out;
        private BufferedReader in;

        private String username = "Anonymous";
        private String roomCode = null;

        ClientHandler(Socket socket) {
            this.socket = socket;
        }

        @Override
        public void run() {
            try {
                in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream()), true);

                String first = in.readLine();
                if (first == null) return;

                if (first.startsWith("CREATE:")) {
                    handleCreate(first);
                    if (roomCode == null) return;
                } else if (first.startsWith("JOIN:")) {
                    handleJoin(first);
                    if (roomCode == null) return;
                } else {
                    out.println("ERROR:Invalid first command");
                    return;
                }

                String line;
                while ((line = in.readLine()) != null) {

                    if (line.startsWith("MSG:")) {
                        // Client -> Server: MSG:<id>:<username>:<text>
                        String[] p = line.split(":", 4);
                        if (p.length < 4) continue;

                        String msgId = p[1].trim();
                        String sender = p[2].trim();
                        String text = p[3];

                        Room r = getRoom();
                        if (r != null) {
                            synchronized (rooms) {
                                // keep last ~300 ids per room (simple memory cap)
                                if (r.msgOwnerById.size() > 300) {
                                    Iterator<String> it = r.msgOwnerById.keySet().iterator();
                                    if (it.hasNext()) { it.next(); it.remove(); }
                                }
                                r.msgOwnerById.put(msgId, sender);
                            }
                        }

                        long ts = System.currentTimeMillis();
                        broadcastToRoom(roomCode, "MSG:" + ts + ":" + msgId + ":" + sender + ":" + text);

                    } else if (line.startsWith("TYPING:")) {
                        broadcastToRoom(roomCode, line);

                    } else if (line.equals("LIST")) {
                        sendUserList();

                    } else if (line.startsWith("KICK:")) {
                        handleKick(line);

                    } else if (line.equals("END")) {
                        handleEndRoom();

                    } else if (line.startsWith("REACT:")) {
                        // Client -> Server: REACT:<msgId>:<emoji>:<by>
                        // We'll accept and broadcast
                        String[] p = line.split(":", 4);
                        if (p.length < 4) continue;
                        String msgId = p[1].trim();
                        String emoji = p[2].trim();
                        String by = p[3].trim();
                        if (msgId.isEmpty() || emoji.isEmpty() || by.isEmpty()) continue;

                        broadcastToRoom(roomCode, "REACT:" + msgId + ":" + emoji + ":" + by);

                    } else if (line.startsWith("DELETE:")) {
                        // Client -> Server: DELETE:<msgId>:<by>
                        String[] p = line.split(":", 3);
                        if (p.length < 3) continue;
                        String msgId = p[1].trim();
                        String by = p[2].trim();
                        handleDelete(msgId, by);
                    }
                }

            } catch (IOException ignored) {
            } finally {
                leaveRoomAndCleanup();
                try { socket.close(); } catch (IOException ignored) {}
            }
        }

        private Room getRoom() {
            synchronized (rooms) { return rooms.get(roomCode); }
        }

        private void handleCreate(String cmd) {
            String[] parts = cmd.split(":", 3);
            if (parts.length < 3) { out.println("ERROR:Bad CREATE format"); return; }

            String rName = safe(parts[1]);
            String uName = safe(parts[2]);
            if (rName.isEmpty()) rName = "My Room";
            if (!uName.isEmpty()) username = uName;

            String code;
            synchronized (rooms) {
                do { code = generateRoomCode(); } while (rooms.containsKey(code));
                Room room = new Room(code, rName, username);
                rooms.put(code, room);
                room.clients.add(this);
                roomCode = code;
            }

            out.println("CREATED:" + roomCode + ":" + rName + ":" + username);
            broadcastToRoom(roomCode, "NOTIF:" + username + " created the room.");
            broadcastUserCount(roomCode);
        }

        private void handleJoin(String cmd) {
            String[] parts = cmd.split(":", 3);
            if (parts.length < 3) { out.println("ERROR:Bad JOIN format"); return; }

            String code = safe(parts[1]).toUpperCase();
            String uName = safe(parts[2]);
            if (!uName.isEmpty()) username = uName;

            Room room;
            synchronized (rooms) {
                room = rooms.get(code);
                if (room == null) {
                    out.println("ERROR:Room not found");
                    return;
                }
                room.clients.add(this);
                roomCode = code;
            }

            out.println("JOINED:" + room.code + ":" + room.name + ":" + room.admin);
            broadcastToRoom(roomCode, "NOTIF:" + username + " joined the room.");
            broadcastUserCount(roomCode);
        }

        private void sendUserList() {
            Room room;
            synchronized (rooms) {
                room = rooms.get(roomCode);
                if (room == null) return;

                StringBuilder sb = new StringBuilder("USERS:");
                boolean first = true;
                for (ClientHandler ch : room.clients) {
                    if (!first) sb.append("|");
                    sb.append(ch.username);
                    first = false;
                }
                out.println(sb.toString());
            }
        }

        private void handleKick(String cmd) {
            Room room;
            synchronized (rooms) {
                room = rooms.get(roomCode);
                if (room == null) return;

                if (!username.equals(room.admin)) {
                    out.println("ERROR:Only admin can remove users");
                    return;
                }

                String[] parts = cmd.split(":", 2);
                if (parts.length < 2) return;

                String target = safe(parts[1]);
                if (target.isEmpty()) return;
                if (target.equals(room.admin)) {
                    out.println("ERROR:Admin cannot remove self");
                    return;
                }

                ClientHandler targetClient = null;
                for (ClientHandler ch : room.clients) {
                    if (ch.username.equals(target)) { targetClient = ch; break; }
                }

                if (targetClient == null) {
                    out.println("ERROR:User not found");
                    return;
                }

                targetClient.out.println("KICKED:You were removed by admin.");
                try { targetClient.socket.close(); } catch (IOException ignored) {}

                broadcastToRoom(roomCode, "NOTIF:" + target + " was removed by admin.");
                broadcastUserCount(roomCode);
            }
        }

        private void handleDelete(String msgId, String by) {
            Room room;
            synchronized (rooms) {
                room = rooms.get(roomCode);
                if (room == null) return;

                String owner = room.msgOwnerById.get(msgId);
                boolean isAdmin = by.equals(room.admin);

                if (owner == null) {
                    out.println("ERROR:Message not found");
                    return;
                }
                if (!isAdmin && !by.equals(owner)) {
                    out.println("ERROR:You can delete only your messages");
                    return;
                }

                // Broadcast delete to room
                broadcastToRoom(roomCode, "DEL:" + msgId + ":" + by);
            }
        }

        private void handleEndRoom() {
            Room room;
            synchronized (rooms) {
                room = rooms.get(roomCode);
                if (room == null) return;

                if (!username.equals(room.admin)) {
                    out.println("ERROR:Only admin can end the room");
                    return;
                }

                for (ClientHandler ch : new ArrayList<>(room.clients)) {
                    ch.out.println("ENDED:Room ended by admin.");
                    try { ch.socket.close(); } catch (IOException ignored) {}
                }

                rooms.remove(roomCode);
            }
        }

        private String safe(String s) { return s == null ? "" : s.trim(); }

        private void leaveRoomAndCleanup() {
            if (roomCode == null) return;

            Room room;
            boolean roomDeleted = false;

            synchronized (rooms) {
                room = rooms.get(roomCode);
                if (room != null) {
                    room.clients.remove(this);
                    if (room.clients.isEmpty()) {
                        rooms.remove(roomCode);
                        roomDeleted = true;
                    }
                }
            }

            if (!roomDeleted && room != null) {
                broadcastToRoom(roomCode, "NOTIF:" + username + " left the room.");
                broadcastUserCount(roomCode);
            }

            roomCode = null;
        }
    }

    private static void broadcastToRoom(String code, String msg) {
        Room room;
        synchronized (rooms) {
            room = rooms.get(code);
            if (room == null) return;
            for (ClientHandler ch : new ArrayList<>(room.clients)) {
                ch.out.println(msg);
            }
        }
    }

    private static void broadcastUserCount(String code) {
        Room room;
        synchronized (rooms) {
            room = rooms.get(code);
            if (room == null) return;
            int count = room.clients.size();
            for (ClientHandler ch : new ArrayList<>(room.clients)) {
                ch.out.println("USER_COUNT:" + count);
            }
        }
    }
}