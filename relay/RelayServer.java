import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

// Pocket Phone relay. Run with:  java RelayServer.java 24680
// Optional: put allowed player names, one per line, in allowed.txt next to it.
public class RelayServer {
	static final byte RING = 0, RING_VIDEO = 1, ACCEPT = 2, END = 3, AUDIO = 4, VIDEO = 5, TEXT = 6, WHO = 100, PING = 101;
	static final int MAX_DATA = 24000, MAX_CLIENTS = 200;
	static final Map<String, Client> CLIENTS = new ConcurrentHashMap<>();
	static final Semaphore SLOTS = new Semaphore(MAX_CLIENTS);
	static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

	record Frame(String peer, byte kind, byte[] data) {}

	public static void main(String[] args) throws Exception {
		int port = args.length > 0 ? Integer.parseInt(args[0]) : 24680;
		try (ServerSocket server = new ServerSocket(port)) {
			System.out.println("Pocket Phone relay listening on port " + port);
			while (true) {
				Socket socket = server.accept();
				if (!SLOTS.tryAcquire()) {
					socket.close();
					continue;
				}
				Thread.ofVirtual().start(() -> {
					try {
						new Client(socket).run();
					} finally {
						SLOTS.release();
					}
				});
			}
		}
	}

	// Asks Mojang whether this player really is who they say they are.
	static String verify(String name, String serverId) throws Exception {
		if (!name.matches("[A-Za-z0-9_]{1,16}")) return null;
		URI url = URI.create("https://sessionserver.mojang.com/session/minecraft/hasJoined?username=" + name + "&serverId=" + serverId);
		var response = HTTP.send(HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(8)).build(), HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() != 200) return null;
		Matcher found = Pattern.compile("\"name\"\\s*:\\s*\"([A-Za-z0-9_]{1,16})\"").matcher(response.body());
		return found.find() ? found.group(1) : null;
	}

	static boolean allowed(String name) {
		Path file = Path.of("allowed.txt");
		if (!Files.exists(file)) return true;
		try {
			return Files.readAllLines(file).stream().anyMatch(line -> line.trim().equalsIgnoreCase(name));
		} catch (IOException e) {
			return false;
		}
	}

	static String hash(String text) throws Exception {
		return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-1").digest(text.getBytes(StandardCharsets.UTF_8)));
	}

	static final class Client {
		final Socket socket;
		final BlockingQueue<Frame> out = new LinkedBlockingQueue<>(300);
		volatile String name, partner;

		Client(Socket socket) {
			this.socket = socket;
		}

		void put(Frame frame) {
			// A slow connection loses sound and pictures first, never hang-ups.
			if ((frame.kind() == AUDIO || frame.kind() == VIDEO) && out.size() > 40) return;
			// Only the newest picture from each person waits, so a slow connection skips instead of lagging.
			if (frame.kind() == VIDEO) out.removeIf(f -> f.kind() == VIDEO && f.peer().equals(frame.peer()));
			if (!out.offer(frame)) close();
		}

		void close() {
			try {
				socket.close();
			} catch (IOException ignored) {
			}
		}

		void run() {
			Thread writer = null;
			try (socket) {
				socket.setSoTimeout(15000);
				socket.setTcpNoDelay(true);
				var in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
				var send = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
				String nonce = UUID.randomUUID().toString();
				send.writeUTF(nonce);
				send.flush();
				String claimed = in.readUTF(), theirs = in.readUTF();
				String real = verify(claimed, hash("pocketphone:" + nonce + theirs));
				if (real == null || !allowed(real)) {
					send.writeUTF(real == null ? "Could not check your account" : "You are not on the list");
					send.flush();
					return;
				}
				send.writeUTF("OK");
				send.flush();
				name = real;
				Client old = CLIENTS.put(real.toLowerCase(Locale.ROOT), this);
				if (old != null) old.close();
				System.out.println(real + " connected");
				writer = Thread.ofVirtual().start(() -> {
					try {
						while (true) {
							Frame f = out.take();
							send.writeUTF(f.peer());
							send.writeByte(f.kind());
							send.writeInt(f.data().length);
							send.write(f.data());
							if (out.isEmpty()) send.flush();
						}
					} catch (Exception e) {
						close();
					}
				});
				// The phone pings every 20 seconds, so a silent minute means it is gone.
				socket.setSoTimeout(60000);
				while (true) {
					String peer = in.readUTF();
					byte kind = in.readByte();
					int length = in.readInt();
					if (length < 0 || length > MAX_DATA) break;
					byte[] data = in.readNBytes(length);
					if (data.length != length) break;
					route(peer, kind, data);
				}
			} catch (Exception ignored) {
				// A dropped connection ends up here.
			} finally {
				if (writer != null) writer.interrupt();
				if (name != null && CLIENTS.remove(name.toLowerCase(Locale.ROOT), this)) {
					Client other = partner == null ? null : CLIENTS.get(partner);
					if (other != null) other.put(new Frame(name, END, new byte[0]));
					System.out.println(name + " left");
				}
			}
		}

		void route(String peer, byte kind, byte[] data) {
			if (kind == PING) {
				put(new Frame("", PING, new byte[0]));
				return;
			}
			String key = peer.toLowerCase(Locale.ROOT);
			Client to = CLIENTS.get(key);
			if (kind == WHO) {
				put(new Frame(peer, WHO, new byte[] {(byte) (to != null ? 1 : 0)}));
				return;
			}
			if (kind < RING || kind > TEXT) return;
			if (to == null || to == this) {
				put(new Frame(peer, END, new byte[0]));
				return;
			}
			if (kind == RING || kind == RING_VIDEO || kind == ACCEPT) partner = key;
			to.put(new Frame(name, kind, data));
		}
	}
}
