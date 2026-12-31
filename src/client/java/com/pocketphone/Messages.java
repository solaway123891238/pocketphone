package com.pocketphone;

import com.google.gson.Gson;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;

// Every conversation, one to one or group. Saved in config/pocketphone/chats.json.
// Group messages travel as ordinary texts to each member, so old relays and servers still work.
final class Messages {
	static final class Msg {
		String from, text;
		long time;
		// A grey line such as "Missed call", not something anyone typed.
		boolean system, mine;
		String image;

		Msg(String from, String text, boolean mine, boolean system) {
			this.from = from;
			this.text = text;
			this.mine = mine;
			this.system = system;
			time = System.currentTimeMillis();
		}
	}

	static final class Chat {
		String id, name;
		// Who made the group. Only they can add, remove or delete.
		String owner;
		// Group members, including you. Empty for a one to one chat.
		List<String> members = new ArrayList<>();
		List<Msg> lines = new ArrayList<>();
		int unread;
		boolean hide, pin;
		// How many older lines were handed to you when you were added.
		int backlog;

		boolean group() {
			return id.startsWith("#");
		}

		long time() {
			return lines.isEmpty() ? 0 : lines.get(lines.size() - 1).time;
		}
	}

	private static final class Store {
		Map<String, Chat> chats = new HashMap<>();
		Set<String> left = new HashSet<>();
		// Groups you are out of, and whose owner may add you back.
		Map<String, String> removed = new HashMap<>();
		List<Pending> pending = new ArrayList<>();
	}

	// Waiting for that person to come online.
	private record Pending(String to, String chat, String wire, String image) {}
	private static final String PHOTO = "\u0001I1\n";
	private static final String MARK = "\u0001G1";
	private static final int MAX_MEMBERS = 8;
	private static final Store STORE = load();

	private static Store load() {
		try {
			Store store = new Gson().fromJson(Config.read("chats.json"), Store.class);
			if (store != null) {
				// Older saves have no owner. The maker was always listed first.
				for (Chat c : store.chats.values()) if (c.owner == null && !c.members.isEmpty()) c.owner = c.members.get(0);
				return store;
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
		return new Store();
	}

	private static void save() {
		Config.write("chats.json", new Gson().toJson(STORE));
	}

	static String me() {
		return Minecraft.getInstance().getUser().getName();
	}

	static Chat get(String id) {
		return STORE.chats.get(id);
	}

	static List<Chat> list() {
		return STORE.chats.values().stream().sorted(Comparator.<Chat, Boolean>comparing(c -> !c.pin).thenComparing(Comparator.comparingLong(Chat::time).reversed())).toList();
	}

	static int unread() {
		return STORE.chats.values().stream().mapToInt(chat -> chat.unread).sum();
	}

	static Chat direct(String name) {
		return STORE.chats.computeIfAbsent(name.toLowerCase(), id -> {
			Chat chat = new Chat();
			chat.id = id;
			chat.name = name;
			return chat;
		});
	}

	static void read(String id) {
		Chat chat = STORE.chats.get(id);
		if (chat == null || chat.unread == 0) return;
		chat.unread = 0;
		save();
	}

	private static void add(Chat chat, Msg msg) {
		chat.lines.add(msg);
		if (chat.lines.size() > 200) {
			chat.lines.remove(0);
			if (chat.backlog > 0) chat.backlog--;
		}
		save();
	}

	static Chat createGroup(String name, List<String> others) {
		Chat chat = new Chat();
		chat.id = "#" + UUID.randomUUID().toString().substring(0, 8);
		chat.members.add(me());
		chat.owner = me();
		chat.members.addAll(others.subList(0, Math.min(others.size(), MAX_MEMBERS - 1)));
		chat.name = clean(name.isBlank() ? String.join(", ", others) : name, 40);
		STORE.chats.put(chat.id, chat);
		add(chat, new Msg("", "You created the group", false, true));
		return chat;
	}

	static boolean send(String id, String text) {
		Chat chat = STORE.chats.get(id);
		if (chat == null || text.isBlank()) return false;
		text = clean(text.trim(), 300);
		add(chat, new Msg(me(), text, true, false));
		for (String to : chat.group() ? chat.members : List.of(chat.name)) {
			if (!to.equalsIgnoreCase(me())) deliver(new Pending(to, chat.id, chat.group() ? packet(chat, "m", text) : text, null));
		}
		save();
		return true;
	}

	// Shrinks a picture until it fits in one packet, saves it and sends it.
	static boolean sendPicture(String id, java.nio.file.Path from) {
		Chat chat = STORE.chats.get(id);
		if (chat == null) return false;
		try {
			var in = javax.imageio.ImageIO.read(from.toFile());
			byte[] bytes = shrink(in, 23000);
			if (bytes == null) return false;
			Msg msg = new Msg(me(), "Photo", true, false);
			msg.image = store(bytes);
			add(chat, msg);
			for (String to : chat.group() ? chat.members : List.of(chat.name)) {
				if (!to.equalsIgnoreCase(me())) deliver(new Pending(to, chat.id, null, msg.image));
			}
			save();
			return true;
		} catch (Exception e) {
			e.printStackTrace();
			return false;
		}
	}

	// The picture as a JPEG no bigger than the limit, or null.
	private static byte[] shrink(java.awt.image.BufferedImage in, int limit) throws java.io.IOException {
		for (int max = 320; max >= 80; max = max * 3 / 4) {
			double k = Math.min(1, (double) max / Math.max(in.getWidth(), in.getHeight()));
			var small = new java.awt.image.BufferedImage(Math.max(1, (int) (in.getWidth() * k)), Math.max(1, (int) (in.getHeight() * k)), java.awt.image.BufferedImage.TYPE_INT_RGB);
			var g = small.createGraphics();
			g.drawImage(in, 0, 0, small.getWidth(), small.getHeight(), null);
			g.dispose();
			var out = new java.io.ByteArrayOutputStream();
			javax.imageio.ImageIO.write(small, "jpg", out);
			if (out.size() <= limit) return out.toByteArray();
		}
		return null;
	}

	private static String store(byte[] bytes) throws java.io.IOException {
		String name = "chat-" + UUID.randomUUID() + ".jpg";
		java.nio.file.Files.createDirectories(Skin.DIR);
		java.nio.file.Files.write(Skin.DIR.resolve(name), bytes);
		return name;
	}

	private static boolean transmit(Pending p) {
		if (!Phone.online(p.to()) || !Call.reachable(p.to())) return false;
		try {
			byte[] data;
			if (p.image() == null) data = p.wire().getBytes(StandardCharsets.UTF_8);
			else {
				var out = new java.io.ByteArrayOutputStream();
				out.write((PHOTO + (p.chat().startsWith("#") ? p.chat() : "-") + "\n").getBytes(StandardCharsets.UTF_8));
				out.write(java.nio.file.Files.readAllBytes(Skin.DIR.resolve(p.image())));
				data = out.toByteArray();
			}
			Call.send(p.to(), Packet.TEXT, data);
		} catch (java.io.IOException e) {
			// The picture was deleted, so there is nothing left to send.
		}
		return true;
	}

	private static void deliver(Pending p) {
		if (!transmit(p)) {
			STORE.pending.add(p);
			if (STORE.pending.size() > 100) STORE.pending.remove(0);
		}
	}

	static void flush() {
		if (STORE.pending.isEmpty()) return;
		STORE.pending.forEach(p -> Relay.ask(p.to()));
		if (STORE.pending.removeIf(Messages::transmit)) save();
	}

	static boolean waiting(String id) {
		return STORE.pending.stream().anyMatch(p -> p.chat().equals(id));
	}

	static void delete(String id) {
		STORE.chats.remove(id);
		STORE.pending.removeIf(p -> p.chat().equals(id));
		save();
	}

	static void toggle(Chat chat, boolean pin) {
		if (pin) chat.pin = !chat.pin;
		else chat.hide = !chat.hide;
		save();
	}

	private static void receivePicture(String from, byte[] data, String open) {
		int start = PHOTO.length(), end = start;
		while (end < data.length && end < start + 16 && data[end] != '\n') end++;
		if (end >= data.length || data[end] != '\n') return;
		String group = new String(data, start, end - start, StandardCharsets.UTF_8);
		Chat chat = group.equals("-") ? direct(from) : STORE.chats.get(group);
		if (chat == null || chat.group() && !has(chat.members, from)) return;
		byte[] jpg = java.util.Arrays.copyOfRange(data, end + 1, data.length);
		try (var in = javax.imageio.ImageIO.createImageInputStream(new java.io.ByteArrayInputStream(jpg))) {
			var readers = javax.imageio.ImageIO.getImageReaders(in);
			if (!readers.hasNext()) return;
			var reader = readers.next();
			reader.setInput(in);
			if (reader.getWidth(0) > 640 || reader.getHeight(0) > 640) return;
			Msg msg = new Msg(from, "Photo", false, false);
			msg.image = store(jpg);
			boolean showing = chat.id.equals(open);
			if (!showing) chat.unread++;
			add(chat, msg);
			if (!showing && !chat.hide) Notify.add(chat.group() ? chat.name : from, "Sent a photo", chat.id);
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	static void rename(String id, String name) {
		Chat chat = STORE.chats.get(id);
		if (chat == null || !chat.group() || name.isBlank()) return;
		chat.name = clean(name.trim(), 40);
		add(chat, new Msg("", "You renamed the group", false, true));
		for (String to : chat.members) {
			if (!to.equalsIgnoreCase(me())) deliver(new Pending(to, chat.id, packet(chat, "r", chat.name), null));
		}
		save();
	}

	static void leave(String id) {
		Chat chat = STORE.chats.remove(id);
		if (chat == null) return;
		for (String to : chat.members) {
			if (!to.equalsIgnoreCase(me()) && Call.reachable(to)) Call.send(to, Packet.TEXT, packet(chat, "l", "").getBytes(StandardCharsets.UTF_8));
		}
		STORE.left.add(id);
		if (chat.owner != null) STORE.removed.put(id, chat.owner);
		save();
	}

	static boolean owns(Chat chat) {
		return chat != null && chat.group() && me().equalsIgnoreCase(chat.owner);
	}

	static void addMember(String id, String name) {
		Chat chat = STORE.chats.get(id);
		if (!owns(chat) || chat.members.size() >= MAX_MEMBERS || has(chat.members, name)) return;
		// Drop anything old still waiting for them, so it cannot undo this.
		STORE.pending.removeIf(p -> p.chat().equals(id) && p.to().equalsIgnoreCase(name));
		chat.members.add(name);
		add(chat, new Msg("", "You added " + name, false, true));
		tellOthers(chat, "a", name);
		sendHistory(chat, name);
		save();
	}

	static void removeMember(String id, String name) {
		Chat chat = STORE.chats.get(id);
		if (!owns(chat) || name.equalsIgnoreCase(me()) || !has(chat.members, name)) return;
		STORE.pending.removeIf(p -> p.chat().equals(id) && p.to().equalsIgnoreCase(name));
		// They are told too, so this goes out before they leave the list.
		tellOthers(chat, "k", name);
		chat.members.removeIf(name::equalsIgnoreCase);
		add(chat, new Msg("", "You removed " + name, false, true));
	}

	// Deletes the group for everyone in it.
	static void destroy(String id) {
		Chat chat = STORE.chats.get(id);
		if (!owns(chat)) return;
		STORE.pending.removeIf(p -> p.chat().equals(id));
		tellOthers(chat, "d", "");
		STORE.chats.remove(id);
		STORE.left.add(id);
		save();
	}

	private static void tellOthers(Chat chat, String type, String text) {
		for (String to : chat.members) {
			if (!to.equalsIgnoreCase(me())) deliver(new Pending(to, chat.id, packet(chat, type, text), null));
		}
	}

	// What was said before someone joined, split into pieces that each fit in one packet.
	// Only the newest few photos go, because each one needs a packet of its own.
	private static void sendHistory(Chat chat, String to) {
		var entries = new ArrayList<String>();
		int photos = 0;
		for (int i = chat.lines.size() - 1; i >= 0; i--) {
			Msg line = chat.lines.get(i);
			if (line.system) continue;
			var entry = new com.google.gson.JsonObject();
			entry.addProperty("f", line.from);
			entry.addProperty("x", line.text);
			entry.addProperty("t", line.time);
			if (line.image != null && photos < 10) {
				try {
					var in = javax.imageio.ImageIO.read(Skin.DIR.resolve(line.image).toFile());
					byte[] small = in == null ? null : shrink(in, 16000);
					if (small != null) {
						entry.addProperty("i", java.util.Base64.getEncoder().encodeToString(small));
						photos++;
					}
				} catch (java.io.IOException e) {
					// The picture was deleted: the line still goes.
				}
			}
			entries.add(0, entry.toString());
		}
		var piece = new StringBuilder();
		int size = 0;
		for (String entry : entries) {
			int length = entry.getBytes(StandardCharsets.UTF_8).length + 1;
			if (size > 0 && size + length > 23000) {
				sendPiece(chat, to, piece);
				piece.setLength(0);
				size = 0;
			}
			piece.append(size == 0 ? "" : ",").append(entry);
			size += length;
		}
		if (size > 0) sendPiece(chat, to, piece);
	}

	// Four parts only, so phones without this feature ignore it.
	private static void sendPiece(Chat chat, String to, CharSequence entries) {
		deliver(new Pending(to, chat.id, String.join("\n", MARK, chat.id, "h", "[" + entries + "]"), null));
	}

	private static void receiveHistory(Chat chat, String json) {
		try {
			for (var item : com.google.gson.JsonParser.parseString(json).getAsJsonArray()) {
				var entry = item.getAsJsonObject();
				String from = entry.get("f").getAsString();
				if (!from.matches("[A-Za-z0-9_]{1,16}")) continue;
				Msg msg = new Msg(from, clean(entry.get("x").getAsString(), 300), from.equalsIgnoreCase(me()), false);
				msg.time = entry.get("t").getAsLong();
				if (entry.has("i")) {
					byte[] jpg = java.util.Base64.getDecoder().decode(entry.get("i").getAsString());
					if (jpg.length <= 16000 && safePicture(jpg)) msg.image = store(jpg);
				}
				// Older lines go above the "added you" line, in the order they arrive.
				chat.lines.add(Math.min(chat.backlog++, chat.lines.size()), msg);
				if (chat.lines.size() > 200) {
					chat.lines.remove(0);
					chat.backlog--;
				}
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
		save();
		Phone.poke();
	}

	private static boolean safePicture(byte[] jpg) throws java.io.IOException {
		try (var in = javax.imageio.ImageIO.createImageInputStream(new java.io.ByteArrayInputStream(jpg))) {
			var readers = javax.imageio.ImageIO.getImageReaders(in);
			if (!readers.hasNext()) return false;
			var reader = readers.next();
			reader.setInput(in);
			return reader.getWidth(0) <= 640 && reader.getHeight(0) <= 640;
		}
	}

	// For things that are not chat messages but should still wait until the person is online.
	static void post(String to, String about, String wire) {
		deliver(new Pending(to, about, wire, null));
		save();
	}

	static void drop(String about) {
		if (STORE.pending.removeIf(p -> p.chat().equals(about))) save();
	}

	// "chess" is not a group id, so phones without the game ignore these.
	static String chessPacket(String game, String type, String text) {
		return String.join("\n", MARK, "chess", game, type, text);
	}

	private static String packet(Chat chat, String type, String text) {
		return String.join("\n", MARK, chat.id, type, chat.name, String.join(",", chat.members), text);
	}

	// A text that arrived. "open" is the chat on screen right now, which stays read.
	static void receive(String from, byte[] data, String open) {
		String wire = new String(data, StandardCharsets.UTF_8);
		if (Avatars.receive(from, data)) return;
		if (wire.startsWith(PHOTO)) {
			receivePicture(from, data, open);
			return;
		}
		if (wire.startsWith(MARK + "\nchess\n")) {
			String[] part = wire.split("\n", 5);
			if (part.length == 5) Chess.receive(from, part[2], part[3], part[4]);
			return;
		}
		if (wire.startsWith(MARK + "\n")) {
			String[] part = wire.split("\n", 4);
			if (part.length == 4 && part[2].equals("h")) {
				// Only the group's owner can hand over its history.
				Chat group = STORE.chats.get(part[1]);
				if (group != null && group.group() && from.equalsIgnoreCase(group.owner)) receiveHistory(group, part[3]);
				return;
			}
		}
		Chat chat;
		String text = wire;
		if (wire.startsWith(MARK + "\n")) {
			// Everything here comes from another player, so check all of it.
			String[] part = wire.split("\n", 6);
			if (part.length < 6 || !part[1].matches("#[0-9a-f]{8}")) return;
			// The owner can bring back someone who left or was removed.
			if (part[2].equals("a") && part[5].equalsIgnoreCase(me()) && from.equalsIgnoreCase(STORE.removed.get(part[1]))) {
				STORE.left.remove(part[1]);
				STORE.removed.remove(part[1]);
			}
			if (STORE.left.contains(part[1])) return;
			if (part[2].equals("d") || part[2].equals("k")) {
				chat = STORE.chats.get(part[1]);
				if (chat == null || !from.equalsIgnoreCase(chat.owner)) return;
				if (part[2].equals("k") && !part[5].equalsIgnoreCase(me())) {
					if (chat.members.removeIf(part[5]::equalsIgnoreCase)) add(chat, new Msg("", from + " removed " + part[5], false, true));
					return;
				}
				STORE.chats.remove(chat.id);
				STORE.pending.removeIf(p -> p.chat().equals(part[1]));
				STORE.left.add(chat.id);
				if (part[2].equals("k")) STORE.removed.put(chat.id, chat.owner);
				save();
				Notify.add(chat.name, from + (part[2].equals("k") ? " removed you" : " deleted the group"), "");
				return;
			}
			List<String> members = List.of(part[4].split(","));
			if (members.size() > MAX_MEMBERS || members.stream().anyMatch(n -> !n.matches("[A-Za-z0-9_]{1,16}"))) return;
			if (!has(members, from) || !has(members, me())) return;
			chat = STORE.chats.get(part[1]);
			// Once a group is known, only its members may post in it.
			if (chat != null && !has(chat.members, from)) return;
			if (part[2].equals("a")) {
				// Only the owner adds people.
				if (!from.equalsIgnoreCase(chat == null ? members.get(0) : chat.owner) || !has(members, part[5])) return;
				if (chat == null) {
					chat = new Chat();
					chat.id = part[1];
					chat.name = clean(part[3], 40);
					chat.owner = members.get(0);
					chat.members.addAll(members);
					STORE.chats.put(chat.id, chat);
					add(chat, new Msg("", from + " added you", false, true));
					Notify.add(chat.name, from + " added you", chat.id);
				} else if (!has(chat.members, part[5]) && chat.members.size() < MAX_MEMBERS) {
					chat.members.add(part[5]);
					add(chat, new Msg("", from + " added " + part[5], false, true));
				}
				return;
			}
			if (part[2].equals("r")) {
				if (chat == null || part[5].isBlank()) return;
				chat.name = clean(part[5], 40);
				add(chat, new Msg("", from + " renamed the group", false, true));
				return;
			}
			if (part[2].equals("l")) {
				if (chat == null) return;
				chat.members.removeIf(from::equalsIgnoreCase);
				add(chat, new Msg(from, from + " left the group", false, true));
				return;
			}
			if (chat == null) {
				chat = new Chat();
				chat.id = part[1];
				chat.name = clean(part[3], 40);
				chat.owner = members.get(0);
				chat.members.addAll(members);
				STORE.chats.put(chat.id, chat);
			}
			text = part[5];
		} else chat = direct(from);
		text = clean(text, 300);
		if (text.isBlank()) return;
		boolean showing = chat.id.equals(open);
		if (!showing) chat.unread++;
		add(chat, new Msg(from, text, false, false));
		if (!showing && !chat.hide) Notify.add(chat.group() ? chat.name : from, chat.group() ? from + ": " + text : text, chat.id);
	}

	static void missedCall(String from) {
		Chat chat = direct(from);
		chat.unread++;
		add(chat, new Msg(from, "Missed call", false, true));
		Notify.add(from, "Missed call", chat.id);
	}

	private static boolean has(List<String> names, String name) {
		return names.stream().anyMatch(name::equalsIgnoreCase);
	}

	// No control characters or color codes, and not too long.
	private static String clean(String text, int max) {
		String safe = text.replaceAll("[\\p{Cntrl}\u00a7]", " ");
		return safe.length() > max ? safe.substring(0, max) : safe;
	}
}
