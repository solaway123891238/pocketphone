package com.pocketphone;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Random;
import javax.imageio.ImageIO;
import org.lwjgl.glfw.GLFW;

// The Camera, Photos and Snake apps.
final class Apps {
	// Camera
	static boolean selfie, shoot;
	private static BufferedImage preview;
	private static String saved = "";

	static void capture(NativeImage image) {
		int tall = image.getHeight() * 3 / 5;
		int wide = Math.min(image.getWidth(), tall * Video.WIDTH / Video.HEIGHT);
		preview = filtered(Video.crop(image, Video.WIDTH, Video.HEIGHT));
		if (!shoot) return;
		shoot = false;
		BufferedImage photo = filtered(Video.crop(image, wide, tall));
		String name = "photo-" + System.currentTimeMillis() + ".png";
		try {
			Files.createDirectories(Skin.DIR);
			ImageIO.write(photo, "png", Skin.DIR.resolve(name).toFile());
			saved = "Saved to Photos";
		} catch (Exception e) {
			saved = "Could not save";
		}
	}

	static void openCamera() {
		preview = null;
		saved = "";
		shoot = false;
	}

	static void paintCamera(Graphics2D g) {
		if (preview != null) g.drawImage(preview, 60, 48, 60, 107, null);
		g.setColor(Color.WHITE);
		g.drawRect(59, 47, 61, 108);
		g.drawString(saved, (Phone.W - g.getFontMetrics().stringWidth(saved)) / 2, 165);
	}

	// Photos
	private static List<String> photos = List.of();
	private static int index;
	private static BufferedImage shown;

	static void openPhotos() {
		photos = Skin.pictures().stream().filter(name -> name.startsWith("photo-")).sorted(java.util.Collections.reverseOrder()).toList();
		index = 0;
		load();
	}

	private static void load() {
		shown = null;
		if (photos.isEmpty()) return;
		try {
			shown = ImageIO.read(Skin.DIR.resolve(photos.get(index)).toFile());
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	static void next() {
		if (photos.isEmpty()) return;
		index = (index + 1) % photos.size();
		load();
	}

	static void useAsWallpaper() {
		if (!photos.isEmpty()) Skin.setBackground(photos.get(index));
	}

	static void delete() {
		if (photos.isEmpty()) return;
		String name = photos.get(index);
		try {
			Files.deleteIfExists(Skin.DIR.resolve(name));
			if (name.equals(Skin.backgroundName)) Skin.setBackground("Night");
		} catch (Exception e) {
			e.printStackTrace();
		}
		openPhotos();
	}

	static void paintPhotos(Graphics2D g) {
		g.setColor(Color.WHITE);
		if (shown == null) {
			g.drawString("No photos yet", (Phone.W - g.getFontMetrics().stringWidth("No photos yet")) / 2, 110);
			return;
		}
		g.drawImage(shown, 59, 50, 62, 110, null);
		g.drawString((index + 1) + "/" + photos.size(), 130, 110);
	}

	// Snake: a 14 by 15 board of 10 pixel squares.
	private static final int COLS = 14, ROWS = 15;
	private static final ArrayDeque<Point> SNAKE = new ArrayDeque<>();
	private static final Random RANDOM = new Random();
	private static Point food = new Point(10, 7), heading = new Point(1, 0), turn = new Point(1, 0);
	private static boolean running;
	private static int score, best;

	static void startSnake() {
		SNAKE.clear();
		for (int x = 4; x >= 2; x--) SNAKE.addLast(new Point(x, 7));
		heading = turn = new Point(1, 0);
		food = new Point(10, 7);
		score = 0;
		running = true;
	}

	static void stopSnake() {
		running = false;
		SNAKE.clear();
		score = 0;
	}

	// Returns true if the key was a direction.
	static boolean steer(int key) {
		Point wanted = switch (key) {
			case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_W -> new Point(0, -1);
			case GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_S -> new Point(0, 1);
			case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_A -> new Point(-1, 0);
			case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_D -> new Point(1, 0);
			default -> null;
		};
		if (wanted == null) return false;
		// Turning straight back into yourself is not allowed.
		if (wanted.x != -heading.x || wanted.y != -heading.y) turn = wanted;
		return true;
	}

	static void step() {
		if (!running) return;
		heading = turn;
		Point head = new Point(SNAKE.getFirst().x + heading.x, SNAKE.getFirst().y + heading.y);
		boolean eats = head.equals(food);
		if (!eats) SNAKE.removeLast();
		if (head.x < 0 || head.y < 0 || head.x >= COLS || head.y >= ROWS || SNAKE.contains(head)) {
			running = false;
			return;
		}
		SNAKE.addFirst(head);
		if (!eats) return;
		best = Math.max(best, ++score);
		if (SNAKE.size() == COLS * ROWS) {
			running = false;
			return;
		}
		do food = new Point(RANDOM.nextInt(COLS), RANDOM.nextInt(ROWS));
		while (SNAKE.contains(food));
	}

	static void paintSnake(Graphics2D g) {
		g.setColor(new Color(0, 0, 0, 190));
		g.fillRect(20, 52, COLS * 10, ROWS * 10);
		g.setColor(new Color(0xFF453A));
		Ui.fillOval(g, 20 + food.x * 10 + 1, 52 + food.y * 10 + 1, 8, 8);
		g.setColor(new Color(0x30D158));
		for (Point part : SNAKE) Ui.fillRoundRect(g, 20 + part.x * 10, 52 + part.y * 10, 9, 9, 4, 4);
		g.setColor(Color.WHITE);
		String text = "Score " + score + "   Best " + best;
		g.drawString(text, (Phone.W - g.getFontMetrics().stringWidth(text)) / 2, 217 - 2);
	}

	// Camera filters
	private static final String[] FILTERS = {"None", "B&W", "Sepia", "Warm", "Cool"};
	private static int filter;

	static String filterName() {
		return FILTERS[filter];
	}

	static void nextFilter() {
		filter = (filter + 1) % FILTERS.length;
	}

	private static BufferedImage filtered(BufferedImage image) {
		if (filter == 0) return image;
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				int p = image.getRGB(x, y), r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255;
				int grey = (r * 3 + g * 6 + b) / 10;
				switch (filter) {
					case 1 -> r = g = b = grey;
					case 2 -> {
						r = Math.min(255, grey + 40);
						g = Math.min(255, grey + 15);
						b = Math.max(0, grey - 20);
					}
					case 3 -> {
						r = Math.min(255, r + 25);
						b = Math.max(0, b - 20);
					}
					default -> {
						r = Math.max(0, r - 20);
						b = Math.min(255, b + 25);
					}
				}
				image.setRGB(x, y, r << 16 | g << 8 | b);
			}
		}
		return image;
	}

	// Flappy: tap to stay in the air and get through the gaps.
	private static double birdY = 120, fall, pipeX = 170;
	private static int gap = 110, points, record;
	private static boolean flying;

	static void stopFlappy() {
		flying = false;
		birdY = 120;
		fall = 0;
		pipeX = 170;
		points = 0;
	}

	static void flap() {
		if (!flying) {
			stopFlappy();
			flying = true;
		}
		fall = -4.2;
	}

	static void fly() {
		if (!flying) return;
		fall = Math.min(6, fall + 0.6);
		birdY += fall;
		double before = pipeX;
		pipeX -= 3;
		if (before + 24 >= 50 && pipeX + 24 < 50) record = Math.max(record, ++points);
		if (pipeX < -24) {
			pipeX = 170;
			gap = 90 + RANDOM.nextInt(70);
		}
		boolean hit = pipeX < 60 && pipeX + 24 > 50 && (birdY < gap - 32 || birdY + 10 > gap + 32);
		if (hit || birdY < 52 || birdY > 232) flying = false;
	}

	static void paintFlappy(Graphics2D g) {
		Graphics2D f = (Graphics2D) g.create();
		f.clipRect(14, 52, 152, 190);
		f.setColor(new Color(0x4EC0CA));
		f.fillRect(14, 52, 152, 190);
		f.setColor(new Color(0x3A9B35));
		f.fillRect((int) pipeX, 52, 24, gap - 84);
		f.fillRect((int) pipeX, gap + 32, 24, 242 - gap - 32);
		f.setColor(new Color(0xFFD60A));
		Ui.fillOval(f, 50, (int) birdY, 11, 10);
		f.setColor(Color.WHITE);
		f.drawString("Score " + points + "   Best " + record, 40, 66);
		f.dispose();
	}
}
