package com.pocketphone;

import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;

// Do not disturb and blocked players, saved in the phone's config folder.
public final class Privacy {
	public static boolean quiet = Files.exists(Skin.DIR.resolve("dnd.txt"));
	private static final Set<String> BLOCKED = load();

	private static Set<String> load() {
		try {
			return new HashSet<>(Files.readAllLines(Skin.DIR.resolve("blocked.txt")));
		} catch (Exception e) {
			return new HashSet<>();
		}
	}

	public static boolean blocked(String name) {
		return BLOCKED.contains(name.toLowerCase());
	}

	public static void toggleBlock(String name) {
		if (!BLOCKED.remove(name.toLowerCase())) BLOCKED.add(name.toLowerCase());
		try {
			Files.createDirectories(Skin.DIR);
			Files.write(Skin.DIR.resolve("blocked.txt"), BLOCKED);
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	public static void toggleQuiet() {
		quiet = !quiet;
		try {
			Files.createDirectories(Skin.DIR);
			if (quiet) Files.writeString(Skin.DIR.resolve("dnd.txt"), "on");
			else Files.deleteIfExists(Skin.DIR.resolve("dnd.txt"));
		} catch (Exception e) {
			e.printStackTrace();
		}
	}
}
