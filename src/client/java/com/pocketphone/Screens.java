package com.pocketphone;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

// The Messages, Contacts and Notifications screens.
final class Screens {
	static final Color BLUE = new Color(0x0A84FF), RED = new Color(0xFF453A), GREY = new Color(0x8E8E93),
			CARD = new Color(0x1C1C1E), BUBBLE = new Color(0x26262A), LINE = new Color(0x2C2C2E), SELECTED = new Color(255, 255, 255, 28);
	// People ticked on the New Group screen.
	static final Set<String> PICKED = new LinkedHashSet<>();
	// How far a conversation is scrolled up from the newest message.
	static int threadScroll;

	static boolean custom(String app) {
		return List.of("FaceTime", "Messages", "Chat", "Contacts", "Person", "NewGroup", "GroupInfo", "Notifications", "Details").contains(app) || light(app);
	}

	static boolean light(String app) {
		return List.of("FaceTime", "Details", "Settings", "Case", "Background", "Microphone", "Ringtone", "Volume").contains(app);
	}

	static void paint(Graphics2D g, String app, List<Phone.Row> rows) {
		g.setColor(Color.BLACK);
		g.fillRect(0, 0, Phone.W, Phone.H);
		switch (app) {
			case "Messages" -> inbox(g, rows);
			case "FaceTime" -> faceTime(g, rows);
			case "Contacts" -> contacts(g, rows);
			case "Person" -> person(g, rows);
			case "NewGroup" -> newGroup(g, rows);
			case "GroupInfo" -> groupInfo(g);
			case "Details" -> details(g);
			case "Settings", "Case", "Background", "Microphone", "Ringtone", "Volume" -> settings(g, app, rows);
			case "Notifications" -> notifications(g, rows);
			default -> {}
		}
	}

	static void write(Graphics2D g, String text, int x, int y, int style, int size, Color color) {
		g.setFont(Ui.font(style, size, text));
		g.setColor(color);
		g.drawString(text, x, y);
	}

	private static int width(Graphics2D g, String text, int style, int size) {
		return g.getFontMetrics(Ui.font(style, size, text)).stringWidth(text);
	}

	private static void middle(Graphics2D g, String text, int x, int y, int style, int size, Color color) {
		write(g, text, x - width(g, text, style, size) / 2, y, style, size, color);
	}

	// Cuts text off with an ellipsis.
	static String fit(Graphics2D g, String text, int max, int style, int size) {
		if (width(g, text, style, size) <= max) return text;
		while (!text.isEmpty() && width(g, text + "\u2026", style, size) > max) text = text.substring(0, text.length() - 1);
		return text + "\u2026";
	}

	static void card(Graphics2D g, int x, int y, int w, int h, int round, Color color, boolean on) {
		g.setColor(color);
		Ui.fillRoundRect(g, x, y, w, h, round, round);
		if (!on) return;
		g.setColor(SELECTED);
		Ui.fillRoundRect(g, x, y, w, h, round, round);
	}

	// A text button at the top of a screen.
	private static void top(Graphics2D g, String text, int x, int row, boolean on, Color color) {
		int w = width(g, text, Font.PLAIN, 10) + 10;
		if (on) card(g, x, 28, w, 16, 10, CARD, true);
		write(g, text, x + 5, 40, Font.PLAIN, 10, color);
		Phone.hit(x, 28, w, 18, row);
	}

	private static void title(Graphics2D g, String text) {
		write(g, fit(g, text, 156, Font.BOLD, 19), 12, 66, Font.BOLD, 19, Color.WHITE);
	}

	static String shortName(String name) {
		return name.length() > 18 ? name.substring(0, 17) + "\u2026" : name;
	}

	static void avatar(Graphics2D g, String name, boolean group, int x, int y, int size) {
		if (!group && Avatars.draw(g, name, x, y, size)) return;
		var old = g.getPaint();
		g.setPaint(new GradientPaint(x, y, new Color(0xA8AFBD), x, y + size, new Color(0x747A86)));
		Ui.fillOval(g, x, y, size, size);
		g.setPaint(old);
		g.setColor(Color.WHITE);
		if (group) {
			Ui.fillOval(g, x + size * 3 / 16, y + size * 5 / 16, size / 4, size / 4);
			Ui.fillOval(g, x + size * 9 / 16, y + size * 5 / 16, size / 4, size / 4);
			g.fillArc(x + size / 8, y + size * 9 / 16, size * 3 / 8, size * 3 / 8, 0, 180);
			g.fillArc(x + size / 2, y + size * 9 / 16, size * 3 / 8, size * 3 / 8, 0, 180);
		} else {
			String letter = name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase();
			int font = Math.max(7, size / 2);
			middle(g, letter, x + size / 2, y + size / 2 + font * 3 / 8, Font.BOLD, font, Color.WHITE);
		}
	}

	private static String clock(long time) {
		var when = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault());
		boolean today = when.toLocalDate().equals(java.time.LocalDate.now());
		return when.format(DateTimeFormatter.ofPattern(today ? "H:mm" : "d MMM"));
	}

	// Keeps the selected entry of a list in view and returns the first one to draw.
	private static int scrolled(int first, int total, int visible) {
		int at = Phone.cursor - first;
		if (at >= 0 && !Phone.free) Phone.scroll = Math.max(Math.min(Phone.scroll, at), at - visible + 1);
		return Phone.scroll = Math.max(0, Math.min(Phone.scroll, total - visible));
	}

	private static void inbox(Graphics2D g, List<Phone.Row> rows) {
		top(g, "\u2039 Home", 8, 0, Phone.cursor == 0, BLUE);
		// New message (a pencil) and new group (two people).
		if (Phone.cursor == 1) card(g, 150, 27, 20, 19, 10, CARD, true);
		if (Phone.cursor == 2) card(g, 126, 27, 22, 19, 10, CARD, true);
		g.setColor(BLUE);
		g.setStroke(new BasicStroke(1.4f));
		Ui.drawRoundRect(g, 154, 32, 10, 10, 4, 4);
		g.drawLine(159, 37, 167, 29);
		Ui.fillOval(g, 131, 31, 5, 5);
		g.fillArc(128, 37, 11, 9, 0, 180);
		Ui.fillOval(g, 140, 33, 4, 4);
		g.fillArc(138, 38, 9, 7, 0, 180);
		g.setStroke(new BasicStroke(1));
		Phone.hit(150, 27, 22, 20, 1);
		Phone.hit(126, 27, 23, 20, 2);
		title(g, "Messages");
		int count = rows.size() - 3;
		if (count == 0) {
			middle(g, "No messages yet", 90, 150, Font.BOLD, 11, Color.WHITE);
			middle(g, "Tap the pencil to start one", 90, 165, Font.PLAIN, 9, GREY);
		}
		int from = scrolled(3, count, 5);
		for (int i = from; i < Math.min(count, from + 5); i++) {
			Messages.Chat chat = Messages.get(rows.get(i + 3).label());
			int y = 74 + (i - from) * 43;
			if (Phone.cursor == i + 3) card(g, 4, y, 172, 42, 12, CARD, false);
			if (chat.unread > 0) {
				g.setColor(BLUE);
				Ui.fillOval(g, 7, y + 18, 6, 6);
			}
			avatar(g, chat.name, chat.group(), 16, y + 6, 30);
			String time = chat.lines.isEmpty() ? "" : clock(chat.time());
			write(g, time, 168 - width(g, time, Font.PLAIN, 8), y + 16, Font.PLAIN, 8, GREY);
			write(g, fit(g, chat.name, 112 - width(g, time, Font.PLAIN, 8), Font.BOLD, 11), 52, y + 17, Font.BOLD, 11, Color.WHITE);
			String last = chat.lines.isEmpty() ? "" : chat.lines.get(chat.lines.size() - 1).text;
			write(g, fit(g, last, 116, Font.PLAIN, 9), 52, y + 31, Font.PLAIN, 9, GREY);
			g.setColor(LINE);
			g.drawLine(52, y + 42, 172, y + 42);
			Phone.hit(4, y, 172, 42, i + 3);
		}
	}

	// Recent calls, laid out like Messages. Rows are: back, new, then one for each call.
	private static void faceTime(Graphics2D g, List<Phone.Row> rows) {
		top(g, "\u2039 Home", 8, 0, Phone.cursor == 0, BLUE);
		top(g, "+ New", 134, 1, Phone.cursor == 1, BLUE);
		title(g, "FaceTime");
		int count = rows.size() - 2;
		if (count == 0) middle(g, "No recent calls", 90, 150, Font.PLAIN, 10, GREY);
		int from = scrolled(2, count, 5);
		for (int i = from; i < Math.min(count, from + 5); i++) {
			String[] call = Call.RECENTS.get(i);
			int y = 76 + (i - from) * 40;
			if (Phone.cursor == i + 2) card(g, 4, y, 172, 39, 12, CARD, false);
			avatar(g, call[0], false, 11, y + 7, 25);
			boolean missed = call[1].equals("missed");
			write(g, fit(g, call[0], 74, Font.BOLD, 10), 43, y + 17, Font.BOLD, 10, missed ? RED : Color.WHITE);
			write(g, missed ? "Missed" : call[1].equals("incoming") ? "Incoming" : "Outgoing", 43, y + 30, Font.PLAIN, 8, GREY);
			write(g, call[2], 147 - width(g, call[2], Font.PLAIN, 8), y + 23, Font.PLAIN, 8, GREY);
			g.setColor(new Color(0x30D158));
			Ui.fillOval(g, 153, y + 11, 18, 18);
			g.setColor(Color.WHITE);
			g.fillRect(157, y + 17, 7, 6);
			g.fillPolygon(new int[] {165, 168, 168}, new int[] {y + 20, y + 17, y + 23}, 3);
			g.setColor(LINE);
			g.drawLine(43, y + 39, 172, y + 39);
			Phone.hit(4, y, 172, 39, i + 2);
		}
	}

	private static List<String> wrap(Graphics2D g, String text, int max) {
		List<String> lines = new ArrayList<>();
		String line = "";
		for (String word : text.split(" ")) {
			String next = line.isEmpty() ? word : line + " " + word;
			if (width(g, next, Font.PLAIN, 10) <= max) {
				line = next;
				continue;
			}
			if (!line.isEmpty()) lines.add(line);
			// A word wider than the bubble is split.
			while (width(g, word, Font.PLAIN, 10) > max) {
				int cut = word.length() - 1;
				while (cut > 1 && width(g, word.substring(0, cut), Font.PLAIN, 10) > max) cut--;
				lines.add(word.substring(0, cut));
				word = word.substring(cut);
			}
			line = word;
		}
		lines.add(line);
		return lines;
	}

	// One conversation. Rows are: back, send, info.
	static void thread(Graphics2D g, Messages.Chat chat, String name, String typed) {
		g.setColor(Color.BLACK);
		g.fillRect(0, 0, Phone.W, Phone.H);
		boolean group = chat != null && chat.group();
		Graphics2D m = (Graphics2D) g.create();
		m.clipRect(0, 70, Phone.W, 200);
		List<Messages.Msg> lines = chat == null ? List.of() : chat.lines;
		// Leave room for the "Will send" note so it does not cover a message.
		int y = (chat != null && Messages.waiting(chat.id) ? 259 : 267) + threadScroll, i = lines.size() - 1;
		for (; i >= 0 && y > 70; i--) {
			Messages.Msg msg = lines.get(i);
			Messages.Msg before = i > 0 ? lines.get(i - 1) : null;
			Messages.Msg after = i + 1 < lines.size() ? lines.get(i + 1) : null;
			// Extra space above and below pictures.
			if (after != null && (msg.image != null || after.image != null)) y -= 6;
			if (msg.system) {
				y -= 14;
				middle(m, fit(m, msg.text, 160, Font.PLAIN, 8), 90, y + 10, Font.PLAIN, 8, GREY);
			} else {
				// The last message of a run gets the tail, and in groups the sender's photo.
				boolean last = after == null || after.system || after.mine != msg.mine || !after.from.equals(msg.from);
				var photo = msg.image == null ? null : photo(msg.image);
				// Pictures and bubbles share the same left and right edges.
				int edge = group ? 30 : 10, x, h;
				if (photo != null) {
					double k = Math.min(110.0 / photo.getWidth(), 120.0 / photo.getHeight());
					int pw = Math.max(1, (int) (photo.getWidth() * k));
					h = Math.max(1, (int) (photo.getHeight() * k));
					y -= h;
					x = msg.mine ? 170 - pw : edge;
					Ui.picture(m, photo, x, y, pw, h, 16, Config.SHARPNESS);
				} else {
					List<String> text = wrap(m, msg.text, 112);
					int w = 14;
					h = text.size() * 12 + 8;
					for (String line : text) w = Math.max(w, width(m, line, Font.PLAIN, 10) + 16);
					y -= h;
					x = msg.mine ? 170 - w : edge;
					card(m, x, y, w, h, 18, msg.mine ? BLUE : BUBBLE, false);
					if (last) m.fillPolygon(msg.mine ? new int[] {x + w - 8, x + w + 3, x + w - 1} : new int[] {x + 8, x - 3, x + 1},
							new int[] {y + h - 2, y + h, y + h - 10}, 3);
					for (int n = 0; n < text.size(); n++) write(m, text.get(n), x + 8, y + 14 + n * 12, Font.PLAIN, 10, Color.WHITE);
				}
				if (group && !msg.mine) {
					if (last) avatar(m, msg.from, false, 7, y + h - 18, 18);
					if (before == null || before.system || before.mine || !before.from.equals(msg.from)) {
						y -= 11;
						write(m, msg.from, edge + 8, y + 8, Font.PLAIN, 7, GREY);
					}
				}
				y -= 3;
			}
			if (before == null || msg.time - before.time > 15 * 60_000) {
				y -= 14;
				middle(m, clock(msg.time), 90, y + 10, Font.BOLD, 7, GREY);
			}
		}
		m.dispose();
		// Stop at the oldest message.
		if (i < 0 && y > 72) threadScroll = Math.max(0, threadScroll - (y - 72));

		if (group && Call.state == Call.State.IDLE && Call.live(chat.id)) {
			card(g, 45, 71, 90, 18, 18, new Color(0x30D158), Phone.cursor == 6);
			middle(g, "Join call", 90, 83, Font.BOLD, 9, Color.WHITE);
			Phone.hit(45, 71, 90, 18, 6);
		}

		write(g, "\u2039", 10, 48, Font.PLAIN, 22, BLUE);
		Phone.hit(4, 28, 28, 28, 0);
		avatar(g, name, group, 78, 27, 24);
		middle(g, fit(g, name, 130, Font.PLAIN, 8) + (group ? " \u203a" : ""), 90, 63, Font.PLAIN, 8, Color.WHITE);
		Phone.hit(50, 26, 80, 40, 2);
		if (Call.state == Call.State.IDLE && chat != null) {
			// Voice call and FaceTime, top right.
			g.setColor(BLUE);
			g.setStroke(new BasicStroke(3.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.drawArc(137, 24, 18, 18, 180, 90);
			g.setStroke(new BasicStroke(1));
			Ui.fillRoundRect(g, 155, 33, 12, 10, 4, 4);
			g.fillPolygon(new int[] {168, 174, 174}, new int[] {38, 33, 43}, 3);
			Phone.hit(130, 28, 22, 22, 4);
			Phone.hit(153, 28, 24, 22, 5);
		}
		g.setColor(LINE);
		g.drawLine(0, 69, Phone.W, 69);

		g.setColor(new Color(0x3A3A3C));
		Ui.drawRoundRect(g, 32, 275, 138, 20, 20, 20);
		write(g, "+", 14, 291, Font.PLAIN, 18, BLUE);
		Phone.hit(8, 274, 22, 22, 3);
		if (chat != null && Messages.waiting(chat.id)) middle(g, "Will send when they are online", 90, 272, Font.PLAIN, 7, GREY);
		String shown = typed.isEmpty() ? "Message" : typed;
		// Long messages show their end.
		while (width(g, shown, Font.PLAIN, 10) > 106) shown = shown.substring(1);
		write(g, shown, 41, 289, Font.PLAIN, 10, typed.isEmpty() ? GREY : Color.WHITE);
		caret(g, typed.isEmpty() ? 39 : 42 + width(g, shown, Font.PLAIN, 10), 280);
		g.setColor(typed.isBlank() ? new Color(0x3A3A3C) : BLUE);
		Ui.fillOval(g, 152, 277, 16, 16);
		g.setColor(Color.WHITE);
		g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g.drawLine(160, 281, 160, 289);
		g.drawPolyline(new int[] {156, 160, 164}, new int[] {285, 281, 285}, 3);
		g.setStroke(new BasicStroke(1));
		Phone.hit(148, 273, 24, 24, 1);
	}

	static void caret(Graphics2D g, int x, int y) {
		if (System.currentTimeMillis() % 1000 >= 550) return;
		g.setColor(BLUE);
		g.fillRect(x, y, 1, 11);
	}

	private static final java.util.Map<String, java.awt.image.BufferedImage> PHOTOS = new java.util.LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(java.util.Map.Entry<String, java.awt.image.BufferedImage> e) {
			return size() > 24;
		}
	};

	private static java.awt.image.BufferedImage photo(String name) {
		return PHOTOS.computeIfAbsent(name, n -> {
			try {
				return javax.imageio.ImageIO.read(Skin.DIR.resolve(n).toFile());
			} catch (Exception e) {
				return null;
			}
		});
	}

	// Where the size slider was last drawn, or null.
	static java.awt.Rectangle slider;

	// An iPhone style grouped list. The last row is always the way back.
	private static void settings(Graphics2D g, String app, List<Phone.Row> rows) {
		int back = rows.size() - 1;
		boolean main = app.equals("Settings");
		slider = null;
		boolean volume = app.equals("Volume");
		if (volume) java.util.Arrays.fill(Volume.SLIDERS, null);
		top(g, "\u2039 " + (main ? "Home" : volume && !Volume.target.isEmpty() ? "Volume" : "Settings"), 8, back, Phone.cursor == back, BLUE);
		title(g, app.equals("Case") ? "Case color" : volume && !Volume.target.isEmpty() ? Volume.target : app);
		int[] ys = new int[back], hs = new int[back];
		int y = 0;
		for (int i = 0; i < back; i++) {
			String label = rows.get(i).label();
			boolean profile = main && i == 0;
			// A gap starts each group.
			if (label.equals("Case color") || label.endsWith("Do not disturb") || label.startsWith("Test") || label.startsWith("Remove this") || volume && i == 2) y += 9;
			ys[i] = y;
			hs[i] = profile ? 44 : label.equals("Phone size") || volume && Volume.kind(label) >= 0 ? 42 : 27;
			y += hs[i];
		}
		int view = 228, at = Math.max(0, Math.min(Phone.cursor, back - 1));
		if (back > 0 && !Phone.free) Phone.scroll = Math.max(Math.min(Phone.scroll, ys[at]), ys[at] + hs[at] - view);
		Phone.scroll = Math.max(0, Math.min(Phone.scroll, y - view));
		Graphics2D c = (Graphics2D) g.create();
		c.clipRect(0, 72, Phone.W, view);
		// One rounded card behind each group of rows.
		for (int first = 0, i = 0; i < back; i++) {
			if (i + 1 < back && ys[i + 1] == ys[i] + hs[i]) continue;
			card(c, 9, 72 + ys[first] - Phone.scroll, 162, ys[i] + hs[i] - ys[first], 12, CARD, false);
			first = i + 1;
		}
		for (int i = 0; i < back; i++) {
			int top = 72 + ys[i] - Phone.scroll, h = hs[i];
			if (top + h < 72 || top > 72 + view) continue;
			String label = rows.get(i).label();
			boolean ticked = label.startsWith("\u2713 "), profile = main && i == 0;
			if (ticked) label = label.substring(2);
			if (Phone.cursor == i) card(c, 11, top + 1, 158, h - 2, 9, LINE, true);
			if (i + 1 < back && ys[i + 1] == ys[i] + h) {
				c.setColor(new Color(0x38383A));
				c.drawLine(18, top + h - 1, 171, top + h - 1);
			}
			if (profile) {
				avatar(c, Messages.me(), false, 15, top + 5, 34);
				write(c, fit(c, Messages.me(), 100, Font.BOLD, 12), 56, top + 20, Font.BOLD, 12, Color.WHITE);
				write(c, "Change photo", 56, top + 33, Font.PLAIN, 9, GREY);
			} else {
				int x = 17;
				if (main) {
					card(c, 15, top + 5, 17, 17, 7, iconColor(label), false);
					middle(c, label.substring(0, 1), 23, top + 17, Font.BOLD, 10, Color.WHITE);
					x = 38;
				} else if (app.equals("Case")) {
					card(c, 15, top + 6, 15, 15, 15, rows.get(i).color(), false);
					x = 36;
				}
				write(c, fit(c, label, main ? 108 : 122, Font.PLAIN, 10), x, top + 17, Font.PLAIN, 10, label.startsWith("+") ? BLUE : label.startsWith("Remove this") ? RED : Color.WHITE);
			}
			if (label.equals("Do not disturb") || label.equals("Auto update") || label.equals("Blocky style")) {
				card(c, 135, top + 5, 30, 17, 17, ticked ? new Color(0x34C759) : new Color(0x39393D), false);
				c.setColor(Color.WHITE);
				Ui.fillOval(c, ticked ? 149 : 137, top + 7, 13, 13);
			} else if (label.equals("Phone size")) {
				String percent = Config.size + "%";
				write(c, percent, 162 - width(c, percent, Font.PLAIN, 9), top + 17, Font.PLAIN, 9, GREY);
				int knob = 20 + (Config.size - Config.MIN_SIZE) * 140 / (100 - Config.MIN_SIZE);
				card(c, 20, top + 29, 140, 4, 4, new Color(0x48484A), false);
				card(c, 20, top + 29, knob - 20, 4, 4, BLUE, false);
				c.setColor(Color.WHITE);
				Ui.fillOval(c, knob - 7, top + 24, 14, 14);
				int from = Math.max(72, top), to = Math.min(72 + view, top + h);
				if (to > from) slider = new java.awt.Rectangle(9, from, 162, to - from);
			} else if (volume && Volume.kind(label) >= 0) {
				int kind = Volume.kind(label), value = Volume.get(Volume.target, kind);
				String percent = value + "%";
				write(c, percent, 162 - width(c, percent, Font.PLAIN, 9), top + 17, Font.PLAIN, 9, GREY);
				int knob = 20 + value * 140 / Volume.MOST;
				card(c, 20, top + 29, 140, 4, 4, new Color(0x48484A), false);
				card(c, 20, top + 29, knob - 20, 4, 4, BLUE, false);
				c.setColor(Color.WHITE);
				Ui.fillOval(c, knob - 7, top + 24, 14, 14);
				int from = Math.max(72, top), to = Math.min(72 + view, top + h);
				if (to > from) Volume.SLIDERS[kind] = new java.awt.Rectangle(9, from, 162, to - from);
			} else if (label.equals("Noise filter")) {
				// Off, Low or High, on the right where it is never cut off.
				String level = Config.noiseName();
				write(c, level, 162 - width(c, level, Font.PLAIN, 9), top + 17, Font.PLAIN, 9, Config.noise > 0 ? BLUE : GREY);
			} else if (ticked) write(c, "\u2713", 156, top + 18, Font.BOLD, 12, BLUE);
			else if (main) write(c, "\u203a", 161, top + h / 2 + 5, Font.PLAIN, 15, GREY);
			int from = Math.max(72, top), to = Math.min(72 + view, top + h);
			if (to > from) Phone.hit(9, from, 162, to - from, i);
		}
		c.dispose();
	}

	private static Color iconColor(String label) {
		if (label.startsWith("Case")) return new Color(0xFF9F0A);
		if (label.startsWith("Back")) return new Color(0x32ADE6);
		if (label.startsWith("Blocky")) return new Color(0x34785A);
		if (label.startsWith("Ring") || label.startsWith("Notif")) return RED;
		if (label.startsWith("Do not")) return new Color(0x5E5CE6);
		if (label.startsWith("Test")) return new Color(0x30D158);
		if (label.startsWith("Relay")) return BLUE;
		return GREY;
	}

	// Rows are: back, hide alerts, pin, contact, block, delete.
	private static void details(Graphics2D g) {
		Messages.Chat chat = Messages.get(Phone.selected);
		top(g, "\u2039 Back", 8, 0, Phone.cursor == 0, BLUE);
		if (chat == null) return;
		middle(g, "Details", 90, 40, Font.BOLD, 11, Color.WHITE);
		avatar(g, chat.name, false, 68, 50, 44);
		middle(g, chat.name, 90, 108, Font.BOLD, 13, Color.WHITE);
		String[] labels = {"Hide Alerts", "Pin", "Contact", Privacy.blocked(chat.name) ? "Unblock Contact" : "Block Contact", "Delete Conversation"};
		for (int i = 0; i < 5; i++) {
			int y = 120 + i * 32 + (i > 1 ? 8 : 0);
			card(g, 9, y, 162, 29, 12, CARD, Phone.cursor == i + 1);
			write(g, labels[i], 18, y + 19, Font.PLAIN, 10, i > 2 ? RED : Color.WHITE);
			if (i < 2) {
				boolean on = i == 0 ? chat.hide : chat.pin;
				card(g, 135, y + 6, 30, 17, 17, on ? new Color(0x34C759) : new Color(0x39393D), false);
				g.setColor(Color.WHITE);
				Ui.fillOval(g, on ? 149 : 137, y + 8, 13, 13);
			}
			Phone.hit(9, y, 162, 29, i + 1);
		}
	}

	private static void contacts(Graphics2D g, List<Phone.Row> rows) {
		top(g, "\u2039 Home", 8, 0, Phone.cursor == 0, BLUE);
		top(g, "+ Add", 134, 1, Phone.cursor == 1, BLUE);
		title(g, "Contacts");
		card(g, 10, 74, 160, 18, 10, CARD, false);
		write(g, Phone.typed.isEmpty() ? "Search or type a new name" : fit(g, Phone.typed, 146, Font.PLAIN, 9), 18, 86, Font.PLAIN, 9,
				Phone.typed.isEmpty() ? GREY : Color.WHITE);
		caret(g, 16 + (Phone.typed.isEmpty() ? 0 : Math.min(146, width(g, Phone.typed, Font.PLAIN, 9)) + 3), 77);
		int count = rows.size() - 2;
		if (count == 0) middle(g, Phone.typed.isEmpty() ? "No contacts yet" : "Tap + Add to save this name", 90, 150, Font.PLAIN, 9, GREY);
		int from = scrolled(2, count, 6);
		for (int i = from; i < Math.min(count, from + 6); i++) person(g, rows.get(i + 2).label(), i + 2, 96 + (i - from) * 32);
	}

	// A contact in a list, with a green dot when they can be reached.
	private static void person(Graphics2D g, String name, int row, int y) {
		if (Phone.cursor == row) card(g, 4, y, 172, 31, 10, CARD, false);
		avatar(g, name, false, 12, y + 4, 23);
		write(g, name, 43, y + 19, Font.PLAIN, 11, Color.WHITE);
		if (Phone.online(name)) {
			g.setColor(new Color(0x30D158));
			Ui.fillOval(g, 31, y + 21, 6, 6);
		}
		g.setColor(LINE);
		g.drawLine(43, y + 31, 172, y + 31);
		Phone.hit(4, y, 172, 31, row);
	}

	// Rows are: back, message, call, video, block, remove.
	private static void person(Graphics2D g, List<Phone.Row> rows) {
		String name = Phone.selected;
		top(g, "\u2039 Contacts", 8, 0, Phone.cursor == 0, BLUE);
		avatar(g, name, false, 60, 52, 60);
		middle(g, name, 90, 130, Font.BOLD, 16, Color.WHITE);
		middle(g, Phone.online(name) ? "Online" : "Offline", 90, 144, Font.PLAIN, 9, GREY);
		for (int i = 0; i < 3; i++) {
			int x = 11 + i * 54;
			card(g, x, 154, 50, 36, 14, CARD, Phone.cursor == i + 1);
			middle(g, rows.get(i + 1).label(), x + 25, 182, Font.PLAIN, 8, BLUE);
			g.setColor(BLUE);
			if (i == 0) {
				Ui.fillOval(g, x + 18, 160, 14, 11);
				g.fillPolygon(new int[] {x + 20, x + 19, x + 25}, new int[] {167, 173, 170}, 3);
			} else if (i == 1) {
				g.setStroke(new BasicStroke(3.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.drawArc(x + 21, 153, 18, 18, 180, 90);
				g.setStroke(new BasicStroke(1));
			} else {
				Ui.fillRoundRect(g, x + 16, 161, 13, 11, 4, 4);
				g.fillPolygon(new int[] {x + 30, x + 35, x + 35}, new int[] {166, 162, 171}, 3);
			}
			Phone.hit(x, 154, 50, 36, i + 1);
		}
		for (int i = 4; i < 6; i++) {
			int y = 208 + (i - 4) * 34;
			card(g, 11, y, 158, 28, 14, CARD, Phone.cursor == i);
			write(g, rows.get(i).label(), 22, y + 18, Font.PLAIN, 10, i == 5 ? RED : BLUE);
			Phone.hit(11, y, 158, 28, i);
		}
	}

	private static void newGroup(Graphics2D g, List<Phone.Row> rows) {
		top(g, "Cancel", 8, 0, Phone.cursor == 0, BLUE);
		top(g, "Create", 132, 1, Phone.cursor == 1, PICKED.size() >= 2 ? BLUE : GREY);
		title(g, "New Group");
		card(g, 10, 74, 160, 18, 10, CARD, false);
		write(g, Phone.typed.isEmpty() ? "Group name (optional)" : fit(g, Phone.typed, 146, Font.PLAIN, 9), 18, 86, Font.PLAIN, 9,
				Phone.typed.isEmpty() ? GREY : Color.WHITE);
		caret(g, 16 + (Phone.typed.isEmpty() ? 0 : Math.min(146, width(g, Phone.typed, Font.PLAIN, 9)) + 3), 77);
		int count = rows.size() - 2;
		middle(g, count < 2 ? "Add two contacts first" : "Pick 2 to 7 people (" + PICKED.size() + ")", 90, 104, Font.PLAIN, 8, GREY);
		int from = scrolled(2, count, 5);
		for (int i = from; i < Math.min(count, from + 5); i++) {
			String name = rows.get(i + 2).label();
			int y = 110 + (i - from) * 32;
			person(g, name, i + 2, y);
			g.setColor(PICKED.contains(name) ? BLUE : GREY);
			if (PICKED.contains(name)) {
				Ui.fillOval(g, 154, y + 9, 13, 13);
				g.setColor(Color.WHITE);
				g.drawPolyline(new int[] {157, 160, 164}, new int[] {y + 15, y + 18, y + 13}, 3);
			} else Ui.drawOval(g, 154, y + 9, 13, 13);
		}
	}

	// Rows are: back, leave, rename, video, audio, then for the owner: delete, add, and each other member.
	private static void groupInfo(Graphics2D g) {
		Messages.Chat chat = Messages.get(Phone.selected);
		top(g, "\u2039 Back", 8, 0, Phone.cursor == 0, BLUE);
		if (chat == null) return;
		title(g, chat.name);
		card(g, 10, 73, 114, 19, 10, CARD, false);
		write(g, Phone.typed.isEmpty() ? "New group name" : fit(g, Phone.typed, 100, Font.PLAIN, 9), 18, 86, Font.PLAIN, 9, Phone.typed.isEmpty() ? GREY : Color.WHITE);
		caret(g, 16 + (Phone.typed.isEmpty() ? 0 : Math.min(100, width(g, Phone.typed, Font.PLAIN, 9)) + 3), 77);
		button(g, "Rename", 128, 73, 42, 2, BLUE);
		button(g, "Video call", 10, 96, 77, 3, new Color(0x30D158));
		button(g, "Voice call", 93, 96, 77, 4, new Color(0x30D158));
		boolean owner = Messages.owns(chat);
		int remove = 7;
		for (int i = 0; i < Math.min(8, chat.members.size()); i++) {
			String name = chat.members.get(i);
			int y = 122 + i * 18;
			avatar(g, name, false, 14, y + 1, 15);
			write(g, name.equalsIgnoreCase(Messages.me()) ? name + " (you)" : name, 36, y + 12, Font.PLAIN, 9, Color.WHITE);
			if (owner && !name.equalsIgnoreCase(Messages.me())) {
				if (Phone.cursor == remove) card(g, 150, y + 1, 20, 16, 8, CARD, true);
				middle(g, "\u2715", 160, y + 12, Font.PLAIN, 9, RED);
				Phone.hit(150, y, 20, 18, remove++);
			}
		}
		if (!owner) {
			button(g, "Leave group", 11, 272, 158, 1, RED);
			return;
		}
		button(g, "Add", 11, 272, 50, 6, BLUE);
		button(g, "Leave", 65, 272, 50, 1, RED);
		button(g, Phone.sure ? "Sure?" : "Delete", 119, 272, 50, 5, RED);
	}

	private static void button(Graphics2D g, String text, int x, int y, int w, int row, Color color) {
		card(g, x, y, w, 20, 12, CARD, Phone.cursor == row);
		middle(g, text, x + w / 2, y + 13, Font.PLAIN, 9, color);
		Phone.hit(x, y, w, 20, row);
	}

	// Rows are: back, clear, then one for each notification.
	private static void notifications(Graphics2D g, List<Phone.Row> rows) {
		top(g, "\u2039 Home", 8, 0, Phone.cursor == 0, BLUE);
		top(g, "Clear", 138, 1, Phone.cursor == 1, BLUE);
		title(g, "Notifications");
		int count = rows.size() - 2;
		if (count == 0) middle(g, "No notifications", 90, 150, Font.PLAIN, 10, GREY);
		int from = scrolled(2, count, 5);
		for (int i = from; i < Math.min(count, from + 5); i++) {
			int y = 76 + (i - from) * 44;
			note(g, Notify.LIST.get(i), y, Phone.cursor == i + 2);
			Phone.hit(9, y, 162, 40, i + 2);
		}
	}

	static void note(Graphics2D g, Notify.Note note, int y, boolean on) {
		card(g, 9, y, 162, 40, 18, new Color(0x2C2C2E), on);
		boolean update = note.chat().equals("update");
		g.setColor(new Color(update ? 0x636366 : 0x30D158));
		Ui.fillRoundRect(g, 16, y + 9, 22, 22, 8, 8);
		g.setColor(Color.WHITE);
		if (update) middle(g, "\u2193", 27, y + 26, Font.BOLD, 16, Color.WHITE);
		else {
			Ui.fillOval(g, 20, y + 14, 14, 11);
			g.fillPolygon(new int[] {22, 21, 27}, new int[] {y + 21, y + 27, y + 24}, 3);
		}
		String time = clock(note.time());
		write(g, time, 163 - width(g, time, Font.PLAIN, 7), y + 16, Font.PLAIN, 7, GREY);
		write(g, fit(g, note.title(), 90, Font.BOLD, 10), 44, y + 17, Font.BOLD, 10, Color.WHITE);
		write(g, fit(g, note.body(), 119, Font.PLAIN, 9), 44, y + 31, Font.PLAIN, 9, new Color(0xD1D1D6));
	}
}
