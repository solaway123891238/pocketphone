package com.pocketphone;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferUShort;
import java.io.DataInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

// Video backgrounds and MP3 ringtones, both read with ffmpeg.
final class Media {
	static final String NEED = "Install ffmpeg first: winget install yt-dlp, then restart Minecraft";
	static final String VIDEO = ".*[.](mp4|mov|webm)";

	// Turns an MP3 (or similar) into a WAV the phone can ring with.
	static void ringtone(Path from, java.util.function.Consumer<String> done) {
		Path ffmpeg = YouTube.find("ffmpeg");
		if (ffmpeg == null) {
			done.accept(null);
			return;
		}
		String name = from.getFileName().toString().replaceAll("[.][^.]+$", "") + ".wav";
		start(() -> {
			boolean ok = false;
			try {
				Files.createDirectories(Skin.DIR);
				Process work = new ProcessBuilder(ffmpeg.toString(), "-nostdin", "-loglevel", "error", "-y", "-i", from.toString(),
						"-vn", "-t", "60", "-ac", "2", "-ar", "44100", "-c:a", "pcm_s16le", Skin.DIR.resolve(name).toString())
						.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
				ok = work.waitFor(60, TimeUnit.SECONDS) && work.exitValue() == 0;
				if (!ok) work.destroyForcibly();
			} catch (Exception e) {
				e.printStackTrace();
			}
			String result = ok ? name : "";
			net.minecraft.client.Minecraft.getInstance().execute(() -> done.accept(result));
		});
	}

	// The first 10 seconds of a video as frames that loop, like a GIF.
	static void background(Path file, int w, int h, java.util.function.Consumer<Backdrop.Gif> done) {
		Path ffmpeg = YouTube.find("ffmpeg");
		if (ffmpeg == null) return;
		start(() -> {
			var frames = new ArrayList<BufferedImage>();
			List<Integer> ends = new ArrayList<>();
			Process work = null;
			try {
				work = new ProcessBuilder(ffmpeg.toString(), "-nostdin", "-loglevel", "error", "-i", file.toString(), "-t", "10",
						"-an", "-vf", "fps=15,scale=" + w + ":" + h + ":force_original_aspect_ratio=increase,crop=" + w + ":" + h,
						"-pix_fmt", "rgb565le", "-f", "rawvideo", "pipe:1").redirectError(ProcessBuilder.Redirect.DISCARD).start();
				var in = new DataInputStream(work.getInputStream());
				byte[] raw = new byte[w * h * 2];
				while (frames.size() < 150 && in.readNBytes(raw, 0, raw.length) == raw.length) {
					var frame = new BufferedImage(w, h, BufferedImage.TYPE_USHORT_565_RGB);
					short[] pixels = ((DataBufferUShort) frame.getRaster().getDataBuffer()).getData();
					java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pixels);
					frames.add(frame);
					ends.add(frames.size() * 1000 / 15);
				}
			} catch (Exception e) {
				e.printStackTrace();
			} finally {
				if (work != null) work.destroyForcibly();
			}
			if (!frames.isEmpty()) net.minecraft.client.Minecraft.getInstance().execute(() -> done.accept(new Backdrop.Gif(frames, ends)));
		});
	}

	private static void start(Runnable work) {
		Thread thread = new Thread(work, "phone-media");
		thread.setDaemon(true);
		thread.start();
	}
}
