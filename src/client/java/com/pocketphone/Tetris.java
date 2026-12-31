package com.pocketphone;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.util.Random;
import org.lwjgl.glfw.GLFW;

// Falling blocks on a 10 by 20 board.
final class Tetris {
	private static final int COLS = 10, ROWS = 20, CELL = 8, LEFT = 26, TOP = 52;
	// Each shape is a list of x,y squares in a box of the given size.
	private static final int[][] SHAPES = {
			{0, 1, 1, 1, 2, 1, 3, 1}, {0, 0, 1, 0, 0, 1, 1, 1}, {1, 0, 0, 1, 1, 1, 2, 1}, {1, 0, 2, 0, 0, 1, 1, 1},
			{0, 0, 1, 0, 1, 1, 2, 1}, {0, 0, 0, 1, 1, 1, 2, 1}, {2, 0, 0, 1, 1, 1, 2, 1}};
	private static final int[] BOX = {4, 2, 3, 3, 3, 3, 3};
	private static final int[] COLORS = {0x32ADE6, 0xFFD60A, 0xBF5AF2, 0x30D158, 0xFF453A, 0x0A84FF, 0xFF9F0A};
	private static final Random RANDOM = new Random();
	private static final int[][] BOARD = new int[ROWS][COLS];
	private static int[] piece;
	private static int kind, next, x, y, score, best, lines, wait;
	private static boolean running, over;

	static void stop() {
		running = over = false;
		piece = null;
		for (int[] row : BOARD) java.util.Arrays.fill(row, 0);
		score = lines = 0;
	}

	static void start() {
		stop();
		running = true;
		next = RANDOM.nextInt(SHAPES.length);
		spawn();
	}

	private static void spawn() {
		kind = next;
		next = RANDOM.nextInt(SHAPES.length);
		piece = SHAPES[kind].clone();
		x = (COLS - BOX[kind]) / 2;
		y = 0;
		wait = 0;
		if (!fits(piece, x, y)) {
			running = false;
			over = true;
		}
	}

	private static boolean fits(int[] shape, int px, int py) {
		for (int i = 0; i < 8; i += 2) {
			int cx = px + shape[i], cy = py + shape[i + 1];
			if (cx < 0 || cx >= COLS || cy >= ROWS || cy >= 0 && BOARD[cy][cx] != 0) return false;
		}
		return true;
	}

	private static boolean shift(int dx, int dy) {
		if (!fits(piece, x + dx, y + dy)) return false;
		x += dx;
		y += dy;
		return true;
	}

	private static void rotate() {
		if (kind == 1) return;
		int[] turned = new int[8];
		for (int i = 0; i < 8; i += 2) {
			turned[i] = BOX[kind] - 1 - piece[i + 1];
			turned[i + 1] = piece[i];
		}
		// Nudge away from walls if turning in place is blocked.
		for (int kick : new int[] {0, -1, 1, -2, 2}) {
			if (!fits(turned, x + kick, y)) continue;
			piece = turned;
			x += kick;
			return;
		}
	}

	private static void land() {
		for (int i = 0; i < 8; i += 2) {
			if (y + piece[i + 1] >= 0) BOARD[y + piece[i + 1]][x + piece[i]] = COLORS[kind];
		}
		int cleared = 0;
		for (int row = ROWS - 1; row >= 0; row--) {
			boolean full = true;
			for (int cell : BOARD[row]) full &= cell != 0;
			if (!full) continue;
			for (int above = row; above > 0; above--) BOARD[above] = BOARD[above - 1].clone();
			BOARD[0] = new int[COLS];
			cleared++;
			row++;
		}
		lines += cleared;
		score += new int[] {0, 100, 300, 500, 800}[cleared];
		best = Math.max(best, score);
		spawn();
	}

	// Called 20 times a second.
	static void tick() {
		if (!running || ++wait < Math.max(2, 12 - lines / 6)) return;
		wait = 0;
		if (!shift(0, 1)) land();
	}

	// Returns true if the key is used by the game.
	static boolean key(int key) {
		boolean used = switch (key) {
			case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_A, GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_D, GLFW.GLFW_KEY_UP,
					GLFW.GLFW_KEY_W, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_S, GLFW.GLFW_KEY_SPACE -> true;
			default -> false;
		};
		if (!used || !running) return used;
		switch (key) {
			case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_A -> shift(-1, 0);
			case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_D -> shift(1, 0);
			case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_W -> rotate();
			case GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_S -> {
				if (shift(0, 1)) score++;
			}
			default -> {
				while (shift(0, 1)) score += 2;
				land();
			}
		}
		return true;
	}

	private static void block(Graphics2D g, int px, int py, int color) {
		g.setColor(new Color(color));
		Ui.fillRoundRect(g, px, py, CELL - 1, CELL - 1, 3, 3);
	}

	static void paint(Graphics2D g) {
		g.setColor(new Color(0, 0, 0, 200));
		Ui.fillRoundRect(g, LEFT - 2, TOP - 2, COLS * CELL + 3, ROWS * CELL + 3, 6, 6);
		// Walls and floor.
		g.setColor(new Color(0x8E8E93));
		g.fillRect(LEFT - 4, TOP, 3, ROWS * CELL + 3);
		g.fillRect(LEFT + COLS * CELL, TOP, 3, ROWS * CELL + 3);
		g.fillRect(LEFT - 4, TOP + ROWS * CELL, COLS * CELL + 7, 3);
		// Faint columns, to line pieces up.
		g.setColor(new Color(255, 255, 255, 22));
		for (int col = 1; col < COLS; col++) g.fillRect(LEFT + col * CELL - 1, TOP, 1, ROWS * CELL);
		for (int row = 0; row < ROWS; row++) {
			for (int col = 0; col < COLS; col++) if (BOARD[row][col] != 0) block(g, LEFT + col * CELL, TOP + row * CELL, BOARD[row][col]);
		}
		if (piece != null && running) {
			for (int i = 0; i < 8; i += 2) block(g, LEFT + (x + piece[i]) * CELL, TOP + (y + piece[i + 1]) * CELL, COLORS[kind]);
		}
		int side = LEFT + COLS * CELL + 8;
		g.setFont(Ui.font(Font.BOLD, 8));
		g.setColor(Color.WHITE);
		g.drawString("NEXT", side, TOP + 8);
		if (running) {
			for (int i = 0; i < 8; i += 2) block(g, side + SHAPES[next][i] * CELL, TOP + 14 + SHAPES[next][i + 1] * CELL, COLORS[next]);
		}
		g.setColor(Color.WHITE);
		String[] info = {"SCORE", "" + score, "BEST", "" + best, "LINES", "" + lines};
		for (int i = 0; i < info.length; i++) g.drawString(info[i], side, TOP + 44 + i * 10 + i / 2 * 3);
		if (over) g.drawString("GAME OVER", side, TOP + 122);
		g.setFont(Ui.font(Font.PLAIN, 7));
		g.drawString("\u2190 \u2192 move", side, TOP + 138);
		g.drawString("\u2191 turn", side, TOP + 148);
		g.drawString("Space drop", side, TOP + 158);
	}
}
