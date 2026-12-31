package com.pocketphone;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;

public final class Video {
	public static final int WIDTH = 144, HEIGHT = 256;
	public static boolean hasFrame;
	public static BufferedImage last;
	// Your own picture, for the small window in the corner.
	public static BufferedImage self;

	// Compressing and unpacking happen here, away from the game's own thread.
	private static final java.util.concurrent.ExecutorService WORK = java.util.concurrent.Executors.newFixedThreadPool(2, r -> {
		Thread t = new Thread(r, "phone-video");
		t.setDaemon(true);
		t.setPriority(Thread.NORM_PRIORITY - 1);
		return t;
	});
	private static volatile boolean encoding;
	private static final java.util.Set<String> DECODING = java.util.concurrent.ConcurrentHashMap.newKeySet();

	// Takes over the screenshot and closes it. All the slow work runs on a worker.
	static void encode(NativeImage image, java.util.function.Consumer<byte[]> done) {
		if (encoding) {
			image.close();
			return;
		}
		encoding = true;
		WORK.execute(() -> {
			byte[] found = null;
			BufferedImage out = null;
			try (image) {
				out = crop(image, WIDTH, HEIGHT);
				// Best quality that still fits in one packet.
				for (float quality : new float[] {0.5F, 0.3F, 0.15F}) {
					byte[] bytes = jpeg(out, quality);
					if (bytes != null && bytes.length <= 24000) {
						found = bytes;
						break;
					}
				}
			} catch (Exception e) {
				e.printStackTrace();
			}
			// Free for the next frame straight away, without waiting for the game thread.
			encoding = false;
			byte[] result = found;
			BufferedImage picture = out;
			net.minecraft.client.Minecraft.getInstance().execute(() -> {
				if (picture != null) self = picture;
				if (result != null) done.accept(result);
			});
		});
	}

	// A picture that is already the right size.
	static void encode(BufferedImage picture, java.util.function.Consumer<byte[]> done) {
		if (encoding) return;
		encoding = true;
		WORK.execute(() -> {
			byte[] found = null;
			for (float quality : new float[] {0.7F, 0.55F, 0.4F, 0.25F, 0.12F}) {
				byte[] bytes = jpeg(picture, quality);
				if (bytes != null && bytes.length <= 24000) {
					found = bytes;
					break;
				}
			}
			encoding = false;
			byte[] result = found;
			net.minecraft.client.Minecraft.getInstance().execute(() -> {
				self = picture;
				if (result != null) done.accept(result);
			});
		});
	}

	private static byte[] jpeg(BufferedImage image, float quality) {
		var writer = ImageIO.getImageWritersByFormatName("jpg").next();
		var bytes = new ByteArrayOutputStream();
		// Kept in memory: the default writes a temporary file for every frame.
		try (var output = new javax.imageio.stream.MemoryCacheImageOutputStream(bytes)) {
			var settings = writer.getDefaultWriteParam();
			settings.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
			settings.setCompressionQuality(quality);
			writer.setOutput(output);
			writer.write(null, new javax.imageio.IIOImage(image, null, null), settings);
			output.flush();
			return bytes.toByteArray();
		} catch (Exception e) {
			return null;
		} finally {
			writer.dispose();
		}
	}

	// A portrait slice as tall as the screen, scaled to the size asked for.
	static BufferedImage crop(NativeImage image, int width, int height) {
		int tall = image.getHeight(), wide = Math.min(image.getWidth(), tall * WIDTH / HEIGHT);
		int x0 = (image.getWidth() - wide) / 2, y0 = (image.getHeight() - tall) / 2;
		BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				// Average four points, so edges are not jagged.
				int red = 0, green = 0, blue = 0;
				for (int i = 0; i < 4; i++) {
					int pixel = image.getPixel(x0 + (x * 4 + 1 + i % 2 * 2) * wide / (width * 4),
							y0 + (y * 4 + 1 + i / 2 * 2) * tall / (height * 4));
					red += pixel >> 16 & 255;
					green += pixel >> 8 & 255;
					blue += pixel & 255;
				}
				out.setRGB(x, y, red / 4 << 16 | green / 4 << 8 | blue / 4);
			}
		}
		return out;
	}

	public static void show(byte[] data) {
		show("", data);
	}

	// "from" is empty outside group calls.
	static void show(String from, byte[] data) {
		if (DECODING.add(from)) WORK.execute(() -> decode(from, data));
	}

	private static void decode(String from, byte[] data) {
		try (var input = new javax.imageio.stream.MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
			var readers = ImageIO.getImageReaders(input);
			if (!readers.hasNext()) return;
			var reader = readers.next();
			reader.setInput(input);
			// Check the size before decoding, so a bad packet cannot eat all the memory.
			if (reader.getWidth(0) > 540 || reader.getHeight(0) > 960) return;
			BufferedImage in = reader.read(0);
			net.minecraft.client.Minecraft.getInstance().execute(() -> {
				if (Call.state != Call.State.TALKING) return;
				if (!from.isEmpty()) {
					if (Call.PARTY.contains(from)) Call.FACES.put(from, in);
					return;
				}
				last = in;
				hasFrame = true;
			});
		} catch (Exception ignored) {
			// A broken frame is simply skipped.
		} finally {
			DECODING.remove(from);
		}
	}
}
