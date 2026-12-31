package com.pocketphone;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;

// Profile pictures: an uploaded photo if there is one, otherwise the player's skin head.
final class Avatars {
	private static final String MARK = "\u0001A1\n";
	private static final Map<String, Optional<BufferedImage>> PHOTOS = new HashMap<>();
	// Who already has your current photo, this session.
	private static final Set<String> SENT = new HashSet<>();
	static int version;

	private static Path file(String name) {
		return Skin.DIR.resolve("avatar-" + name.toLowerCase() + ".jpg");
	}

	static BufferedImage photo(String name) {
		if (!name.matches("[A-Za-z0-9_]{1,16}")) return null;
		return PHOTOS.computeIfAbsent(name.toLowerCase(), key -> {
			try {
				return Optional.ofNullable(ImageIO.read(file(key).toFile()));
			} catch (IOException e) {
				return Optional.empty();
			}
		}).orElse(null);
	}

	// Fills a circle. False if there is nothing to show yet.
	static boolean draw(Graphics2D g, String name, int x, int y, int size) {
		BufferedImage photo = photo(name), skin = photo == null ? Skins.get(name) : null;
		if (photo == null && skin == null) return false;
		BufferedImage source = photo;
		if (source == null) {
			// Enlarge the 8 by 8 head with hard edges first, so it stays crisp.
			source = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
			Graphics2D s = source.createGraphics();
			Skins.head(s, skin, 0, 0, 128);
			s.dispose();
		}
		Ui.picture(g, source, x, y, size, size, Ui.corner(size, 0), Config.SHARPNESS);
		return true;
	}

	// Crops your picture to a square and saves it.
	static void setMine(Path from) throws IOException {
		var in = ImageIO.read(from.toFile());
		int side = Math.min(in.getWidth(), in.getHeight()), x = (in.getWidth() - side) / 2, y = (in.getHeight() - side) / 2;
		var out = new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		g.drawImage(in, 0, 0, 256, 256, x, y, x + side, y + side, null);
		g.dispose();
		var bytes = new ByteArrayOutputStream();
		ImageIO.write(out, "jpg", bytes);
		if (bytes.size() > 23000) throw new IOException("Photo too detailed");
		Files.createDirectories(Skin.DIR);
		Files.write(file(Messages.me()), bytes.toByteArray());
		changed();
	}

	static void removeMine() {
		try {
			// An empty file tells others to go back to your skin.
			Files.write(file(Messages.me()), new byte[0]);
		} catch (IOException e) {
			e.printStackTrace();
		}
		changed();
	}

	private static void changed() {
		PHOTOS.clear();
		SENT.clear();
		version++;
		Phone.poke();
	}

	// Sends your photo to contacts who are online and do not have it yet.
	static void share() {
		Path mine = file(Messages.me());
		if (!Files.exists(mine)) return;
		for (String name : Contacts.LIST) {
			if (name.equalsIgnoreCase(Messages.me()) || Privacy.blocked(name) || !Phone.online(name) || !Call.reachable(name)) continue;
			if (!SENT.add(name.toLowerCase())) continue;
			try {
				var data = new ByteArrayOutputStream();
				data.write(MARK.getBytes(StandardCharsets.UTF_8));
				data.write(Files.readAllBytes(mine));
				Call.send(name, Packet.TEXT, data.toByteArray());
			} catch (IOException e) {
				e.printStackTrace();
			}
		}
	}

	// True if this packet was someone's photo.
	static boolean receive(String from, byte[] data) {
		int start = MARK.length();
		if (data.length < start || !new String(data, 0, start, StandardCharsets.UTF_8).equals(MARK)) return false;
		if (!from.matches("[A-Za-z0-9_]{1,16}") || from.equalsIgnoreCase(Messages.me())) return true;
		byte[] jpg = Arrays.copyOfRange(data, start, data.length);
		try {
			if (jpg.length == 0) Files.deleteIfExists(file(from));
			else {
				try (var in = ImageIO.createImageInputStream(new ByteArrayInputStream(jpg))) {
					var readers = ImageIO.getImageReaders(in);
					if (!readers.hasNext()) return true;
					var reader = readers.next();
					reader.setInput(in);
					if (reader.getWidth(0) != 256 || reader.getHeight(0) != 256) return true;
				}
				Files.createDirectories(Skin.DIR);
				Files.write(file(from), jpg);
			}
			PHOTOS.remove(from.toLowerCase());
			version++;
			Phone.poke();
		} catch (IOException e) {
			e.printStackTrace();
		}
		return true;
	}
}
