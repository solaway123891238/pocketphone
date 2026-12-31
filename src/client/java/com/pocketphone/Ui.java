package com.pocketphone;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// One clean font, picked from what the computer has, and reused between frames.
final class Ui {
	private static final String FAMILY = family();
	private static final Map<Integer, Font> FONTS = new HashMap<>();

	private static String family() {
		List<String> installed = Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
		for (String name : new String[] {"SF Pro Text", "Inter", "Segoe UI", "Helvetica Neue", "Arial"}) {
			if (installed.contains(name)) return name;
		}
		return Font.SANS_SERIF;
	}

	// Smooth rounded shapes.
	static void fillRoundRect(java.awt.Graphics g, int x, int y, int w, int h, int rw, int rh) {
		g.fillRoundRect(x, y, w, h, rw, rh);
	}

	static void drawRoundRect(java.awt.Graphics g, int x, int y, int w, int h, int rw, int rh) {
		g.drawRoundRect(x, y, w, h, rw, rh);
	}

	static void fillOval(java.awt.Graphics g, int x, int y, int w, int h) {
		g.fillOval(x, y, w, h);
	}

	static void drawOval(java.awt.Graphics g, int x, int y, int w, int h) {
		g.drawOval(x, y, w, h);
	}

	// A picture cropped to fill the box, with smooth rounded corners. A plain clip would leave jagged edges.
	static void picture(java.awt.Graphics2D g, java.awt.image.BufferedImage picture, int x, int y, int w, int h, int round, int sharp) {
		var out = new java.awt.image.BufferedImage(Math.max(1, w * sharp), Math.max(1, h * sharp), java.awt.image.BufferedImage.TYPE_INT_ARGB);
		var p = out.createGraphics();
		p.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		p.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		p.fillRoundRect(0, 0, out.getWidth(), out.getHeight(), round * sharp, round * sharp);
		p.setComposite(java.awt.AlphaComposite.SrcIn);
		double scale = Math.max((double) out.getWidth() / picture.getWidth(), (double) out.getHeight() / picture.getHeight());
		int wide = (int) Math.ceil(picture.getWidth() * scale), tall = (int) Math.ceil(picture.getHeight() * scale);
		p.drawImage(picture, (out.getWidth() - wide) / 2, (out.getHeight() - tall) / 2, wide, tall, null);
		p.dispose();
		g.drawImage(out, x, y, w, h, null);
	}

	private static final Font PIXEL = pixel();
	private static final Map<Integer, Font> PIXELS = new HashMap<>();

	private static Font pixel() {
		try (var in = Ui.class.getResourceAsStream("/assets/pocketphone/pixel.ttf")) {
			return in == null ? null : Font.createFont(Font.TRUETYPE_FONT, in);
		} catch (Exception e) {
			e.printStackTrace();
			return null;
		}
	}

	// The font for this text. The pixel font only has Latin letters, so anything else stays smooth.
	static Font font(int style, int size, String text) {
		Font font = font(style, size);
		return font.canDisplayUpTo(text) < 0 ? font : smooth(style, size);
	}

	static Font font(int style, int size) {
		if (Config.blocky && PIXEL != null) return PIXELS.computeIfAbsent(size * 4 + style, key -> PIXEL.deriveFont(style, (float) size));
		return smooth(style, size);
	}

	// Corner size for the phone and pictures: nearly square in the blocky style.
	static int corner(int smooth, int blocky) {
		return Config.blocky ? blocky : smooth;
	}

	private static Font smooth(int style, int size) {
		return FONTS.computeIfAbsent(size * 4 + style, key -> new Font(FAMILY, style, size));
	}
}
