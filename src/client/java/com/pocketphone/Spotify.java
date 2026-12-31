package com.pocketphone;

import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;

// Windows only. Reads Spotify's window title and presses the normal media keys. No login, no token.
// The cover picture is looked up by song name in Apple's free music search.
public final class Spotify {
	public static volatile String song = "";
	// The last real track, kept while paused.
	static volatile String track = "";
	static volatile BufferedImage art;
	private static volatile boolean busy;

	public static void refresh() {
		if (busy) return;
		busy = true;
		Thread thread = new Thread(() -> {
			song = run("[Console]::OutputEncoding=[Text.Encoding]::UTF8; (Get-Process Spotify -ErrorAction SilentlyContinue | Where-Object MainWindowTitle | Select-Object -First 1).MainWindowTitle");
			if (song.contains(" - ") && !song.equals(track)) {
				track = song;
				art = null;
				art = cover(song);
				net.minecraft.client.Minecraft.getInstance().execute(Phone::poke);
			}
			busy = false;
		}, "phone-spotify");
		thread.setDaemon(true);
		thread.start();
	}

	private static BufferedImage cover(String name) {
		try {
			var http = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(8)).build();
			// Extra words such as "(feat. ...)" or "- Remastered" often stop a match.
			String[] part = name.split(" - ");
			String words = part[0] + " " + part[1].replaceAll("\\(.*?\\)|\\[.*?]", "");
			var search = http.send(HttpRequest.newBuilder(URI.create("https://itunes.apple.com/search?media=music&entity=song&limit=1&term="
					+ URLEncoder.encode(words, StandardCharsets.UTF_8))).timeout(java.time.Duration.ofSeconds(8)).build(), HttpResponse.BodyHandlers.ofString());
			var results = JsonParser.parseString(search.body()).getAsJsonObject().getAsJsonArray("results");
			if (results.isEmpty()) return null;
			String url = results.get(0).getAsJsonObject().get("artworkUrl100").getAsString().replace("100x100", "300x300");
			var picture = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(java.time.Duration.ofSeconds(8)).build(), HttpResponse.BodyHandlers.ofByteArray());
			return ImageIO.read(new ByteArrayInputStream(picture.body()));
		} catch (Exception e) {
			System.out.println("Pocket Phone: no cover for " + name);
			return null;
		}
	}

	// 179 = play/pause, 176 = next, 177 = previous
	public static void key(int code) {
		// Flip the button straight away. The next look at Spotify corrects it if needed.
		if (code == 179 && !track.isEmpty()) song = song.contains(" - ") ? "" : track;
		Thread thread = new Thread(() -> run("(New-Object -ComObject WScript.Shell).SendKeys([string][char]" + code + ")"), "phone-media-key");
		thread.setDaemon(true);
		thread.start();
	}

	private static String run(String command) {
		try {
			Process process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", command).start();
			process.getOutputStream().close();
			return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
		} catch (Exception e) {
			return "";
		}
	}
}
