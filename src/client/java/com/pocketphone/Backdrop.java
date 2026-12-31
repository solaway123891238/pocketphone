package com.pocketphone;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.imageio.metadata.IIOMetadataNode;

// Moving backgrounds: built-in effects, and the frames of a GIF.
final class Backdrop {
	static final List<String> EFFECTS = List.of("Aurora", "Stars", "Bubbles", "Rain");

	static void effect(Graphics2D g, String name, double t) {
		for (int i = 0; i < (name.equals("Aurora") ? 4 : 45); i++) {
			// Steady pseudo-random numbers, so nothing has to be remembered between frames.
			double a = i * 0.618034 % 1, b = i * 0.414214 % 1;
			if (name.equals("Aurora")) {
				int x = (int) (90 + 70 * Math.sin(t * 0.25 + i * 1.7)), y = 60 + i * 65 + (int) (25 * Math.sin(t * 0.4 + i));
				Color c = new Color(i % 2 == 0 ? 0x35E0A1 : 0x8A5CF6);
				g.setPaint(new RadialGradientPaint(x, y, 110, new float[] {0, 1},
						new Color[] {new Color(c.getRed(), c.getGreen(), c.getBlue(), 110), new Color(c.getRGB() & 0xFFFFFF, true)}));
				g.fillRect(0, 0, 180, 320);
			} else if (name.equals("Stars")) {
				g.setColor(new Color(255, 255, 255, (int) (130 + 120 * Math.sin(t * (1 + b * 2) + i))));
				Ui.fillOval(g, (int) (a * 180), (int) ((b * 320 + t * (2 + i % 3 * 2)) % 320), 1 + i % 3 / 2, 1 + i % 3 / 2);
			} else if (name.equals("Bubbles")) {
				int size = 4 + i % 7 * 2;
				g.setColor(new Color(255, 255, 255, 50));
				Ui.drawOval(g, (int) (a * 180 + 6 * Math.sin(t + i)), (int) (340 - (b * 360 + t * (12 + size)) % 360), size, size);
			} else {
				int x = (int) (a * 200), y = (int) ((b * 340 + t * (150 + i % 5 * 25)) % 340) - 10;
				g.setColor(new Color(170, 200, 255, 90));
				g.drawLine(x, y, x - 2, y + 9);
			}
		}
	}

	record Gif(List<BufferedImage> frames, List<Integer> ends) {
		BufferedImage at(double seconds) {
			int time = (int) ((long) (seconds * 1000) % ends.get(ends.size() - 1));
			int i = 0;
			while (ends.get(i) <= time) i++;
			return frames.get(i);
		}
	}

	// Reads up to 120 frames, filling the phone's screen. Null if it is not a moving picture.
	static Gif gif(Path file, int w, int h) throws Exception {
		try (var in = ImageIO.createImageInputStream(file.toFile())) {
			var readers = ImageIO.getImageReaders(in);
			if (!readers.hasNext()) return null;
			var reader = readers.next();
			try {
				reader.setInput(in);
				int count = Math.min(120, reader.getNumImages(true));
				if (count < 2) return null;
				var screen = (IIOMetadataNode) reader.getStreamMetadata().getAsTree("javax_imageio_gif_stream_1.0");
				var size = (IIOMetadataNode) screen.getElementsByTagName("LogicalScreenDescriptor").item(0);
				int fullW = size == null ? reader.getWidth(0) : number(size, "logicalScreenWidth");
				int fullH = size == null ? reader.getHeight(0) : number(size, "logicalScreenHeight");
				if ((long) fullW * fullH > 4_000_000) return null;
				var canvas = new BufferedImage(fullW, fullH, BufferedImage.TYPE_INT_ARGB);
				var frames = new ArrayList<BufferedImage>();
				var ends = new ArrayList<Integer>();
				double scale = Math.max((double) w / fullW, (double) h / fullH);
				int drawW = (int) Math.ceil(fullW * scale), drawH = (int) Math.ceil(fullH * scale), total = 0;
				for (int i = 0; i < count; i++) {
					var frame = reader.read(i);
					var root = (IIOMetadataNode) reader.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
					var place = (IIOMetadataNode) root.getElementsByTagName("ImageDescriptor").item(0);
					var control = (IIOMetadataNode) root.getElementsByTagName("GraphicControlExtension").item(0);
					int x = number(place, "imageLeftPosition"), y = number(place, "imageTopPosition");
					String after = control == null ? "" : control.getAttribute("disposalMethod");
					var before = new BufferedImage(fullW, fullH, BufferedImage.TYPE_INT_ARGB);
					before.getGraphics().drawImage(canvas, 0, 0, null);
					Graphics2D c = canvas.createGraphics();
					c.drawImage(frame, x, y, null);
					var out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
					Graphics2D o = out.createGraphics();
					o.drawImage(canvas, (w - drawW) / 2, (h - drawH) / 2, drawW, drawH, null);
					o.dispose();
					frames.add(out);
					int delay = control == null ? 0 : number(control, "delayTime") * 10;
					ends.add(total += delay < 20 ? 100 : delay);
					if (after.equals("restoreToBackgroundColor")) {
						c.setComposite(AlphaComposite.Clear);
						c.fillRect(x, y, frame.getWidth(), frame.getHeight());
					} else if (after.equals("restoreToPrevious")) {
						canvas = before;
					}
					c.dispose();
				}
				return new Gif(frames, ends);
			} finally {
				reader.dispose();
			}
		}
	}

	private static int number(IIOMetadataNode node, String name) {
		return Integer.parseInt(node.getAttribute(name));
	}
}
