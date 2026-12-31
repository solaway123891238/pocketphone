package com.pocketphone;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import net.fabricmc.loader.api.FabricLoader;

// Your settings and pictures, from .minecraft/config/pocketphone/. Reloaded each time the phone opens.
public final class Skin {
	public static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("pocketphone");
	public static final int BLACK = 0x1C1C1E;
	// Built-in backgrounds: name, top color, bottom color.
	public static final String[] PRESETS = {"Night", "Sunset", "Ocean", "Forest", "Black", "Snow", "Desert", "Aurora", "Stars", "Bubbles", "Rain"};
	private static final int[][] SHADES = {{0x0B1033, 0x3B4A7A}, {0x3A1C71, 0xF2995C}, {0x021B44, 0x1E88A8}, {0x06210F, 0x3F7D4A}, {0x000000, 0x000000}, {0x5E7A99, 0xC9DDEF}, {0x7A3E1D, 0xD9A55B}, {0x040B1F, 0x0C2B3A}, {0x02030F, 0x151B3D}, {0x032A4A, 0x0E6B8C}, {0x111A28, 0x34465C}};
	public static BufferedImage background;
	public static String backgroundName = "Night";
	public static int caseColor = BLACK;
	static Backdrop.Gif gif;
	private static String gifKey = "";

	static boolean animated() {
		return gif != null || background == null && Backdrop.EFFECTS.contains(backgroundName);
	}

	// Empty means the computer's default microphone.
	public static volatile String mic = "";

	public static void load() {
		try {
			Files.createDirectories(DIR);
		} catch (Exception e) {
			e.printStackTrace();
		}
		try {
			caseColor = Integer.parseInt(read("case-color.txt"), 16);
		} catch (Exception e) {
			caseColor = BLACK;
		}
		mic = read("mic.txt");
		String chosen = read("background.txt");
		// A picture called "background" is still used if nothing has been picked.
		if (chosen.isEmpty()) {
			chosen = pictures().stream().filter(name -> name.startsWith("background.")).findFirst().orElse("Night");
		}
		use(chosen);
	}

	public static void setCaseColor(int color) {
		caseColor = color;
		write("case-color.txt", Integer.toHexString(color));
	}

	public static void setBackground(String name) {
		use(name);
		write("background.txt", name);
	}

	public static void setMic(String name) {
		mic = name;
		write("mic.txt", name);
	}

	public static int[] shades() {
		for (int i = 0; i < PRESETS.length; i++) {
			if (PRESETS[i].equals(backgroundName)) return SHADES[i];
		}
		return SHADES[0];
	}

	// Picture files the player has put in the folder.
	public static List<String> pictures() {
		try (var files = Files.list(DIR)) {
			return new ArrayList<>(files.filter(Files::isRegularFile).map(file -> file.getFileName().toString())
					.filter(name -> !name.startsWith("chat-") && !name.startsWith("avatar-") && name.toLowerCase().matches(".*[.](png|jpg|jpeg|gif|mp4|mov|webm)")).sorted().toList());
		} catch (Exception e) {
			return new ArrayList<>();
		}
	}

	// Deletes an uploaded picture and goes back to the default if it was in use.
	static void removePicture(String name) {
		try {
			Files.deleteIfExists(DIR.resolve(name));
			if (name.equals(backgroundName)) setBackground("Night");
		} catch (Exception e) {
			e.printStackTrace();
		}
		Phone.refresh();
	}

	private static void use(String name) {
		backgroundName = name;
		background = null;
		if (!pictures().contains(name)) {
			gif = null;
			gifKey = "";
			return;
		}
		if (name.toLowerCase().matches(Media.VIDEO)) {
			try {
				String key = name + Files.getLastModifiedTime(DIR.resolve(name));
				if (key.equals(gifKey) && gif != null) {
					background = gif.at(0);
					return;
				}
				gif = null;
				gifKey = key;
				Media.background(DIR.resolve(name), (180 - 16) * 2, (320 - 16) * 2, video -> {
					if (!key.equals(gifKey)) return;
					gif = video;
					background = video.at(0);
					Phone.poke();
				});
			} catch (Exception e) {
				e.printStackTrace();
			}
			return;
		}
		try {
			background = ImageIO.read(DIR.resolve(name).toFile());
			// Only decode a GIF again when the file has changed.
			String key = name + Files.getLastModifiedTime(DIR.resolve(name));
			if (!key.equals(gifKey)) {
				gif = null;
				gifKey = key;
				if (name.toLowerCase().endsWith(".gif")) gif = Backdrop.gif(DIR.resolve(name), (180 - 16) * Config.SHARPNESS, (320 - 16) * Config.SHARPNESS);
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	private static String read(String file) {
		try {
			return Files.readString(DIR.resolve(file)).trim();
		} catch (Exception e) {
			return "";
		}
	}

	private static void write(String file, String text) {
		try {
			Files.createDirectories(DIR);
			Files.writeString(DIR.resolve(file), text);
		} catch (Exception e) {
			e.printStackTrace();
		}
	}
}
