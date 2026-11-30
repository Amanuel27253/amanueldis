import java.io.*;
import java.net.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/**
 * Distributed Chat System - Server (Enhanced)
 * ─────────────────────────────────────────────
 * Features:
 *   - Multiple chat rooms  (/join <room>)
 *   - Private messages     (/msg <user> <text>)
 *   - Chat log file        (chat_log.txt)
 *   - Clean disconnect & room management
 */
public class ChatServer {

    private static final int    DEFAULT_PORT = 5000;
    private static final String LOG_FILE     = "chat_log.txt";

    // All connected clients
    private static final CopyOnWriteArrayList<ClientHandler> clients = new CopyOnWriteArrayList<>();

    // Chat rooms: roomName -> list of clients in that room
    private static final ConcurrentHashMap<String, CopyOnWriteArrayList<ClientHandler>> rooms
            = new ConcurrentHashMap<>();

    public static void main(String[] args) throws IOException {
        int port = (args.length > 0) ? Integer.parseInt(args[0]) : DEFAULT_PORT;

        // Create default room
        rooms.put("general", new CopyOnWriteArrayList<>());

        System.out.println("╔══════════════════════════════════════╗");
        System.out.println("║   Distributed Chat Server Started    ║");
        System.out.println("╚══════════════════════════════════════╝");
        System.out.println("  Port     : " + port);
        System.out.println("  Log file : " + LOG_FILE);
        System.out.println("  Rooms    : general (default)");
        System.out.println("  Waiting for clients...\n");

        log("=== SERVER STARTED === Port: " + port);

        ServerSocket serverSocket = new ServerSocket(port);
        while (true) {
            Socket clientSocket = serverSocket.accept();
            ClientHandler handler = new ClientHandler(clientSocket);
            clients.add(handler);
            new Thread(handler).start();
        }
    }

    // ── Broadcast to everyone in a room ──────────────────────────────────
    public static void broadcastToRoom(String message, String room, ClientHandler sender) {
        String timestamp = new SimpleDateFormat("HH:mm:ss").format(new Date());
        String formatted  = "[" + timestamp + "][" + room + "] " + message;
        System.out.println(formatted);
        log(formatted);

        CopyOnWriteArrayList<ClientHandler> roomClients = rooms.get(room);
        if (roomClients != null) {
            for (ClientHandler client : roomClients) {
                client.sendMessage(formatted);
            }
        }
    }

    // ── Send private message between two users ────────────────────────────
    public static boolean sendPrivateMessage(String from, String to, String message, ClientHandler sender) {
        String timestamp = new SimpleDateFormat("HH:mm:ss").format(new Date());
        for (ClientHandler client : clients) {
            if (client.getUsername() != null && client.getUsername().equalsIgnoreCase(to)) {
                client.sendMessage("[" + timestamp + "][PM from " + from + "] " + message);
                sender.sendMessage("[" + timestamp + "][PM to " + to + "] " + message);
                log("[PM] " + from + " -> " + to + ": " + message);
                return true;
            }
        }
        return false;
    }

    // ── Move a client from their current room to a new one ────────────────
    public static void moveClientToRoom(ClientHandler client, String newRoom) {
        String oldRoom = client.getRoom();

        // Remove from old room
        if (oldRoom != null && rooms.containsKey(oldRoom)) {
            rooms.get(oldRoom).remove(client);
            broadcastToRoom("*** " + client.getUsername() + " left this room ***", oldRoom, client);
        }

        // Create new room if needed & add client
        rooms.putIfAbsent(newRoom, new CopyOnWriteArrayList<>());
        rooms.get(newRoom).add(client);
        client.setRoom(newRoom);

        broadcastToRoom("*** " + client.getUsername() + " joined this room! ***", newRoom, client);
        client.sendMessage("SERVER: You are now in room [" + newRoom + "]");
    }

    // ── Remove client on disconnect ───────────────────────────────────────
    public static void removeClient(ClientHandler handler) {
        clients.remove(handler);
        String room = handler.getRoom();
        if (room != null && rooms.containsKey(room)) {
            rooms.get(room).remove(handler);
        }
    }

    // ── Append a line to the log file ─────────────────────────────────────
    private static synchronized void log(String message) {
        try (FileWriter fw = new FileWriter(LOG_FILE, true);
             PrintWriter pw = new PrintWriter(fw)) {
            pw.println(message);
        } catch (IOException e) {
            System.out.println("[!] Log error: " + e.getMessage());
        }
    }

    public static CopyOnWriteArrayList<ClientHandler>                              getAllClients() { return clients; }
    public static ConcurrentHashMap<String, CopyOnWriteArrayList<ClientHandler>>   getRooms()     { return rooms;   }

    // ════════════════════════════════════════════════════════════════════════
    // Inner class: handles ONE connected client in its own thread
    // ════════════════════════════════════════════════════════════════════════
    static class ClientHandler implements Runnable {

        private final Socket socket;
        private PrintWriter  out;
        private BufferedReader in;
        private String username;
        private String currentRoom = "general";

        ClientHandler(Socket socket) { this.socket = socket; }

        @Override
        public void run() {
            try {
                out = new PrintWriter(socket.getOutputStream(), true);
                in  = new BufferedReader(new InputStreamReader(socket.getInputStream()));

                // Ask for username
                out.println("SERVER: Enter your username:");
                username = in.readLine();
                if (username == null || username.isBlank()) username = "User" + socket.getPort();
                username = username.trim();

                // Join default room
                rooms.get("general").add(this);
                System.out.println("  [+] " + username + " connected from " + socket.getInetAddress().getHostAddress());
                broadcastToRoom("*** " + username + " joined! ***", currentRoom, this);
                sendMessage("SERVER: Welcome " + username + "! You are in [general]. Type /help for all commands.");

                String message;
                while ((message = in.readLine()) != null) {
                    message = message.trim();
                    if (message.isEmpty()) continue;

                    if (message.equalsIgnoreCase("/quit") || message.equalsIgnoreCase("/exit")) {
                        break;

                    } else if (message.equalsIgnoreCase("/help")) {
                        sendHelp();

                    } else if (message.equalsIgnoreCase("/users")) {
                        showUsers();

                    } else if (message.equalsIgnoreCase("/rooms")) {
                        showRooms();

                    } else if (message.startsWith("/join ")) {
                        String roomName = message.substring(6).trim().toLowerCase();
                        if (roomName.isEmpty()) sendMessage("SERVER: Usage: /join <roomname>");
                        else                    moveClientToRoom(this, roomName);

                    } else if (message.startsWith("/msg ")) {
                        // /msg <username> <text>
                        String[] parts = message.split(" ", 3);
                        if (parts.length < 3) {
                            sendMessage("SERVER: Usage: /msg <username> <message>");
                        } else {
                            boolean found = sendPrivateMessage(username, parts[1], parts[2], this);
                            if (!found) sendMessage("SERVER: User '" + parts[1] + "' not found or offline.");
                        }

                    } else {
                        broadcastToRoom(username + ": " + message, currentRoom, this);
                    }
                }

            } catch (IOException e) {
                System.out.println("  [!] Error with client " + username + ": " + e.getMessage());
            } finally {
                disconnect();
            }
        }

        private void sendHelp() {
            sendMessage("────── Available Commands ────────────────────────");
            sendMessage("  /join <room>         Join or create a chat room  ");
            sendMessage("  /msg <user> <text>   Send a private message       ");
            sendMessage("  /users               List all online users        ");
            sendMessage("  /rooms               List all active rooms        ");
            sendMessage("  /quit                Disconnect from server       ");
            sendMessage("──────────────────────────────────────────────────");
        }

        private void showUsers() {
            sendMessage("SERVER: Online users (" + getAllClients().size() + "):");
            for (ClientHandler c : getAllClients()) {
                sendMessage("  - " + c.username + "  [room: " + c.currentRoom + "]");
            }
        }

        private void showRooms() {
            sendMessage("SERVER: Active rooms:");
            for (Map.Entry<String, CopyOnWriteArrayList<ClientHandler>> e : getRooms().entrySet()) {
                sendMessage("  - [" + e.getKey() + "]  " + e.getValue().size() + " user(s)");
            }
        }

        private void disconnect() {
            try {
                removeClient(this);
                if (currentRoom != null)
                    broadcastToRoom("*** " + username + " left the chat ***", currentRoom, this);
                if (!socket.isClosed()) socket.close();
                System.out.println("  [-] " + username + " disconnected.");
            } catch (IOException ignored) {}
        }

        public void   sendMessage(String msg) { if (out != null) out.println(msg); }
        public String getUsername()           { return username; }
        public String getRoom()               { return currentRoom; }
        public void   setRoom(String room)    { this.currentRoom = room; }
    }
}
