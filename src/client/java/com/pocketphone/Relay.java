package com.pocketphone;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;

// The optional connection that lets phones on different servers reach each other.
// The address is in config/pocketphone/relay.txt, for example 203.0.113.5:24680
public final class Relay {
	private static final byte WHO = 100, PING = 101;
	private record Frame(String peer, byte kind, byte[] data) {}
	private static final BlockingQueue<Frame> OUT = new LinkedBlockingQueue<>(300);
	private static final Set<String> ONLINE = ConcurrentHashMap.newKeySet();
	private static volatile Socket socket;
	private static volatile boolean ready, busy;
	public static volatile String status = "off";
	private static long retryAt;

	public static boolean ready() {
		return ready;
	}

	public static String address() {
		try {
			return Files.readString(Skin.DIR.resolve("relay.txt")).trim();
		} catch (Exception e) {
			return "";
		}
	}

	public static boolean online(String name) {
		return ready && ONLINE.contains(name.toLowerCase());
	}

	public static void send(String to, byte kind, byte[] data) {
		if ((kind == Packet.AUDIO || kind == Packet.VIDEO) && OUT.size() > 40) return;
		// An older picture that has not left yet is out of date, so replace it.
		if (kind == Packet.VIDEO) OUT.removeIf(f -> f.kind() == Packet.VIDEO && f.peer().equals(to));
		OUT.offer(new Frame(to, kind, data));
	}

	public static void ask(String name) {
		if (ready) send(name, WHO, new byte[0]);
	}

	// Called every tick while you are in a world.
	public static void tick(Minecraft mc) {
		if (busy || System.currentTimeMillis() < retryAt) return;
		retryAt = System.currentTimeMillis() + 5000;
		String address = address();
		if (address.isEmpty()) {
			status = "off";
			return;
		}
		busy = true;
		var user = mc.getUser();
		String name = user.getName(), token = user.getAccessToken();
		UUID id = user.getProfileId();
		status = "connecting";
		Thread thread = new Thread(() -> run(address, name, id, token), "phone-relay");
		thread.setDaemon(true);
		thread.start();
	}

	public static void close() {
		retryAt = 0;
		Socket s = socket;
		if (s == null) return;
		try {
			// Give a last "hang up" a moment to leave.
			for (int i = 0; i < 20 && !OUT.isEmpty(); i++) Thread.sleep(5);
			s.close();
		} catch (Exception ignored) {
			// Already closed.
		}
	}

	private static void run(String address, String name, UUID id, String token) {
		Thread writer = null;
		try (Socket s = new Socket()) {
			socket = s;
			int colon = address.lastIndexOf(':');
			String host = colon < 0 ? address : address.substring(0, colon);
			int port = colon < 0 ? 24680 : Integer.parseInt(address.substring(colon + 1));
			s.connect(new InetSocketAddress(host, port), 8000);
			s.setSoTimeout(20000);
			s.setTcpNoDelay(true);
			var in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
			var out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
			String theirs = in.readUTF(), mine = UUID.randomUUID().toString();
			// Your login token goes to Mojang only, never to the relay. Hashing our own text into the
			// id stops a dishonest relay from using it to join a Minecraft server as you.
			String serverId = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-1")
					.digest(("pocketphone:" + theirs + mine).getBytes(StandardCharsets.UTF_8)));
			join(token, id, serverId);
			out.writeUTF(name);
			out.writeUTF(mine);
			out.flush();
			String answer = in.readUTF();
			if (!answer.equals("OK")) {
				status = answer;
				return;
			}
			OUT.clear();
			ready = true;
			status = "connected";
			s.setSoTimeout(60000);
			writer = new Thread(() -> {
				try {
					while (!s.isClosed()) {
						Frame f = OUT.poll(20, TimeUnit.SECONDS);
						if (f == null) f = new Frame("", PING, new byte[0]);
						out.writeUTF(f.peer());
						out.writeByte(f.kind());
						out.writeInt(f.data().length);
						out.write(f.data());
						out.flush();
					}
				} catch (Exception ignored) {
					// The reading side notices and reconnects.
					try {
						s.close();
					} catch (Exception alsoIgnored) {
					}
				}
			}, "phone-relay-send");
			writer.setDaemon(true);
			writer.start();
			while (true) {
				String peer = in.readUTF();
				byte kind = in.readByte();
				int length = in.readInt();
				if (length < 0 || length > 24000) break;
				byte[] data = in.readNBytes(length);
				if (data.length != length) break;
				if (kind == WHO) {
					if (length == 1 && data[0] == 1) ONLINE.add(peer.toLowerCase());
					else ONLINE.remove(peer.toLowerCase());
				} else if (kind != PING) {
					// Anything but a hang-up proves they are on the relay.
					if (kind != Packet.END) ONLINE.add(peer.toLowerCase());
					Minecraft mc = Minecraft.getInstance();
					mc.execute(() -> {
						// A hang-up counts even while you are between servers.
						if (mc.player != null || kind == Packet.END) Call.receive(new Packet(peer, kind, data));
					});
				}
			}
		} catch (Exception e) {
			status = "can't connect";
			System.out.println("Pocket Phone relay: " + e);
		} finally {
			if (writer != null) writer.interrupt();
			boolean dropped = ready;
			ready = false;
			socket = null;
			ONLINE.clear();
			OUT.clear();
			if (dropped) {
				status = "disconnected";
				Minecraft.getInstance().execute(Call::reset);
			}
			busy = false;
		}
	}

	private static void join(String token, UUID id, String serverId) throws Exception {
		var body = new com.google.gson.JsonObject();
		body.addProperty("accessToken", token);
		body.addProperty("selectedProfile", id.toString().replace("-", ""));
		body.addProperty("serverId", serverId);
		var request = HttpRequest.newBuilder(URI.create("https://sessionserver.mojang.com/session/minecraft/join"))
				.timeout(Duration.ofSeconds(8)).header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
		var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding());
		if (response.statusCode() / 100 != 2) throw new IllegalStateException("Mojang refused the login: " + response.statusCode());
	}
}
