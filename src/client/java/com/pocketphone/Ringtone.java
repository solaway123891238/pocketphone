package com.pocketphone;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;

// The sound of an incoming call. Empty means the built-in bell.
final class Ringtone {
	static String chosen = Config.read("ringtone.txt");
	private static Clip clip;
	private static long previewUntil, nextBell;

	static List<String> files() {
		try (var files = Files.list(Skin.DIR)) {
			return new ArrayList<>(files.map(f -> f.getFileName().toString())
					.filter(n -> n.toLowerCase().matches(".*[.](wav|aif|aiff|au)")).sorted().toList());
		} catch (Exception e) {
			return new ArrayList<>();
		}
	}

	// Picks a ringtone and plays a few seconds of it.
	static void choose(String name) {
		stop();
		chosen = name;
		Config.write("ringtone.txt", name);
		previewUntil = System.currentTimeMillis() + 4000;
		play();
	}

	// Deletes an uploaded sound and goes back to the bell if it was in use.
	static void remove(String name) {
		stop();
		try {
			Files.deleteIfExists(Skin.DIR.resolve(name));
			if (name.equals(chosen)) {
				chosen = "";
				Config.write("ringtone.txt", "");
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
		Phone.refresh();
	}

	static void tick() {
		boolean ringing = Call.state == Call.State.RINGING;
		if (ringing || System.currentTimeMillis() < previewUntil) {
			if (ringing) previewUntil = 0;
			if (clip == null && System.currentTimeMillis() >= nextBell) play();
		} else stop();
	}

	private static void play() {
		if (!chosen.isEmpty()) {
			try (var audio = AudioSystem.getAudioInputStream(Skin.DIR.resolve(chosen).toFile())) {
				clip = AudioSystem.getClip();
				clip.open(audio);
				if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
					((FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN)).setValue(-8);
				}
				clip.loop(Clip.LOOP_CONTINUOUSLY);
				return;
			} catch (Exception e) {
				e.printStackTrace();
				if (clip != null) clip.close();
				clip = null;
			}
		}
		// Built-in bell, also used if the file is missing or cannot be played.
		var player = Minecraft.getInstance().player;
		if (player != null) player.playSound(SoundEvents.NOTE_BLOCK_BELL.value(), 1, 1);
		nextBell = System.currentTimeMillis() + 1500;
	}

	static void stop() {
		if (clip != null) clip.close();
		clip = null;
		previewUntil = nextBell = 0;
	}
}
