package com.pocketphone;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;

// Minecraft skins by player name, fetched from Mojang once per session.
final class Skins {
	private static final Map<String, BufferedImage> FOUND = new ConcurrentHashMap<>();
	private static final Set<String> ASKED = ConcurrentHashMap.newKeySet();
	private static final HttpClient HTTP = HttpClient.newHttpClient();

	// Null until it has arrived, or if there is no such account.
	static BufferedImage get(String name) {
		String key = name.toLowerCase();
		if (key.matches("[a-z0-9_]{1,16}") && ASKED.add(key)) {
			Thread thread = new Thread(() -> {
				try {
					var user = JsonParser.parseString(text("https://api.mojang.com/users/profiles/minecraft/" + key)).getAsJsonObject();
					var profile = JsonParser.parseString(text("https://sessionserver.mojang.com/session/minecraft/profile/" + user.get("id").getAsString())).getAsJsonObject();
					String packed = profile.getAsJsonArray("properties").get(0).getAsJsonObject().get("value").getAsString();
					var textures = JsonParser.parseString(new String(Base64.getDecoder().decode(packed))).getAsJsonObject();
					String url = textures.getAsJsonObject("textures").getAsJsonObject("SKIN").get("url").getAsString().replace("http://", "https://");
					BufferedImage skin = ImageIO.read(URI.create(url).toURL());
					if (skin != null && skin.getWidth() == 64) {
						FOUND.put(key, skin);
						Minecraft.getInstance().execute(Phone::poke);
					}
				} catch (Exception e) {
					System.out.println("Pocket Phone: no skin for " + key);
				}
			}, "phone-skin");
			thread.setDaemon(true);
			thread.start();
		}
		return FOUND.get(key);
	}

	private static String text(String url) throws Exception {
		return HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(java.time.Duration.ofSeconds(8)).build(), HttpResponse.BodyHandlers.ofString()).body();
	}

	private static void part(Graphics2D g, BufferedImage s, int sx, int sy, int w, int h, int x, int y, int k) {
		g.drawImage(s, x, y, x + w * k, y + h * k, sx, sy, sx + w, sy + h, null);
	}

	static void head(Graphics2D g, BufferedImage s, int x, int y, int size) {
		g.drawImage(s, x, y, x + size, y + size, 8, 8, 16, 16, null);
		g.drawImage(s, x, y, x + size, y + size, 40, 8, 48, 16, null);
	}

	// The whole player seen from the front, 16k wide and 32k tall.
	static void figure(Graphics2D g, BufferedImage s, int x, int y, int k) {
		boolean old = s.getHeight() == 32;
		head(g, s, x + 4 * k, y, 8 * k);
		part(g, s, 20, 20, 8, 12, x + 4 * k, y + 8 * k, k);
		part(g, s, 44, 20, 4, 12, x, y + 8 * k, k);
		part(g, s, old ? 44 : 36, old ? 20 : 52, 4, 12, x + 12 * k, y + 8 * k, k);
		part(g, s, 4, 20, 4, 12, x + 4 * k, y + 20 * k, k);
		part(g, s, old ? 4 : 20, old ? 20 : 52, 4, 12, x + 8 * k, y + 20 * k, k);
	}
}
