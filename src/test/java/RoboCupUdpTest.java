import static org.junit.jupiter.api.Assertions.*;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Exercises the real UDP client, parser, Jason engine, ASL policy, and shutdown. */
class RoboCupUdpTest {
    @Test @Timeout(30)
    void twoTeamsOfFiveRunIndependentJasonAgents() throws Exception {
        InetAddress localhost = InetAddress.getLoopbackAddress();
        List<Krislet> players = new ArrayList<>();
        List<Thread> clients = new ArrayList<>();
        List<Throwable> failures = java.util.Collections.synchronizedList(new ArrayList<>());
        try (DatagramSocket server = new DatagramSocket(0, localhost)) {
            server.setSoTimeout(10000);
            for (String team : List.of("Alpha", "Beta")) {
                for (int number = 1; number <= 5; number++) {
                    Krislet player = new Krislet(localhost, server.getLocalPort(), team);
                    players.add(player);
                    Thread client = new Thread(() -> {
                        try { player.mainLoop(); } catch (Throwable error) { failures.add(error); }
                    });
                    client.setDaemon(true);
                    clients.add(client);
                    client.start();
                }
            }
            try {
                Map<String, Integer> counts = new HashMap<>();
                List<Integer> ports = new ArrayList<>();
                for (int i = 0; i < 10; i++) {
                    DatagramPacket registration = packet();
                    server.receive(registration);
                    String message = text(registration);
                    assertTrue(message.startsWith("(init "));
                    String team = message.split(" ")[1];
                    int number = counts.merge(team, 1, Integer::sum);
                    char side = team.equals("Alpha") ? 'l' : 'r';
                    ports.add(registration.getPort());
                    send(server, localhost, registration.getPort(),
                         "(init " + side + " " + number + " before_kick_off)");
                }
                assertEquals(Map.of("Alpha", 5, "Beta", 5), counts);
                for (int port : ports) send(server, localhost, port, "(see 0 ((b) 10 0))");
                for (int i = 0; i < 10; i++) assertTrue(receive(server).startsWith("(move "));
                for (int port : ports) {
                    send(server, localhost, port, "(hear 0 referee play_on)");
                    send(server, localhost, port, "(see 1 ((b) 10 0))");
                }
                for (int i = 0; i < 10; i++) assertEquals("(dash 80.0)", receive(server));
                for (int port : ports) send(server, localhost, port, "(hear 2 referee time_over)");
                for (int i = 0; i < 10; i++) assertEquals("(bye)", receive(server));
                for (Thread client : clients) {
                    client.join(2000);
                    assertFalse(client.isAlive());
                }
                assertTrue(failures.isEmpty(), () -> failures.toString());
            } finally {
                for (Krislet player : players) player.close();
            }
        }
    }

    @Test @Timeout(15)
    void playerConnectsReasonsAndDisconnects() throws Exception {
        InetAddress localhost = InetAddress.getLoopbackAddress();
        try (DatagramSocket server = new DatagramSocket(0, localhost)) {
            server.setSoTimeout(5000);
            Krislet player = new Krislet(localhost, server.getLocalPort(), "Integration");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread client = new Thread(() -> {
                try { player.mainLoop(); } catch (Throwable error) { failure.set(error); }
            });
            client.setDaemon(true);
            client.start();
            try {
                DatagramPacket registration = packet();
                server.receive(registration);
                assertTrue(text(registration).startsWith("(init Integration"));
                int clientPort = registration.getPort();
                send(server, localhost, clientPort, "(init l 1 before_kick_off)");
                send(server, localhost, clientPort, "(see 0 ((b) 10 0))");
                assertEquals("(move -50.0 0.0)", receive(server));
                send(server, localhost, clientPort, "(hear 0 referee play_on)");
                send(server, localhost, clientPort, "(see 1 ((b) 10 0))");
                assertEquals("(dash 80.0)", receive(server));
                send(server, localhost, clientPort, "(see 2 ((b) 0.5 0) ((g r) 30 5))");
                assertEquals("(kick 100.0 5.0)", receive(server));
                send(server, localhost, clientPort, "(hear 3 referee time_over)");
                assertEquals("(bye)", receive(server));
                client.join(2000);
                assertFalse(client.isAlive(), "Client receiver must unblock at time_over");
                assertNull(failure.get());
            } finally {
                if (client.isAlive()) player.bye();
                client.join(2000);
            }
        }
    }

    @Test @Timeout(15)
    void playerSurvivesOtherPlayersCoachAndUnknownMessages() throws Exception {
        InetAddress localhost = InetAddress.getLoopbackAddress();
        try (DatagramSocket server = new DatagramSocket(0, localhost)) {
            server.setSoTimeout(5000);
            Krislet player = new Krislet(localhost, server.getLocalPort(), "Listener");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread client = new Thread(() -> {
                try { player.mainLoop(); } catch (Throwable error) { failure.set(error); }
            });
            client.setDaemon(true);
            client.start();
            try {
                DatagramPacket registration = packet();
                server.receive(registration);
                int clientPort = registration.getPort();
                send(server, localhost, clientPort, "(init l 4 play_on)");
                // Messages a real match can send; none of them may stop the player.
                for (String message : List.of(
                        "(hear 5 30 our 2 \"pass\")",
                        "(hear 5 -30 our 2 \"pass\")",
                        "(hear 5 -30 opp)",
                        "(hear 5 self \"hi\")",
                        "(hear 5 online_coach_right \"x\")",
                        "(hear 5 referee)",
                        "(fullstate 5)",
                        "garbage")) {
                    send(server, localhost, clientPort, message);
                }
                send(server, localhost, clientPort, "(see 6 ((b) 10 0))");
                assertEquals("(dash 80.0)", receive(server));
                assertTrue(client.isAlive(), "Player must keep running");
                send(server, localhost, clientPort, "(hear 7 referee time_over)");
                assertEquals("(bye)", receive(server));
                client.join(2000);
                assertNull(failure.get());
            } finally {
                if (client.isAlive()) player.bye();
                client.join(2000);
            }
        }
    }

    private static DatagramPacket packet() { return new DatagramPacket(new byte[4096], 4096); }
    private static String text(DatagramPacket packet) {
        return new String(packet.getData(), 0, packet.getLength(), StandardCharsets.US_ASCII)
            .replace("\0", "");
    }
    private static String receive(DatagramSocket socket) throws Exception {
        DatagramPacket packet = packet();
        socket.receive(packet);
        return text(packet);
    }
    private static void send(DatagramSocket socket, InetAddress host, int port, String message)
            throws Exception {
        byte[] bytes = (message + "\0").getBytes(StandardCharsets.US_ASCII);
        socket.send(new DatagramPacket(bytes, bytes.length, host, port));
    }
}
