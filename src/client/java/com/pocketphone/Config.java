package com.pocketphone;

import java.nio.file.Files;

// Settings changed from Mod Menu or the phone, saved in config/pocketphone/.
final class Config {
	static final int DEFAULT_PORT = 24680;
	// Read once at startup: the phone's picture is this many times 180 by 320.
	static final int SHARPNESS = read("quality.txt").equals("high") ? 3 : 2;
	static boolean highQuality = SHARPNESS == 3;
	// Noise suppression for your microphone: 0 off, 1 low, 2 high.
	static volatile int noise = switch (read("noise.txt")) {
		case "off" -> 0;
		case "high" -> 2;
		default -> 1;
	};

	static String noiseName() {
		return new String[] {"Off", "Low", "High"}[noise];
	}

	static void stepNoise() {
		noise = (noise + 1) % 3;
		write("noise.txt", noiseName().toLowerCase(java.util.Locale.ROOT));
	}

	static boolean banners = !read("banners.txt").equals("off");

	// The blocky look: pixel font, square phone and square skin heads.
	static boolean blocky = read("blocky.txt").equals("on");

	static void toggleBlocky() {
		blocky = !blocky;
		write("blocky.txt", blocky ? "on" : "off");
	}

	// How big the cards at the top of the game screen are, as a percent.
	static int bannerSize = savedBannerSize();

	private static int savedBannerSize() {
		try {
			return Math.max(50, Math.min(175, Integer.parseInt(read("banner-size.txt"))));
		} catch (NumberFormatException e) {
			return 100;
		}
	}

	static void stepBannerSize() {
		bannerSize = bannerSize >= 175 ? 50 : bannerSize + 25;
		write("banner-size.txt", String.valueOf(bannerSize));
	}

	// Percent of the largest phone that fits the screen.
	static final int MIN_SIZE = 40;
	static int size = savedSize();

	private static int savedSize() {
		try {
			return Math.max(MIN_SIZE, Math.min(100, Integer.parseInt(read("size.txt"))));
		} catch (NumberFormatException e) {
			return 100;
		}
	}

	static void setSize(double percent) {
		size = (int) Math.max(MIN_SIZE, Math.min(100, Math.round(percent)));
	}

	static void saveSize() {
		write("size.txt", String.valueOf(size));
	}

	// Enter on the slider steps through the sizes.
	static void stepSize() {
		size = size >= 100 ? MIN_SIZE : Math.min(100, size + 10);
		saveSize();
	}

	static String read(String file) {
		try {
			return Files.readString(Skin.DIR.resolve(file)).trim();
		} catch (Exception e) {
			return "";
		}
	}

	static void write(String file, String text) {
		try {
			Files.createDirectories(Skin.DIR);
			Files.writeString(Skin.DIR.resolve(file), text);
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	static String host() {
		String address = read("relay.txt");
		int colon = address.lastIndexOf(':');
		return colon < 0 ? address : address.substring(0, colon);
	}

	static String port() {
		String address = read("relay.txt");
		int colon = address.lastIndexOf(':');
		return colon < 0 ? String.valueOf(DEFAULT_PORT) : address.substring(colon + 1);
	}

	static boolean validPort(String port) {
		return port.matches("\\d{1,5}") && Integer.parseInt(port) >= 1 && Integer.parseInt(port) <= 65535;
	}
}
