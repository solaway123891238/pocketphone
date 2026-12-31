package com.pocketphone;

import com.google.gson.JsonParser;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

// The Google app. A real web page needs a whole browser inside the game, so articles come from
// Wikipedia and are read on the phone, while Google's own results open in your computer's browser.
final class Web {
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
	private static List<String> results = List.of();
	private static String query = "", status = "", title, text = "";
	private static int scroll;
	// Only the answer to the newest question is shown.
	private static int asked;

	static void open() {
		results = List.of();
		query = status = "";
		title = null;
		asked++;
	}

	static boolean reading() {
		return title != null;
	}

	static void scroll(double by) {
		scroll = Math.max(0, scroll - (int) Math.signum(by) * 2);
	}

	static void rows(List<Phone.Row> rows) {
		if (title != null) {
			rows.add(new Phone.Row("Results", Screens.GREY, () -> title = null));
			rows.add(new Phone.Row("Open page", Screens.BLUE, () -> browse("https://en.wikipedia.org/wiki/" + encode(title.replace(' ', '_')))));
			return;
		}
		if (!Phone.typed.isBlank()) rows.add(new Phone.Row("Search", Screens.BLUE, Web::search));
		for (String result : results) {
			rows.add(new Phone.Row(result.length() > 26 ? result.substring(0, 24) + "..." : result, Screens.GREY, () -> read(result)));
		}
		String wanted = Phone.typed.isBlank() ? query : Phone.typed;
		rows.add(new Phone.Row("Open in Google", Screens.BLUE, () -> browse("https://www.google.com/search?q=" + encode(wanted))));
	}

	static void search() {
		query = Phone.typed.trim();
		Phone.typed = "";
		Phone.cursor = 0;
		results = List.of();
		title = null;
		status = "Searching...";
		ask("list=search&srlimit=6&srsearch=" + encode(query), json -> {
			var found = new ArrayList<String>();
			for (var hit : json.getAsJsonObject("query").getAsJsonArray("search")) found.add(hit.getAsJsonObject().get("title").getAsString());
			results = found;
			status = found.isEmpty() ? "Nothing found" : "From Wikipedia";
		});
	}

	private static void read(String page) {
		title = page;
		text = "Loading...";
		scroll = 0;
		Phone.cursor = 0;
		ask("prop=extracts&exintro=1&explaintext=1&redirects=1&titles=" + encode(page), json -> {
			var pages = json.getAsJsonObject("query").getAsJsonObject("pages");
			var first = pages.entrySet().iterator().next().getValue().getAsJsonObject();
			text = first.has("extract") ? first.get("extract").getAsString() : "No summary for this page.";
		});
	}

	private static void ask(String what, java.util.function.Consumer<com.google.gson.JsonObject> then) {
		int number = ++asked;
		var request = HttpRequest.newBuilder(URI.create("https://en.wikipedia.org/w/api.php?action=query&format=json&" + what))
				.header("User-Agent", "PocketPhone (Minecraft mod)").timeout(Duration.ofSeconds(15)).build();
		HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((answer, error) -> Minecraft.getInstance().execute(() -> {
			if (number != asked) return;
			try {
				then.accept(JsonParser.parseString(answer.body()).getAsJsonObject());
			} catch (Exception e) {
				status = text = "Could not connect";
			}
			Phone.poke();
		}));
	}

	static void paint(Graphics2D g) {
		if (title != null) {
			write(g, title, 14, 62, Font.BOLD, 11, Color.WHITE, 152);
			var lines = new ArrayList<String>();
			g.setFont(Ui.font(Font.PLAIN, 9, text));
			var measure = g.getFontMetrics();
			for (String part : text.split("\n")) {
				String line = "";
				for (String word : part.split(" ")) {
					String longer = line.isEmpty() ? word : line + " " + word;
					if (measure.stringWidth(longer) > 152 && !line.isEmpty()) {
						lines.add(line);
						line = word;
					} else line = longer;
				}
				lines.add(line);
			}
			scroll = Math.min(scroll, Math.max(0, lines.size() - 12));
			g.setColor(new Color(0xD1D1D6));
			for (int i = scroll; i < Math.min(lines.size(), scroll + 12); i++) g.drawString(lines.get(i), 14, 78 + (i - scroll) * 12);
			return;
		}
		g.setColor(new Color(0x1C1C1E));
		Ui.fillRoundRect(g, 12, 50, 156, 20, 20, 20);
		String shown = Phone.typed.isEmpty() ? query.isEmpty() ? "Search Google" : query : Phone.typed;
		write(g, shown, 22, 64, Font.PLAIN, 10, Phone.typed.isEmpty() ? Screens.GREY : Color.WHITE, 136);
		g.setFont(Ui.font(Font.PLAIN, 10, Phone.typed));
		Screens.caret(g, Phone.typed.isEmpty() ? 20 : 23 + Math.min(136, g.getFontMetrics().stringWidth(Phone.typed)), 54);
		write(g, status, 14, 80, Font.PLAIN, 8, Screens.GREY, 152);
	}

	// The end of a long line is kept, so you can see what you are typing.
	private static void write(Graphics2D g, String words, int x, int y, int style, int size, Color color, int max) {
		g.setFont(Ui.font(style, size, words));
		while (words.length() > 1 && g.getFontMetrics().stringWidth(words) > max) words = words.substring(1);
		g.setColor(color);
		g.drawString(words, x, y);
	}

	private static String encode(String words) {
		return URLEncoder.encode(words, StandardCharsets.UTF_8);
	}

	private static void browse(String url) {
		if (Browser.available()) {
			Phone.web(url);
			return;
		}
		Util.getPlatform().openUri(URI.create(url));
	}
}
