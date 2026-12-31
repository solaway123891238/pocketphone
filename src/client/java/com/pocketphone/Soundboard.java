package com.pocketphone;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

// Sounds you can play into a call. They are mixed into your microphone's sound,
// so people on older versions hear them too.
final class Soundboard {
	private static final int RATE = Voice.RATE, LONGEST = RATE * 2 * 10, PAGE = 10;
	static final AudioFormat FORMAT = new AudioFormat(RATE, 16, 1, true, false);
	private static final List<String> BUILT_IN = List.of("Airhorn", "Ta-da", "Laser", "Sad horn", "Drum roll", "Boom", "Coin", "Applause");

	// Whether the list of sounds is on screen.
	static boolean open;
	private static int page;
	private static volatile byte[] playing;
	private static int at;

	static synchronized void stop() {
		playing = null;
		at = 0;
	}

	private static synchronized void start(byte[] sound) {
		playing = sound;
		at = 0;
	}

	// The next piece of the sound that is playing, or null if nothing is.
	// It is kept apart from your voice so others can set how loud each one is.
	static synchronized byte[] next(int length) {
		if (playing == null) return null;
		byte[] out = new byte[length];
		int count = Math.max(0, Math.min(length, playing.length - at) & ~1);
		System.arraycopy(playing, at, out, 0, count);
		at += count;
		if (at + 1 >= playing.length) stop();
		return out;
	}

	// Plays what you hear yourself, a piece at a time.
	static void hear(SourceDataLine line, byte[] sound) {
		byte[] out = Volume.apply(sound, Volume.gain("", Volume.BOARD));
		if (line != null && out != null && line.available() >= out.length) line.write(out, 0, out.length);
	}

	static byte[] make(String name) {
		double seconds = switch (name) {
			case "Laser" -> 0.5;
			case "Coin" -> 0.6;
			case "Boom", "Ta-da" -> 1.2;
			case "Airhorn" -> 1.4;
			default -> 2;
		};
		byte[] out = new byte[(int) (seconds * RATE) * 2];
		Random random = new Random(7);
		double phase = 0, low = 0;
		for (int i = 0; i < out.length / 2; i++) {
			double t = (double) i / RATE, left = 1 - t / seconds, noise = random.nextDouble() * 2 - 1, v;
			switch (name) {
				case "Airhorn" -> {
					boolean on = t < 0.18 || t > 0.26 && t < 0.44 || t > 0.52;
					v = on ? (saw(t * 466) + saw(t * 470) + saw(t * 587)) / 3 : 0;
				}
				case "Ta-da" -> v = t < 0.18 ? (square(t * 523) + square(t * 392)) / 3
						: (square(t * 659) + square(t * 784) + square(t * 1047)) / 4 * Math.min(1, left * 2);
				case "Laser" -> {
					phase += (2000 - 1800 * t / seconds) / RATE;
					v = square(phase) * left;
				}
				case "Sad horn" -> {
					int note = Math.min(3, (int) (t / 0.4));
					double hz = new double[] {311, 294, 277, 262}[note] * (note == 3 ? 1 + 0.02 * Math.sin(t * 40) : 1);
					phase += hz / RATE;
					v = saw(phase) * 0.7 * Math.min(1, left * 4);
				}
				case "Drum roll" -> v = t < 1.6 ? noise * Math.exp(-((t * 22) % 1) * 4) * (0.3 + t / 2.5) : noise * Math.exp(-(t - 1.6) * 9);
				case "Boom" -> {
					low += (noise - low) * 0.013;
					phase += (90 - 55 * t / seconds) / RATE;
					v = (Math.sin(phase * 2 * Math.PI) + low * 3) * 0.6 * left * left;
				}
				case "Coin" -> v = square(t * (t < 0.08 ? 988 : 1319)) * 0.5 * Math.min(1, left * 2);
				default -> {
					low += (noise - low) * 0.21;
					v = (random.nextDouble() < 0.0033 ? noise * 2 : low * 0.5) * Math.min(1, t * 4) * Math.min(1, left * 2);
				}
			}
			Voice.put(out, i * 2, (int) (Math.max(-1, Math.min(1, v)) * 14000));
		}
		return out;
	}

	private static double saw(double turns) {
		return 2 * (turns - Math.floor(turns)) - 1;
	}

	private static double square(double turns) {
		return turns - Math.floor(turns) < 0.5 ? 0.6 : -0.6;
	}

	// One of your own uploaded sounds, converted to what a call sends and cut at ten seconds.
	private static byte[] load(String file) {
		try (AudioInputStream in = AudioSystem.getAudioInputStream(Skin.DIR.resolve(file).toFile());
				AudioInputStream converted = AudioSystem.getAudioInputStream(FORMAT, in)) {
			return converted.readNBytes(LONGEST);
		} catch (Exception e) {
			e.printStackTrace();
			Notify.add("Soundboard", "Could not play that sound", "sound");
			return null;
		}
	}

	private static List<String> all() {
		var all = new ArrayList<>(BUILT_IN);
		all.addAll(Ringtone.files());
		return all;
	}

	private static void play(String name) {
		byte[] sound = BUILT_IN.contains(name) ? make(name) : load(name);
		if (sound != null) start(sound);
	}

	// The sounds on this page, then Stop, More and Back.
	static void rows(List<Phone.Row> rows) {
		var all = all();
		if (page * PAGE >= all.size()) page = 0;
		for (String name : all.subList(page * PAGE, Math.min(all.size(), (page + 1) * PAGE))) {
			rows.add(new Phone.Row(name, Screens.GREY, () -> play(name)));
		}
		rows.add(new Phone.Row("Stop", Screens.RED, Soundboard::stop));
		if (all.size() > PAGE) rows.add(new Phone.Row("More", Screens.BLUE, () -> page++));
		rows.add(new Phone.Row("Back to call", Screens.BLUE, () -> open = false));
	}

	static void paint(Graphics2D g, List<Phone.Row> rows) {
		g.setColor(Color.BLACK);
		g.fillRect(0, 0, Phone.W, Phone.H);
		Screens.write(g, "Soundboard", 58, 46, Font.BOLD, 12, Color.WHITE);
		for (int i = 0; i < rows.size(); i++) {
			Phone.Row row = rows.get(i);
			boolean last = i == rows.size() - 1;
			int x = last ? 12 : 12 + i % 2 * 80, y = last ? 272 : 58 + i / 2 * 30, w = last ? 156 : 76;
			Screens.card(g, x, y, w, 25, 12, Screens.CARD, Phone.cursor == i);
			String label = row.label().replaceFirst("[.][A-Za-z0-9]+$", "");
			if (label.length() > 13) label = label.substring(0, 12) + "\u2026";
			int wide = g.getFontMetrics(Ui.font(Font.BOLD, 9, label)).stringWidth(label);
			Screens.write(g, label, x + (w - wide) / 2, y + 16, Font.BOLD, 9, row.color() == Screens.GREY ? Color.WHITE : row.color());
			Phone.hit(x, y, w, 25, i);
		}
	}
}
