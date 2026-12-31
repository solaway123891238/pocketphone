package com.pocketphone;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

// How loud voices and soundboards are, for everyone and for each person. 100 is normal, 200 is double.
final class Volume {
	static final int VOICE = 0, BOARD = 1, MOST = 200;
	// The entry for everyone has an empty name.
	private static final Map<String, int[]> SET = load();
	// Whose sliders are on screen, or empty for the general ones.
	static String target = "";
	// Where the two sliders were last drawn, and which one is being dragged.
	static final Rectangle[] SLIDERS = new Rectangle[2];
	static int dragging = -1;

	private static Map<String, int[]> load() {
		try {
			Map<String, int[]> found = new Gson().fromJson(Config.read("volumes.json"), new TypeToken<LinkedHashMap<String, int[]>>() {}.getType());
			if (found != null) return found;
		} catch (Exception e) {
			e.printStackTrace();
		}
		return new LinkedHashMap<>();
	}

	static void save() {
		Config.write("volumes.json", new Gson().toJson(SET));
	}

	static int get(String name, int kind) {
		int[] found = SET.get(name.toLowerCase());
		return found == null || found.length != 2 ? 100 : Math.max(0, Math.min(MOST, found[kind]));
	}

	static void set(int kind, int value) {
		int[] both = {get(target, VOICE), get(target, BOARD)};
		both[kind] = Math.max(0, Math.min(MOST, value));
		SET.put(target.toLowerCase(), both);
	}

	// The general setting and the person's own, together. 1 is normal.
	static double gain(String name, int kind) {
		return get("", kind) / 100.0 * get(name, kind) / 100.0;
	}

	static byte[] apply(byte[] sound, double gain) {
		if (sound == null || gain == 1) return sound;
		byte[] out = new byte[sound.length & ~1];
		for (int i = 0; i < out.length; i += 2) Voice.put(out, i, (int) Math.round(Voice.sample(sound, i) * gain));
		return out;
	}

	static int kind(String label) {
		return label.equals("Voice volume") ? VOICE : label.equals("Soundboard volume") ? BOARD : -1;
	}

	// Contacts, and anyone in the call you are on.
	static List<String> people() {
		var names = new LinkedHashSet<String>();
		if (Call.state != Call.State.IDLE && !Call.demo) {
			if (Call.group()) names.addAll(Call.MEMBERS);
			else names.add(Call.peer);
		}
		for (String name : Contacts.LIST) if (names.stream().noneMatch(name::equalsIgnoreCase)) names.add(name);
		return new ArrayList<>(names);
	}

	static void rows(List<Phone.Row> rows) {
		for (String label : new String[] {"Voice volume", "Soundboard volume"}) {
			int kind = kind(label);
			// Enter steps up, then starts again from silent.
			rows.add(new Phone.Row(label, Screens.GREY, () -> {
				set(kind, get(target, kind) >= MOST ? 0 : get(target, kind) + 25);
				save();
			}));
		}
		if (!target.isEmpty()) return;
		for (String name : people()) {
			rows.add(new Phone.Row(name, Screens.GREY, () -> {
				target = name;
				Phone.go("Volume");
			}));
		}
	}
}
