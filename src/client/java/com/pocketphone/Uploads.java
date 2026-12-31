package com.pocketphone;

import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import javax.sound.sampled.AudioSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

// Brings files into the phone, from the system's file window or by dropping them on the game.
final class Uploads {
	private static volatile boolean open;

	static void pickPicture() {
		// Videos only make sense as a background.
		if (forAvatar || sendTo != null) pick("Choose a picture", "Pictures and GIFs", "*.png", "*.jpg", "*.jpeg", "*.gif");
		else pick("Choose a picture or video", "Pictures, GIFs and videos", "*.png", "*.jpg", "*.jpeg", "*.gif", "*.mp4", "*.mov", "*.webm");
	}

	private static String sendTo;
	private static boolean forAvatar;

	static void pickAvatar() {
		forAvatar = true;
		pickPicture();
	}

	static void pickForChat(String chat) {
		sendTo = chat;
		pickPicture();
	}

	static void pickSound() {
		pick("Choose a ringtone", "MP3, WAV and other sounds", "*.mp3", "*.m4a", "*.ogg", "*.wav", "*.aif", "*.aiff", "*.au");
	}

	private static void pick(String title, String kind, String... patterns) {
		if (open) return;
		open = true;
		// On its own thread, so the game keeps running while you browse.
		Thread thread = new Thread(() -> {
			String chosen = null;
			try (MemoryStack stack = MemoryStack.stackPush()) {
				PointerBuffer filters = stack.mallocPointer(patterns.length);
				for (String pattern : patterns) filters.put(stack.UTF8(pattern));
				filters.flip();
				chosen = TinyFileDialogs.tinyfd_openFileDialog(title, "", filters, kind, false);
				if (chosen != null) {
					Path path = Path.of(chosen);
					Minecraft.getInstance().execute(() -> add(path));
				}
			} finally {
				open = false;
				if (chosen == null) {
					sendTo = null;
					forAvatar = false;
				}
			}
		}, "phone-file-picker");
		thread.setDaemon(true);
		thread.start();
	}

	// Copies the file into the phone's folder and starts using it.
	static void add(Path from) {
		try {
			String name = from.getFileName().toString();
			if (name.toLowerCase().matches(".*[.](mp3|m4a|ogg)")) {
				tell("Converting " + name + "...");
				Media.ringtone(from, made -> {
					if (made == null) tell(Media.NEED);
					else if (made.isEmpty()) tell("Could not open that file");
					else {
						Ringtone.choose(made);
						Phone.refresh();
						tell("Ringtone set: " + made);
					}
				});
				return;
			}
			if (name.toLowerCase().matches(Media.VIDEO)) {
				if (YouTube.find("ffmpeg") == null) {
					tell(Media.NEED);
					return;
				}
				if (Files.size(from) > 200_000_000) {
					tell("That video is over 200 MB");
					return;
				}
				Files.createDirectories(Skin.DIR);
				Path to = Skin.DIR.resolve(name);
				for (int i = 2; Files.exists(to) && !Files.isSameFile(from, to); i++) to = Skin.DIR.resolve(i + "-" + name);
				if (!Files.exists(to)) Files.copy(from, to);
				Skin.setBackground(to.getFileName().toString());
				Phone.refresh();
				tell("Video background set");
				return;
			}
			boolean picture = name.toLowerCase().matches(".*[.](png|jpg|jpeg|gif)");
			if (!picture && !name.toLowerCase().matches(".*[.](wav|aif|aiff|au)")) {
				tell("Use PNG, JPG or GIF pictures, or WAV, AIFF or AU sounds");
				return;
			}
			if (Files.size(from) > 20_000_000) {
				tell("That file is over 20 MB");
				return;
			}
			// Make sure it opens before keeping it.
			if (picture) {
				if (ImageIO.read(from.toFile()) == null) throw new Exception("Not a picture");
			} else {
				AudioSystem.getAudioInputStream(from.toFile()).close();
			}
			Files.createDirectories(Skin.DIR);
			Path to = Skin.DIR.resolve(name);
			// Never overwrite a different file with the same name.
			for (int i = 2; Files.exists(to) && !Files.isSameFile(from, to); i++) to = Skin.DIR.resolve(i + "-" + name);
			if (forAvatar) {
				forAvatar = false;
				if (picture) {
					Avatars.setMine(from);
					tell("Profile photo updated");
				} else tell("Choose a picture");
				return;
			}
			String chat = sendTo != null ? sendTo : Phone.openChat();
			sendTo = null;
			if (picture && !chat.isEmpty()) {
				tell(Messages.sendPicture(chat, from) ? "Photo added to the chat" : "Could not send that photo");
				Phone.poke();
				return;
			}
			if (!Files.exists(to)) Files.copy(from, to);
			name = to.getFileName().toString();
			if (picture) Skin.setBackground(name);
			else Ringtone.choose(name);
			Phone.refresh();
			tell((picture ? "Background set: " : "Ringtone set: ") + name);
		} catch (Exception e) {
			e.printStackTrace();
			tell("Could not open that file");
		}
	}

	private static void tell(String message) {
		var player = Minecraft.getInstance().player;
		if (player != null) player.sendOverlayMessage(Component.literal(message));
	}
}
