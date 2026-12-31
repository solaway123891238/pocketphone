package com.pocketphone;

import org.concentus.OpusApplication;
import org.concentus.OpusDecoder;
import org.concentus.OpusEncoder;
import org.concentus.OpusException;
import org.concentus.OpusSignal;

// How voices travel. Full quality is 48 kHz Opus. Older phones still get what they understand.
// The server and the relay only pass bytes on, so they need no changes:
//   empty          "I understand 24 kHz ADPCM" (14.13)
//   one byte, 1    "I understand Opus"
//   one byte, 2    "I can play the soundboard apart from the voice"
//   starts "PPO"   Opus, only sent to phones that said so
//   starts "PPS"   Opus soundboard, only sent to phones that said so
//   odd length     24 kHz IMA ADPCM
//   even length    plain 16 kHz
final class Voice {
	static final int RATE = 48000;
	// Sound is sent 40 ms at a time.
	static final int FRAME = RATE / 25, FRAME_BYTES = FRAME * 2;
	static final byte[] HELLO_OPUS = {1}, HELLO_SPLIT = {2};
	static final byte[] HELLO = {};
	private static final int[] STEPS = {7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73, 80,
			88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963,
			1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132,
			7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767};
	private static final int[] MOVE = {-1, -1, -1, -1, 2, 4, 6, 8};

	static int sample(byte[] data, int i) {
		return (short) (data[i] & 0xFF | data[i + 1] << 8);
	}

	static void put(byte[] data, int i, int value) {
		int clipped = Math.max(-32768, Math.min(32767, value));
		data[i] = (byte) clipped;
		data[i + 1] = (byte) (clipped >> 8);
	}

	static boolean isOpus(byte[] data) {
		return data.length > 3 && data[0] == 'P' && data[1] == 'P' && data[2] == 'O';
	}

	static boolean isBoard(byte[] data) {
		return data.length > 3 && data[0] == 'P' && data[1] == 'P' && data[2] == 'S';
	}

	static final class OpusOut {
		private final OpusEncoder encoder;
		private final short[] samples = new short[FRAME];
		private final byte[] packed = new byte[1275];

		OpusOut() {
			try {
				encoder = new OpusEncoder(RATE, 1, OpusApplication.OPUS_APPLICATION_VOIP);
			} catch (OpusException e) {
				throw new IllegalStateException(e);
			}
			encoder.setBitrate(40000);
			encoder.setSignalType(OpusSignal.OPUS_SIGNAL_VOICE);
			encoder.setComplexity(5);
		}

		byte[] packBoard(byte[] pcm) {
			byte[] out = pack(pcm);
			if (out != null) out[2] = 'S';
			return out;
		}

		// Takes one frame of 48 kHz sound. Returns null if it could not be packed.
		byte[] pack(byte[] pcm) {
			for (int i = 0; i < FRAME; i++) samples[i] = i * 2 + 1 < pcm.length ? (short) sample(pcm, i * 2) : 0;
			try {
				int length = encoder.encode(samples, 0, FRAME, packed, 0, packed.length);
				byte[] out = new byte[3 + length];
				out[0] = 'P';
				out[1] = 'P';
				out[2] = 'O';
				System.arraycopy(packed, 0, out, 3, length);
				return out;
			} catch (OpusException e) {
				return null;
			}
		}
	}

	// One for each person speaking, because Opus remembers what came before.
	static final class OpusIn {
		private final OpusDecoder decoder;
		private final short[] samples = new short[FRAME * 3];

		OpusIn() {
			try {
				decoder = new OpusDecoder(RATE, 1);
			} catch (OpusException e) {
				throw new IllegalStateException(e);
			}
		}

		byte[] unpack(byte[] data) {
			try {
				int count = decoder.decode(data, 3, data.length - 3, samples, 0, samples.length, false);
				byte[] out = new byte[count * 2];
				for (int i = 0; i < count; i++) put(out, i * 2, samples[i]);
				return out;
			} catch (OpusException e) {
				return null;
			}
		}
	}

	// Each packet starts with its own state, so a lost one does not spoil the next.
	static final class Encoder {
		private int index;

		byte[] pack(byte[] pcm, int length) {
			int samples = length / 2, body = (samples + 1) / 2;
			body += body & 1;
			byte[] out = new byte[3 + body];
			int guess = samples > 0 ? sample(pcm, 0) : 0;
			out[0] = (byte) guess;
			out[1] = (byte) (guess >> 8);
			out[2] = (byte) index;
			for (int n = 0; n < body * 2; n++) {
				int step = STEPS[index], diff = (n < samples ? sample(pcm, n * 2) : guess) - guess, code = 0;
				if (diff < 0) {
					code = 8;
					diff = -diff;
				}
				code |= Math.min(7, diff * 4 / step);
				guess = next(guess, step, code);
				index = Math.max(0, Math.min(88, index + MOVE[code & 7]));
				out[3 + n / 2] |= (byte) (code << (n % 2 * 4));
			}
			return out;
		}
	}

	private static int next(int guess, int step, int code) {
		int change = step >> 3;
		if ((code & 4) != 0) change += step;
		if ((code & 2) != 0) change += step >> 1;
		if ((code & 1) != 0) change += step >> 2;
		return Math.max(-32768, Math.min(32767, (code & 8) != 0 ? guess - change : guess + change));
	}

	// Sound from an older phone, as 48 kHz sound.
	static byte[] unpack(byte[] data) {
		if (data.length % 2 == 0) return resample(data, data.length, 16000, RATE);
		if (data.length < 3) return new byte[0];
		byte[] out = new byte[(data.length - 3) * 4];
		int guess = sample(data, 0), index = Math.min(88, data[2] & 0xFF);
		for (int n = 0; n < out.length / 2; n++) {
			int code = data[3 + n / 2] >> (n % 2 * 4) & 15;
			guess = next(guess, STEPS[index], code);
			index = Math.max(0, Math.min(88, index + MOVE[code & 7]));
			put(out, n * 2, guess);
		}
		return resample(out, out.length, 24000, RATE);
	}

	// Changes how many samples a second the sound has.
	static byte[] resample(byte[] data, int length, int from, int to) {
		int samples = length / 2;
		byte[] out = new byte[(int) ((long) samples * to / from) * 2];
		// Going down by a whole number: average, which avoids harsh ringing.
		if (from > to && from % to == 0) {
			int step = from / to;
			for (int i = 0; i < out.length / 2; i++) {
				int sum = 0;
				for (int j = 0; j < step; j++) sum += sample(data, (i * step + j) * 2);
				put(out, i * 2, sum / step);
			}
			return out;
		}
		for (int i = 0; i < out.length / 2; i++) {
			double at = (double) i * from / to;
			int left = (int) at, right = Math.min(samples - 1, left + 1);
			int a = sample(data, left * 2), b = sample(data, right * 2);
			put(out, i * 2, (int) Math.round(a + (b - a) * (at - left)));
		}
		return out;
	}
}
