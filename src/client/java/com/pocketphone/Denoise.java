package com.pocketphone;

// Turns down steady noise such as fans and hiss. The sound is split into narrow bands, each band
// learns how loud its background is, and bands with little more than that are made quieter.
final class Denoise {
	private static final int SIZE = 1024, HOP = SIZE / 2;
	private final double[] window = new double[SIZE], in = new double[SIZE], out = new double[SIZE];
	private final double[] power = new double[HOP + 1], noise = new double[HOP + 1], gain = new double[HOP + 1];
	private final double[] ready = new double[HOP];
	private int filled;
	private boolean first = true;

	Denoise() {
		for (int i = 0; i < SIZE; i++) window[i] = Math.sin(Math.PI * i / SIZE);
	}

	// Works in place. strength is 1 for low and 2 for high. The sound comes out about 20 ms later.
	void process(byte[] pcm, int length, int strength) {
		for (int i = 0; i + 1 < length; i += 2) {
			in[HOP + filled] = Voice.sample(pcm, i);
			Voice.put(pcm, i, (int) Math.round(ready[filled]));
			if (++filled == HOP) {
				frame(strength);
				filled = 0;
			}
		}
	}

	private void frame(int strength) {
		double[] re = new double[SIZE], im = new double[SIZE];
		for (int i = 0; i < SIZE; i++) re[i] = in[i] * window[i];
		fft(re, im, false);
		double floor = strength > 1 ? 0.07 : 0.22, over = strength > 1 ? 8 : 5;
		for (int k = 0; k <= HOP; k++) {
			double now = re[k] * re[k] + im[k] * im[k];
			power[k] = first ? now : power[k] * 0.7 + now * 0.3;
			// The background follows quiet moments quickly and loud ones very slowly.
			noise[k] = first || power[k] < noise[k] ? power[k] : noise[k] * 1.004 + 1;
			double wanted = Math.max(floor, 1 - over * noise[k] / (power[k] + 1));
			// Open quickly so words are not clipped, close gently so it does not warble.
			gain[k] += (wanted - gain[k]) * (wanted > gain[k] ? 0.7 : 0.25);
			re[k] *= gain[k];
			im[k] *= gain[k];
			if (k > 0 && k < HOP) {
				re[SIZE - k] = re[k];
				im[SIZE - k] = -im[k];
			}
		}
		first = false;
		fft(re, im, true);
		for (int i = 0; i < SIZE; i++) out[i] += re[i] * window[i];
		System.arraycopy(out, 0, ready, 0, HOP);
		System.arraycopy(out, HOP, out, 0, HOP);
		java.util.Arrays.fill(out, HOP, SIZE, 0);
		System.arraycopy(in, HOP, in, 0, HOP);
	}

	private static void fft(double[] re, double[] im, boolean back) {
		int n = re.length;
		for (int i = 1, j = 0; i < n; i++) {
			int bit = n >> 1;
			for (; (j & bit) != 0; bit >>= 1) j ^= bit;
			j ^= bit;
			if (i < j) {
				double t = re[i];
				re[i] = re[j];
				re[j] = t;
				t = im[i];
				im[i] = im[j];
				im[j] = t;
			}
		}
		for (int size = 2; size <= n; size *= 2) {
			double angle = (back ? 2 : -2) * Math.PI / size, stepRe = Math.cos(angle), stepIm = Math.sin(angle);
			for (int start = 0; start < n; start += size) {
				double wr = 1, wi = 0;
				for (int a = start, b = start + size / 2; a < start + size / 2; a++, b++) {
					double r = re[b] * wr - im[b] * wi, m = re[b] * wi + im[b] * wr;
					re[b] = re[a] - r;
					im[b] = im[a] - m;
					re[a] += r;
					im[a] += m;
					double next = wr * stepRe - wi * stepIm;
					wi = wr * stepIm + wi * stepRe;
					wr = next;
				}
			}
		}
		if (back) {
			for (int i = 0; i < n; i++) {
				re[i] /= n;
				im[i] /= n;
			}
		}
	}
}
