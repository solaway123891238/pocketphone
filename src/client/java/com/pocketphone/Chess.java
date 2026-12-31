package com.pocketphone;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;

// Chess against your contacts. Moves travel like texts, so they wait for someone who is offline.
final class Chess {
	static final class Game {
		String id, opponent, result = "";
		// Whoever sends the challenge plays white.
		boolean white, accepted;
		List<String> moves = new ArrayList<>();
		// How strong the computer is, when you play against it.
		int level = 1;
		private transient boolean thinking;

		boolean bot() {
			return ChessBot.NAME.equals(opponent);
		}
		// A move lined up while it is their turn, or empty.
		String premove = "";
		private transient ChessBoard board;
		private transient List<ChessBoard.Move> legal;

		ChessBoard board() {
			if (board == null) {
				board = new ChessBoard();
				for (String text : moves) {
					var move = board.find(text);
					if (move != null) board.play(move);
				}
			}
			return board;
		}

		private List<ChessBoard.Move> legal() {
			if (legal == null) legal = board().moves();
			return legal;
		}

		boolean over() {
			return !result.isEmpty();
		}

		boolean myTurn() {
			return accepted && !over() && board().white == white;
		}
	}

	private static final Map<String, Game> GAMES = load();
	// The board on screen, or null for the list of games.
	static Game open;
	private static int picked = -1;
	private static char promote = 'q';
	private static boolean sure;
	private static final int LEFT = 10, TOP = 70, SIDE = 20;

	private static Map<String, Game> load() {
		try {
			Map<String, Game> games = new Gson().fromJson(Config.read("chess.json"), new TypeToken<LinkedHashMap<String, Game>>() {}.getType());
			if (games != null) return games;
		} catch (Exception e) {
			e.printStackTrace();
		}
		return new LinkedHashMap<>();
	}

	private static void save() {
		Config.write("chess.json", new Gson().toJson(GAMES));
	}

	static Game with(String name) {
		return GAMES.get(name.toLowerCase());
	}

	static void show(String name) {
		open = with(name);
		picked = -1;
		sure = false;
		Notify.dismiss("chess:" + name.toLowerCase());
		Phone.go("Chess");
		if (open != null) Phone.cursor = 52;
	}

	private static int level = 1;

	private static void playBot() {
		Game game = new Game();
		game.id = UUID.randomUUID().toString().substring(0, 8);
		game.opponent = ChessBot.NAME;
		game.white = true;
		game.accepted = true;
		game.level = level;
		GAMES.put(ChessBot.NAME.toLowerCase(), game);
		save();
		show(ChessBot.NAME);
	}

	// Works out the computer's reply away from the game's own thread.
	private static void think(Game game) {
		if (!game.bot() || game.thinking || game.over() || game.board().white == game.white) return;
		game.thinking = true;
		ChessBoard copy = game.board().copy();
		int number = game.moves.size(), strength = game.level;
		Thread thread = new Thread(() -> {
			var move = ChessBot.choose(copy, strength);
			Minecraft.getInstance().execute(() -> {
				game.thinking = false;
				// The game may have been resigned or replaced while it was thinking.
				if (move == null || with(game.opponent) != game || game.over() || game.moves.size() != number) return;
				apply(game, move);
				boolean premoved = playPremove(game);
				changed(game, game.over() ? game.result : premoved ? "moved. Your premove was played" : "moved. Your turn");
				think(game);
			});
		}, "phone-chess");
		thread.setDaemon(true);
		thread.setPriority(Thread.NORM_PRIORITY - 1);
		thread.start();
	}

	static void invite(String name) {
		if (name.equalsIgnoreCase(ChessBot.NAME)) {
			playBot();
			return;
		}
		Game old = with(name);
		if (old != null && !old.over()) {
			show(name);
			return;
		}
		Game game = new Game();
		game.id = UUID.randomUUID().toString().substring(0, 8);
		game.opponent = name;
		game.white = true;
		GAMES.put(name.toLowerCase(), game);
		save();
		// Anything still waiting from an older game is out of date.
		Messages.drop("chess:" + name.toLowerCase());
		tell(game, "invite", "");
		show(name);
	}

	private static void tell(Game game, String type, String text) {
		// Nothing is sent anywhere when you play the computer.
		if (game.bot()) return;
		Messages.post(game.opponent, "chess:" + game.opponent.toLowerCase(), Messages.chessPacket(game.id, type, text));
	}

	// Everything here comes from another player, so check all of it.
	static void receive(String from, String id, String type, String text) {
		if (!id.matches("[0-9a-f]{8}")) return;
		Game game = with(from);
		if (type.equals("invite")) {
			// You challenged each other at the same moment: the first name in the alphabet keeps theirs.
			if (game != null && !game.accepted && !game.over() && game.white && Messages.me().compareToIgnoreCase(from) < 0) return;
			if (game != null) Messages.drop("chess:" + from.toLowerCase());
			game = new Game();
			game.id = id;
			game.opponent = from;
			GAMES.put(from.toLowerCase(), game);
			if (open != null && open.opponent.equalsIgnoreCase(from)) open = game;
			changed(game, "wants to play chess");
			return;
		}
		if (game == null || !game.id.equals(id) || game.over()) return;
		switch (type) {
			case "accept" -> {
				if (!game.white || game.accepted) return;
				game.accepted = true;
				changed(game, "accepted. Your move");
			}
			case "decline" -> {
				if (game.accepted) return;
				game.result = "Declined";
				changed(game, "declined your game");
			}
			case "cancel" -> {
				if (game.accepted || game.white) return;
				game.result = "Cancelled";
				changed(game, "cancelled the challenge");
			}
			case "resign" -> {
				game.result = "You won";
				changed(game, "resigned. You won");
			}
			case "move" -> {
				String[] part = text.split(" ");
				if (part.length != 2 || !game.accepted || game.board().white == game.white
						|| !part[0].equals(String.valueOf(game.moves.size()))) return;
				var move = game.board().find(part[1]);
				if (move == null) return;
				apply(game, move);
				boolean premoved = playPremove(game);
				changed(game, game.over() ? game.result : premoved ? "moved. Your premove was played" : "moved. Your turn");
			}
			default -> {}
		}
	}

	private static void changed(Game game, String news) {
		save();
		boolean watching = open == game && Phone.on("Chess") && Minecraft.getInstance().gui.screen() instanceof PhoneScreen;
		if (!watching) Notify.add(game.opponent, news, "chess:" + game.opponent.toLowerCase());
		if (open == game) picked = -1;
		Phone.poke();
	}

	private static void apply(Game game, ChessBoard.Move move) {
		ChessBoard board = game.board();
		board.play(move);
		game.moves.add(move.text());
		game.legal = null;
		if (game.legal().isEmpty()) game.result = !board.inCheck() ? "Stalemate" : board.white == game.white ? "You lost" : "You won";
		else if (board.quiet >= 100 || board.bare()) game.result = "Draw";
	}

	// Plays the lined up move if their move left it legal, and drops it otherwise.
	private static boolean playPremove(Game game) {
		String next = game.premove;
		game.premove = "";
		if (next == null || next.isEmpty() || game.over()) return false;
		var move = game.board().find(next);
		if (move == null) return false;
		int number = game.moves.size();
		apply(game, move);
		tell(game, "move", number + " " + move.text());
		return true;
	}

	// While they think: pick your piece, then where it should go. Any tap cancels a premove.
	private static void line(int square) {
		if (!open.premove.isEmpty()) {
			open.premove = "";
			picked = -1;
			save();
			return;
		}
		ChessBoard board = open.board();
		if (picked >= 0 && board.couldReach(picked, square)) {
			boolean last = Character.toLowerCase(board.squares[picked]) == 'p' && (square / 8 == 0 || square / 8 == 7);
			open.premove = new ChessBoard.Move(picked, square, last ? promote : (char) 0).text();
			picked = -1;
			save();
			return;
		}
		char piece = board.squares[square];
		picked = piece != 0 && ChessBoard.isWhite(piece) == open.white && picked != square ? square : -1;
	}

	// Arrows are drawn with the right button. Only you see them.
	private static final List<int[]> ARROWS = new ArrayList<>();
	private static Game drawnFor;
	private static int arrowFrom = -1, arrowTo = -1;

	private static int squareAt(double x, double y) {
		if (x < LEFT || y < TOP || x >= LEFT + 8 * SIDE || y >= TOP + 8 * SIDE) return -1;
		return square((int) (y - TOP) / SIDE * 8 + (int) (x - LEFT) / SIDE);
	}

	// True if an arrow was started on the board.
	static boolean press(double x, double y) {
		if (open == null || !Phone.on("Chess")) return false;
		arrowFrom = arrowTo = squareAt(x, y);
		return arrowFrom >= 0;
	}

	static void drag(double x, double y) {
		if (open == null) return;
		arrowTo = squareAt(x, y);
		Phone.poke();
	}

	// False if this was a plain right click with nothing to clear, which goes back.
	static boolean release() {
		int from = arrowFrom, to = arrowTo;
		arrowFrom = arrowTo = -1;
		Phone.poke();
		if (from >= 0 && to >= 0 && from != to) {
			// Drawing the same arrow again removes it.
			if (!ARROWS.removeIf(a -> a[0] == from && a[1] == to)) ARROWS.add(new int[] {from, to});
			return true;
		}
		if (ARROWS.isEmpty() || to != from) return to != from;
		ARROWS.clear();
		return true;
	}

	private static void arrow(Graphics2D g, int from, int to) {
		double x = centre(from, true), y = centre(from, false), endX = centre(to, true), endY = centre(to, false);
		double angle = Math.atan2(endY - y, endX - x);
		double neckX = endX - Math.cos(angle) * 8, neckY = endY - Math.sin(angle) * 8;
		g.setColor(new Color(255, 160, 0, 200));
		g.setStroke(new BasicStroke(3.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g.draw(new java.awt.geom.Line2D.Double(x, y, neckX, neckY));
		g.setStroke(new BasicStroke(1));
		var head = new java.awt.geom.Path2D.Double();
		head.moveTo(endX, endY);
		head.lineTo(neckX - Math.sin(angle) * 5, neckY + Math.cos(angle) * 5);
		head.lineTo(neckX + Math.sin(angle) * 5, neckY - Math.cos(angle) * 5);
		head.closePath();
		g.fill(head);
	}

	private static double centre(int square, boolean across) {
		// Turning a board square back into a screen square.
		int screen = open.white ? (7 - square / 8) * 8 + square % 8 : square / 8 * 8 + 7 - square % 8;
		return across ? LEFT + screen % 8 * SIDE + SIDE / 2.0 : TOP + screen / 8 * SIDE + SIDE / 2.0;
	}

	// Screen squares count from the top left. Your own pieces are at the bottom.
	private static int square(int screen) {
		return open.white ? (7 - screen / 8) * 8 + screen % 8 : screen / 8 * 8 + 7 - screen % 8;
	}

	private static void tap(int screen) {
		sure = false;
		ARROWS.clear();
		int square = square(screen);
		if (!open.myTurn()) {
			if (open.accepted && !open.over()) line(square);
			return;
		}
		if (picked >= 0) {
			for (var move : open.legal()) {
				if (move.from() != picked || move.to() != square || move.promote() != 0 && move.promote() != promote) continue;
				int number = open.moves.size();
				apply(open, move);
				picked = -1;
				save();
				tell(open, "move", number + " " + move.text());
				think(open);
				return;
			}
		}
		char piece = open.board().squares[square];
		picked = piece != 0 && ChessBoard.isWhite(piece) == open.white && picked != square ? square : -1;
	}

	static void rows(List<Phone.Row> rows) {
		if (open == null) {
			rows.add(new Phone.Row("Challenge a contact", Screens.BLUE, () -> Phone.contacts("chess")));
			rows.add(new Phone.Row("Play the bot", Screens.BLUE, () -> {
				Game old = with(ChessBot.NAME);
				if (old != null && !old.over()) show(ChessBot.NAME);
				else playBot();
			}));
			rows.add(new Phone.Row("Bot level: " + ChessBot.LEVELS[level], Screens.GREY, () -> level = (level + 1) % 3));
			for (Game game : GAMES.values()) {
				String state = game.over() ? game.result : game.myTurn() ? "your turn" : game.accepted ? "their turn" : game.white ? "waiting" : "challenge!";
				rows.add(new Phone.Row(Screens.shortName(game.opponent) + " - " + state, Screens.GREY, () -> show(game.opponent)));
			}
			return;
		}
		for (int i = 0; i < 64; i++) {
			int screen = i;
			rows.add(new Phone.Row("square " + i, Screens.GREY, () -> tap(screen)));
		}
		Game game = open;
		if (game.over()) rows.add(new Phone.Row("Rematch", Screens.BLUE, () -> invite(game.opponent)));
		else if (!game.accepted && !game.white) {
			rows.add(new Phone.Row("Accept", new Color(0x30D158), () -> {
				game.accepted = true;
				save();
				tell(game, "accept", "");
			}));
			rows.add(new Phone.Row("Decline", Screens.RED, () -> {
				game.result = "Declined";
				save();
				tell(game, "decline", "");
			}));
		} else if (!game.accepted) {
			rows.add(new Phone.Row("Cancel challenge", Screens.RED, () -> {
				game.result = "Cancelled";
				save();
				tell(game, "cancel", "");
			}));
		} else {
			// Resigning takes two taps.
			rows.add(new Phone.Row(sure ? "Sure?" : "Resign", Screens.RED, () -> {
				if (!sure) {
					sure = true;
					return;
				}
				sure = false;
				game.result = "You lost";
				save();
				tell(game, "resign", "");
			}));
			String name = promote == 'q' ? "Queen" : promote == 'r' ? "Rook" : promote == 'b' ? "Bishop" : "Knight";
			rows.add(new Phone.Row("Promote: " + name, Screens.GREY, () -> promote = "qrbn".charAt(("qrbn".indexOf(promote) + 1) % 4)));
		}
		rows.add(new Phone.Row("Games", Screens.GREY, () -> {
			open = null;
			Phone.go("Chess");
		}));
	}

	// The board. The rows are the 64 squares, then the buttons, then Home.
	static void paint(Graphics2D g, List<Phone.Row> rows) {
		Game game = open;
		ChessBoard board = game.board();
		// Picks up again if you left the game while it was the computer's turn.
		think(game);
		if (drawnFor != game) {
			drawnFor = game;
			ARROWS.clear();
		}
		g.setColor(Color.BLACK);
		g.fillRect(0, 0, Phone.W, Phone.H);
		int back = rows.size() - 2;
		if (Phone.cursor == back) Screens.card(g, 8, 28, 44, 16, 10, Screens.CARD, true);
		Screens.write(g, "\u2039 Games", 13, 40, Font.PLAIN, 10, Screens.BLUE);
		Phone.hit(8, 28, 44, 18, back);
		centred(g, Screens.shortName(game.opponent), 50, Font.BOLD, 12, Color.WHITE);
		String state = game.over() ? game.result : !game.accepted ? game.white ? "Waiting for them to accept" : "You are challenged"
				: (game.myTurn() ? "Your move" : game.premove.isEmpty() ? "Their move" : "Premove set") + (board.inCheck() ? " - check" : "");
		centred(g, state, 63, Font.PLAIN, 8, Screens.GREY);
		String last = game.moves.isEmpty() ? "" : game.moves.get(game.moves.size() - 1);
		for (int screen = 0; screen < 64; screen++) {
			int square = square(screen), x = LEFT + screen % 8 * SIDE, y = TOP + screen / 8 * SIDE;
			g.setColor((screen / 8 + screen % 8) % 2 == 0 ? new Color(0xE9D8B4) : new Color(0xA87C55));
			g.fillRect(x, y, SIDE, SIDE);
			if (!last.isEmpty() && (square == index(last, 0) || square == index(last, 2))) fill(g, x, y, new Color(255, 225, 60, 110));
			if (!game.premove.isEmpty() && !game.over() && (square == index(game.premove, 0) || square == index(game.premove, 2)))
				fill(g, x, y, new Color(175, 82, 222, 160));
			if (square == picked) fill(g, x, y, new Color(10, 132, 255, 150));
			if (board.inCheck() && square == board.king(board.white)) fill(g, x, y, new Color(255, 40, 40, 150));
			char piece = board.squares[square];
			if (piece != 0) piece(g, piece, x + SIDE / 2, y + SIDE / 2, 18);
			// Dots show where the picked piece can go, or could be premoved.
			if (picked >= 0 && (game.myTurn() ? game.legal().stream().anyMatch(m -> m.from() == picked && m.to() == square)
					: board.couldReach(picked, square))) {
				g.setColor(new Color(10, 90, 40, 170));
				if (piece == 0) Ui.fillOval(g, x + 7, y + 7, 6, 6);
				else Ui.drawOval(g, x + 1, y + 1, SIDE - 3, SIDE - 3);
			}
			Phone.hit(x, y, SIDE, SIDE, screen);
		}
		for (int[] a : ARROWS) arrow(g, a[0], a[1]);
		if (arrowFrom >= 0 && arrowTo >= 0 && arrowFrom != arrowTo) arrow(g, arrowFrom, arrowTo);
		if (Phone.cursor < 64) {
			g.setColor(Color.WHITE);
			g.setStroke(new BasicStroke(1.5f));
			g.drawRect(LEFT + Phone.cursor % 8 * SIDE, TOP + Phone.cursor / 8 * SIDE, SIDE - 1, SIDE - 1);
			g.setStroke(new BasicStroke(1));
		}
		// Every button between the board and "Games".
		int buttons = back - 64;
		for (int i = 0; i < buttons; i++) {
			Phone.Row row = rows.get(64 + i);
			int w = buttons == 1 ? 160 : 77, x = LEFT + i * 83, y = 242;
			Screens.card(g, x, y, w, 24, 12, Screens.CARD, Phone.cursor == 64 + i);
			Color ink = row.color() == Screens.GREY ? Color.WHITE : row.color();
			Screens.write(g, row.label(), x + (w - g.getFontMetrics(Ui.font(Font.BOLD, 9, row.label())).stringWidth(row.label())) / 2, y + 15, Font.BOLD, 9, ink);
			Phone.hit(x, y, w, 24, 64 + i);
		}
	}

	private static int index(String move, int at) {
		return (move.charAt(at + 1) - '1') * 8 + move.charAt(at) - 'a';
	}

	private static void fill(Graphics2D g, int x, int y, Color color) {
		g.setColor(color);
		g.fillRect(x, y, SIDE, SIDE);
	}

	private static void centred(Graphics2D g, String text, int y, int style, int size, Color color) {
		Screens.write(g, text, 90 - g.getFontMetrics(Ui.font(style, size, text)).stringWidth(text) / 2, y, style, size, color);
	}

	// The solid chess symbol, filled white or black with an edge of the other shade.
	static void piece(Graphics2D g, char piece, int cx, int cy, int size) {
		int kind = "kqrbnp".indexOf(Character.toLowerCase(piece));
		Font font = new Font(Font.SANS_SERIF, Font.PLAIN, size);
		String symbol = String.valueOf("\u265A\u265B\u265C\u265D\u265E\u265F".charAt(kind));
		// A computer without the symbols gets letters instead.
		if (font.canDisplayUpTo(symbol) >= 0) {
			symbol = String.valueOf("KQRBNP".charAt(kind));
			font = font.deriveFont(Font.BOLD);
		}
		var shape = font.createGlyphVector(g.getFontRenderContext(), symbol).getOutline();
		var box = shape.getBounds2D();
		Graphics2D p = (Graphics2D) g.create();
		p.translate(cx - box.getCenterX(), cy - box.getCenterY());
		p.setColor(ChessBoard.isWhite(piece) ? new Color(0x202024) : new Color(0xE8E8EC));
		p.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		p.draw(shape);
		p.setColor(ChessBoard.isWhite(piece) ? Color.WHITE : new Color(0x202024));
		p.fill(shape);
		p.dispose();
	}
}
