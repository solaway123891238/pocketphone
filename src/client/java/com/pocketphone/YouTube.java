package com.pocketphone;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

// Plays videos inside the phone. yt-dlp finds the video, ffmpeg turns it into pictures and sound.
final class YouTube {
	private static final int WIDE = 640, TALL = 360, FPS = 24;
	static volatile BufferedImage frame;
	// Each search result: title, video id.
	static volatile List<String[]> results = List.of();
	static volatile String title = "", status = "";
	static volatile boolean playing, paused, missing;
	// Goes up with every play or stop, so old threads know to quit.
	private static volatile int current;
	private static final List<Process> RUNNING = new ArrayList<>();

	static synchronized void stop() {
		current++;
		RUNNING.forEach(Process::destroyForcibly);
		RUNNING.clear();
		playing = paused = false;
		frame = null;
		title = status = "";
	}

	static void togglePause() {
		if (playing) paused = !paused;
	}

	static void search(String words) {
		stop();
		int mine = current;
		results = List.of();
		missing = false;
		status = "Searching...";
		start("phone-youtube-search", () -> {
			Path downloader = find("yt-dlp");
			if (downloader == null) {
				missing = true;
				status = "";
				return;
			}
			try {
				Process search = launch(new ProcessBuilder(downloader.toString(), "--no-warnings", "--encoding", "utf-8", "--flat-playlist",
						"--print", "title", "--print", "id", "--", "ytsearch6:" + words), mine);
				if (search == null) return;
				var found = new ArrayList<String[]>();
				try (var out = new BufferedReader(new InputStreamReader(search.getInputStream(), StandardCharsets.UTF_8))) {
					String name, id;
					while ((name = out.readLine()) != null && (id = out.readLine()) != null) found.add(new String[] {name, id});
				}
				if (mine != current) return;
				results = found;
				status = found.isEmpty() ? "Nothing found" : "";
				net.minecraft.client.Minecraft.getInstance().execute(Phone::poke);
			} catch (Exception e) {
				e.printStackTrace();
				status = "Search failed";
			}
		});
	}

	static void play(String query) {
		if (query.isBlank()) return;
		stop();
		int mine = current;
		playing = true;
		missing = false;
		status = "Searching...";
		String target = query.matches("https://(www\\.|m\\.)?(youtube\\.com|youtu\\.be)/\\S+") ? query : "ytsearch1:" + query;
		start("phone-youtube", () -> load(target, mine));
	}

	private static void load(String target, int mine) {
		try {
			Path downloader = find("yt-dlp"), ffmpeg = find("ffmpeg");
			if (downloader == null || ffmpeg == null) {
				if (mine == current) {
					missing = true;
					playing = false;
					status = "";
				}
				return;
			}
			var builder = new ProcessBuilder(downloader.toString(), "--no-playlist", "--no-warnings", "--encoding", "utf-8",
					"-f", "b[height<=720][vcodec!=none][acodec!=none]/18/b[vcodec!=none][acodec!=none]",
					"--print", "title", "--print", "urls", "--", target);
			// yt-dlp needs to see ffmpeg and deno too, even if the game started before they were installed.
			String key = builder.environment().containsKey("Path") ? "Path" : "PATH";
			builder.environment().put(key, ffmpeg.getParent() + File.pathSeparator + links() + File.pathSeparator
					+ builder.environment().getOrDefault(key, ""));
			Process search = launch(builder, mine);
			if (search == null) return;
			String name, url;
			try (var out = new BufferedReader(new InputStreamReader(search.getInputStream(), StandardCharsets.UTF_8))) {
				name = out.readLine();
				url = out.readLine();
			}
			if (mine != current) return;
			if (url == null || !url.startsWith("http")) {
				status = "Could not load. Update yt-dlp?";
				playing = false;
				return;
			}
			title = name;
			status = "Buffering...";
			watch(ffmpeg.toString(), url, mine);
		} catch (Exception e) {
			e.printStackTrace();
			if (mine == current) {
				status = "Could not play that";
				playing = false;
			}
		}
	}

	private static void watch(String ffmpeg, String url, int mine) throws Exception {
		Process sound = launch(input(ffmpeg, url, "-vn", "-ac", "2", "-ar", "44100", "-f", "s16le", "pipe:1"), mine);
		Process picture = launch(input(ffmpeg, url, "-an", "-vf", "scale=" + WIDE + ":" + TALL + ":force_original_aspect_ratio=decrease,pad="
				+ WIDE + ":" + TALL + ":(ow-iw)/2:(oh-ih)/2,fps=" + FPS, "-pix_fmt", "bgr24", "-f", "rawvideo", "pipe:1"), mine);
		if (sound == null || picture == null) return;
		var format = new AudioFormat(44100, 16, 2, true, false);
		SourceDataLine line = null;
		try {
			line = AudioSystem.getSourceDataLine(format);
			line.open(format, 44100 * 2);
			line.start();
		} catch (Exception e) {
			e.printStackTrace();
			line = null;
		}
		var speaker = line;
		boolean[] silent = {speaker == null};
		start("phone-youtube-sound", () -> {
			try (InputStream in = sound.getInputStream()) {
				byte[] buffer = new byte[4096];
				int read;
				while (mine == current && speaker != null && (read = in.readNBytes(buffer, 0, buffer.length)) > 0) {
					while (paused && mine == current) {
						speaker.stop();
						Thread.sleep(30);
					}
					speaker.start();
					speaker.write(buffer, 0, read & ~3);
				}
				if (mine == current && speaker != null) speaker.drain();
			} catch (Exception ignored) {
				// Stopping the video closes the stream.
			} finally {
				silent[0] = true;
				if (speaker != null) speaker.close();
			}
		});
		// The sound is the clock: each picture waits until the sound has reached it.
		try (InputStream in = picture.getInputStream()) {
			double clock = 0;
			long last = System.nanoTime();
			for (int n = 0; mine == current; n++) {
				var image = new BufferedImage(WIDE, TALL, BufferedImage.TYPE_3BYTE_BGR);
				byte[] pixels = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
				if (in.readNBytes(pixels, 0, pixels.length) < pixels.length) break;
				while (mine == current && clock < (double) n / FPS) {
					long now = System.nanoTime();
					// Without sound (a silent video, or it ended), use the normal clock.
					if (!silent[0]) clock = speaker.getMicrosecondPosition() / 1e6;
					else if (!paused) clock += (now - last) / 1e9;
					last = now;
					if (clock < (double) n / FPS) Thread.sleep(4);
				}
				if (mine != current) return;
				frame = image;
				status = "";
			}
		}
		if (mine == current) {
			status = frame == null ? "Could not play that" : "Finished";
			playing = false;
		}
	}

	private static ProcessBuilder input(String ffmpeg, String url, String... output) {
		var command = new ArrayList<>(List.of(ffmpeg, "-nostdin", "-loglevel", "error", "-reconnect", "1",
				"-reconnect_streamed", "1", "-reconnect_delay_max", "5", "-i", url));
		command.addAll(List.of(output));
		return new ProcessBuilder(command);
	}

	private static synchronized Process launch(ProcessBuilder builder, int mine) throws IOException {
		if (mine != current) return null;
		Process process = builder.redirectError(ProcessBuilder.Redirect.DISCARD).start();
		RUNNING.add(process);
		return process;
	}

	private static void start(String name, Runnable work) {
		Thread thread = new Thread(work, name);
		thread.setDaemon(true);
		thread.start();
	}

	private static Path links() {
		String local = System.getenv("LOCALAPPDATA");
		return local == null ? Skin.DIR : Path.of(local, "Microsoft", "WinGet", "Links");
	}

	// Looks in the phone's folder, then PATH, then where winget puts things.
	static Path find(String name) {
		String file = System.getProperty("os.name").startsWith("Windows") ? name + ".exe" : name;
		var places = new ArrayList<Path>();
		places.add(Skin.DIR);
		for (String entry : System.getenv().getOrDefault("PATH", System.getenv().getOrDefault("Path", "")).split(File.pathSeparator)) {
			try {
				if (!entry.isBlank()) places.add(Path.of(entry));
			} catch (Exception ignored) {
				// A broken PATH entry.
			}
		}
		places.add(links());
		for (Path place : places) if (Files.isRegularFile(place.resolve(file))) return place.resolve(file);
		Path packages = links().resolveSibling("Packages");
		if (!Files.isDirectory(packages)) return null;
		try (var found = Files.find(packages, 4, (path, info) -> path.getFileName().toString().equalsIgnoreCase(file))) {
			return found.findFirst().orElse(null);
		} catch (IOException e) {
			return null;
		}
	}
}
