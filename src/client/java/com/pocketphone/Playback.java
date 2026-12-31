package com.pocketphone;

import java.util.ArrayDeque;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

// Plays one person's voice. Sound arrives unevenly, so a little is saved up before playing.
// That small cushion is what stops the voice from breaking up.
final class Playback {
	private static final int MS = Voice.RATE * 2 / 1000;
	// Saved up before starting, the most ever held, and what is kept after falling too far behind.
	private static final int START = 120 * MS, MOST = 600 * MS, KEEP = 200 * MS;
	private final ArrayDeque<byte[]> queue = new ArrayDeque<>();
	private final SourceDataLine line;
	private int queued;
	private volatile boolean open = true;

	Playback(AudioFormat format) throws LineUnavailableException {
		line = AudioSystem.getSourceDataLine(format);
		line.open(format, 100 * MS);
		line.start();
		Thread thread = new Thread(this::run, "phone-speaker");
		thread.setDaemon(true);
		thread.start();
	}

	synchronized void add(byte[] sound) {
		queue.add(sound);
		queued += sound.length;
		if (queued > MOST) {
			while (queued > KEEP && queue.size() > 1) queued -= queue.poll().length;
		}
		notifyAll();
	}

	void close() {
		open = false;
	}

	private void run() {
		boolean waiting = true;
		long since = 0;
		try {
			while (open) {
				byte[] next = null;
				synchronized (this) {
					if (queue.isEmpty()) {
						// Everything has been played: save up again before the next words.
						if (line.available() >= line.getBufferSize()) waiting = true;
					} else {
						if (waiting) {
							long now = System.currentTimeMillis();
							if (since == 0) since = now;
							if (queued >= START || now - since > 200) {
								waiting = false;
								since = 0;
							}
						}
						if (!waiting) {
							next = queue.poll();
							queued -= next.length;
						}
					}
					if (next == null) wait(5);
				}
				if (next != null) line.write(next, 0, next.length & ~1);
			}
		} catch (InterruptedException ignored) {
			// The game is closing.
		} finally {
			line.close();
		}
	}
}
