package com.pocketphone;

import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

// Fetches newer releases from GitHub and installs them when the game closes.
final class Updater {
	// "yourname/repository", read from repo.txt in the project folder when the mod is built.
	private static final String REPO = repo();
	private static volatile String status = "";
	private static volatile boolean running;
	static boolean enabled = !Config.read("updates.txt").equals("off");
	private static long checkedAt;
	private static volatile String announced = "";

	static void toggle() {
		enabled = !enabled;
		Config.write("updates.txt", enabled ? "on" : "off");
	}

	private static String repo() {
		try (var in = Updater.class.getResourceAsStream("/pocketphone-repo.txt")) {
			String text = in == null ? "" : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).replace("\uFEFF", "").trim();
			return text.matches("[A-Za-z0-9-]+/[A-Za-z0-9._-]+") ? text : "";
		} catch (java.io.IOException e) {
			return "";
		}
	}

	// The text of the button in Settings.
	static String label() {
		return status.isEmpty() ? "Software Update" : status;
	}

	// Called while you are in a world. Looks at once, then every minute.
	// With Auto update off it still tells you, but installs nothing.
	static void check() {
		long time = System.currentTimeMillis();
		if (REPO.isEmpty() || checkedAt != 0 && time - checkedAt < 60_000L) return;
		checkedAt = time;
		start(enabled);
	}

	// The button in Settings.
	static void start() {
		start(true);
	}

	private static void start(boolean install) {
		if (REPO.isEmpty()) status = "Updates not set up";
		if (REPO.isEmpty() || running || status.startsWith("Close game")) return;
		running = true;
		status = "Checking...";
		Thread thread = new Thread(() -> {
			try {
				download(install);
			} catch (Exception e) {
				status = "Update failed";
				System.out.println("Pocket Phone update check: " + e);
			}
			running = false;
			Minecraft.getInstance().execute(Phone::poke);
		}, "phone-update");
		thread.setDaemon(true);
		thread.start();
	}

	private static void download(boolean install) throws Exception {
		var mod = FabricLoader.getInstance().getModContainer("pocketphone").orElseThrow();
		Path old = mod.getOrigin().getPaths().get(0);
		status = "Update failed";
		String current = mod.getMetadata().getVersion().getFriendlyString();
		// A quick look first. This page only says which version is newest, so it can be asked often:
		// GitHub's API, used below, allows just 60 questions an hour.
		var quick = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()
				.send(HttpRequest.newBuilder(URI.create("https://github.com/" + REPO + "/releases/latest")).timeout(Duration.ofSeconds(15))
						.method("HEAD", HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.discarding());
		String newest = quick.headers().firstValue("location").orElse("");
		if (!newest.contains("/releases/tag/")) return;
		if (!newer(newest.substring(newest.lastIndexOf('/') + 1).replaceFirst("^v", ""), current)) {
			status = "Up to date";
			return;
		}
		var http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(8)).build();
		var answer = http.send(get("https://api.github.com/repos/" + REPO + "/releases/latest"), HttpResponse.BodyHandlers.ofString());
		if (answer.statusCode() != 200) return;
		var release = JsonParser.parseString(answer.body()).getAsJsonObject();
		String version = release.get("tag_name").getAsString().replaceFirst("^v", "");
		if (!newer(version, current)) {
			status = "Up to date";
			return;
		}
		// Say so straight away, once for each version.
		if (!version.equals(announced)) {
			announced = version;
			Minecraft.getInstance().execute(() -> Notify.add("Update " + version, "New version found", "update"));
		}
		if (!install) {
			status = "Get update " + version;
			return;
		}
		if (!old.toString().endsWith(".jar")) return;
		for (var element : release.getAsJsonArray("assets")) {
			var asset = element.getAsJsonObject();
			String name = asset.get("name").getAsString();
			if (!name.matches("[A-Za-z0-9._+-]+[.]jar") || name.endsWith("-sources.jar") || asset.get("size").getAsLong() > 20_000_000) continue;
			byte[] jar = http.send(get(asset.get("browser_download_url").getAsString()), HttpResponse.BodyHandlers.ofByteArray()).body();
			// GitHub publishes a fingerprint for each file. Nothing is installed unless it matches.
			String hash = "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jar));
			if (asset.get("digest") == null || asset.get("digest").isJsonNull() || !hash.equals(asset.get("digest").getAsString())) return;
			Files.createDirectories(Skin.DIR);
			Path fresh = Skin.DIR.resolve("update.jar"), target = old.resolveSibling(name);
			if (target.equals(old)) target = old.resolveSibling(version + "-" + name);
			Files.write(fresh, jar);
			install(old, fresh, target);
			status = "Close game to update";
			Minecraft.getInstance().execute(() -> Notify.add("Update " + version + " ready", "Close Minecraft to install", "update"));
			return;
		}
	}

	private static void install(Path old, Path fresh, Path target) {
		Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			try {
				String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
				new ProcessBuilder(java, "-cp", fresh.toString(), "com.pocketphone.Swap", old.toString(), fresh.toString(), target.toString())
						.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
			} catch (Exception e) {
				e.printStackTrace();
			}
		}));
	}

	private static HttpRequest get(String url) {
		return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).build();
	}

	private static boolean newer(String theirs, String ours) {
		if (!theirs.matches("\\d{1,6}([.]\\d{1,6})*")) return false;
		String[] a = theirs.split("[.]"), b = ours.split("[.]");
		for (int i = 0; i < Math.max(a.length, b.length); i++) {
			int x = i < a.length ? Integer.parseInt(a[i]) : 0, y = i < b.length ? Integer.parseInt(b[i]) : 0;
			if (x != y) return x > y;
		}
		return false;
	}
}
