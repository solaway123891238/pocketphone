package com.pocketphone;

// Small helpers for movement. Everything is based on real time, so it looks the same at any frame rate.
final class Anim {
	// A value that chases its target with a little bounce, and can change direction smoothly.
	static final class Spring {
		double value, target;
		private double speed;
		private final double stiffness, damping;

		Spring(double start, double stiffness, double damping) {
			value = target = start;
			this.stiffness = stiffness;
			this.damping = damping;
		}

		void snap(double to) {
			value = target = to;
			speed = 0;
		}

		double update(double dt) {
			// Small steps keep the spring stable when the game lags.
			for (double left = dt; left > 0; left -= 0.008) {
				double step = Math.min(left, 0.008);
				speed += ((target - value) * stiffness - speed * damping) * step;
				value += speed * step;
			}
			return value;
		}
	}

	static double clamp(double t) {
		return Math.max(0, Math.min(1, t));
	}

	static double easeOut(double t) {
		double left = 1 - clamp(t);
		return 1 - left * left * left;
	}

	// Goes a bit past the end and settles back.
	static double pop(double t) {
		double x = clamp(t) - 1;
		return 1 + 2.70158 * x * x * x + 1.70158 * x * x;
	}
}
