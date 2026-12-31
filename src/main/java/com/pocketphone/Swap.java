package com.pocketphone;

import java.nio.file.Files;
import java.nio.file.Path;

// Runs on its own after the game closes, because Windows cannot replace a jar that is in use.
public final class Swap {
	// Arguments: the old jar, the downloaded jar, where the new one goes.
	public static void main(String[] args) throws Exception {
		Path old = Path.of(args[0]), fresh = Path.of(args[1]), target = Path.of(args[2]);
		for (int i = 0; i < 120; i++) {
			try {
				Files.deleteIfExists(old);
				Files.copy(fresh, target);
				return;
			} catch (java.nio.file.FileSystemException e) {
				Thread.sleep(500);
			}
		}
	}
}
