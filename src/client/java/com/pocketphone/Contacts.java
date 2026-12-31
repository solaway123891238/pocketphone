package com.pocketphone;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

public final class Contacts {
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("pocketphone-contacts.txt");
	public static final List<String> LIST = load();

	private static List<String> load() {
		try {
			return new ArrayList<>(Files.readAllLines(FILE));
		} catch (Exception e) {
			return new ArrayList<>();
		}
	}

	public static void add(String name) {
		if (!name.matches("[A-Za-z0-9_]{1,16}") || LIST.stream().anyMatch(name::equalsIgnoreCase)) return;
		LIST.add(name);
		LIST.sort(String.CASE_INSENSITIVE_ORDER);
		save();
	}

	public static void remove(String name) {
		LIST.remove(name);
		save();
	}

	private static void save() {
		try {
			Files.write(FILE, LIST);
		} catch (Exception e) {
			e.printStackTrace();
		}
	}
}
