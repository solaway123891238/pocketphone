package com.pocketphone;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

// The notification list, and the banner that drops from the top.
final class Notify {
	record Note(String title, String body, String chat, long time) {}
	static final List<Note> LIST = new ArrayList<>();
	static final long SHOWN = 4500;
	private static Note banner;
	private static long previewUntil;

	// Shows a sample card for a moment, so you can see the new size.
	static void preview() {
		previewUntil = System.currentTimeMillis() + 2000;
	}

	static void add(String title, String body, String chat) {
		Note note = new Note(title, body, chat, System.currentTimeMillis());
		LIST.add(0, note);
		if (LIST.size() > 20) LIST.remove(20);
		if (Privacy.quiet) return;
		var player = Minecraft.getInstance().player;
		if (player != null) player.playSound(SoundEvents.NOTE_BLOCK_CHIME.value(), 0.6F, 1.4F);
		if (Config.banners) banner = note;
		Phone.poke();
	}

	// The banner being shown, or null.
	static Note banner() {
		if (banner != null && System.currentTimeMillis() - banner.time() > SHOWN) banner = null;
		return banner;
	}

	// 0 off screen to 1 fully in, for sliding.
	static double slide() {
		long age = System.currentTimeMillis() - banner.time();
		return Anim.easeOut(Math.min(age, SHOWN - age) / 250.0);
	}

	static void dismiss(String chat) {
		LIST.removeIf(note -> note.chat().equals(chat));
		if (banner != null && banner.chat().equals(chat)) banner = null;
	}

	// Drawn on the game screen while the phone is put away.
	static void hud(GuiGraphicsExtractor g, DeltaTracker delta) {
		var mc = Minecraft.getInstance();
		if (System.currentTimeMillis() < previewUntil) {
			CallBanner.note(g, new Note("Preview", "Notification size " + Config.bannerSize + "%", "", previewUntil), 1);
			return;
		}
		if (Call.state == Call.State.RINGING && !(mc.gui.screen() instanceof PhoneScreen)) {
			CallBanner.draw(g);
			return;
		}
		if (banner() == null || mc.gui.screen() instanceof PhoneScreen) return;
		CallBanner.note(g, banner(), slide());
	}
}
