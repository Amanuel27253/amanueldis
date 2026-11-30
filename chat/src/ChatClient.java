import java.io.*;
import java.net.*;
import java.util.Scanner;

/**
 * Distributed Chat System - Client (Enhanced)
 * ─────────────────────────────────────────────
 * Features:
 *   - Auto-reconnect if server goes down (retries every 3 seconds)
 *   - Auto username login (pass as 3rd argument)
 *   - Supports all server commands: /join /msg /users /rooms /quit
 *
 * Usage: java -cp bin ChatClient [host] [port] [username]
 */
public class ChatClient {

    private static final String DEFAULT_HOST       = "localhost";
    private static final int    DEFAULT_PORT       = 5000;
    private static final int    RECONNECT_DELAY_MS = 3000;

    // Shared flag between main thread and reader thread (array trick for lambda access)
    private static final boolean[] connected      = { false };
    private static volatile boolean intentionalQuit = false;

    public static void main(String[] args) {
        String host     = (args.length > 0) ? args[0] : DEFAULT_HOST;
        int    port     = (args.length > 1) ? Integer.parseInt(args[1]) : DEFAULT_PORT;
        String autoName = (args.length > 2) ? args[2] : null;

        System.out.println("╔══════════════════════════════════════╗");
        System.out.println("║     Distributed Chat Client          ║");
        System.out.println("╚══════════════════════════════════════╝");
        System.out.println("  Server : " + host + ":" + port);
        if (autoName != null) System.out.println("  User   : " + autoName);
        System.out.println("");

        Scanner scanner = new Scanner(System.in);

        // ── Auto-reconnect loop ──────────────────────────────────────────
        while (!intentionalQuit) {
            System.out.println("  Connecting...");
            try (Socket socket = new Socket(host, port)) {

                PrintWriter    out = new PrintWriter(socket.getOutputStream(), true);
                BufferedReader in  = new BufferedReader(new InputStreamReader(socket.getInputStream()));

                System.out.println("  Connected! Type /help for commands.\n");
                connected[0] = true;

                // ── Reader thread: print everything the server sends ─────
                Thread reader = new Thread(() -> {
                    try {
                        String line;
                        while (connected[0] && (line = in.readLine()) != null) {
                            System.out.println(line);
                            // Auto-send username when server asks for it
                            if (line.contains("Enter your username") && autoName != null) {
                                out.println(autoName);
                                System.out.println("  (Logged in as: " + autoName + ")");
                            }
                        }
                    } catch (IOException e) {
                        if (connected[0] && !intentionalQuit) {
                            System.out.println("\n[!] Lost connection to server.");
                        }
                    } finally {
                        connected[0] = false;
                    }
                });
                reader.setDaemon(true);
                reader.start();

                // ── Main thread: read keyboard input and send to server ──
                while (connected[0] && scanner.hasNextLine()) {
                    String line = scanner.nextLine();
                    if (!connected[0]) break;

                    out.println(line);

                    if (line.equalsIgnoreCase("/quit") || line.equalsIgnoreCase("/exit")) {
                        intentionalQuit = true;
                        connected[0]    = false;
                        break;
                    }
                }

            } catch (ConnectException e) {
                if (!intentionalQuit) {
                    System.out.println("[!] Server not available. Retrying in " + (RECONNECT_DELAY_MS / 1000) + "s...");
                    sleep(RECONNECT_DELAY_MS);
                }
            } catch (IOException e) {
                if (!intentionalQuit) {
                    System.out.println("[!] Disconnected. Retrying in " + (RECONNECT_DELAY_MS / 1000) + "s...");
                    sleep(RECONNECT_DELAY_MS);
                }
            }
        }

        System.out.println("\nDisconnected. Goodbye!");
    }

    private static void sleep(int ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
