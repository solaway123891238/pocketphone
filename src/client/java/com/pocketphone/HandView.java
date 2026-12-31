package com.pocketphone;

import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import org.joml.Matrix4f;
import org.joml.Vector3f;

// Where the offhand phone lands on the screen, so it can be clicked where it shows,
// and drawn in the same place when the game draws no hand (F5).
public final class HandView {
	// Half the width and height of the phone, before the size setting.
	public static final float HALF_W = 0.19F, HALF_H = 0.338F;
	private static Matrix4f seen;
	private static long seenAt;

	// How far the phone still has to travel. It swings up from below the screen.
	private static float away() {
		return 1 - Phone.openAmount();
	}

	// The hearts and hotbar reach 91 menu pixels left of the middle, so the phone stays left of that.
	private static final int CLEAR = 95;

	public static float x() {
		var window = Minecraft.getInstance().getWindow();
		double f = depth(window.getGuiScaledHeight()), half = HALF_W * size(), turned = Math.toRadians(9);
		// The farthest right the middle of the phone can be while its right edge is still clear.
		float clear = (float) (-CLEAR / f * (-z() + half * Math.sin(turned)) - half * Math.cos(turned));
		return Math.min(-0.29F, clear) - away() * 0.15F;
	}

	// The chosen size, made smaller in windows too narrow to fit it beside the hearts.
	public static float size() {
		var window = Minecraft.getInstance().getWindow();
		double room = window.getGuiScaledWidth() / 2.0 - CLEAR - 2;
		double wide = 2 * HALF_W / -z() * depth(window.getGuiScaledHeight());
		return (float) Math.max(0.4, Math.min(Phone.size(), room / (wide * 1.1)));
	}

	public static float y() {
		// The bottom of the phone sits just past the bottom of the screen at every size.
		return -0.46F + 0.338F * size() - away() * 0.95F;
	}

	public static float z() {
		return -0.64F;
	}

	public static float turn() {
		return 9 + away() * 45;
	}

	public static float lean() {
		return away() * 25 + Phone.shake();
	}

	// Drawn flat on top of the game instead of in the hand: in third person, where there is no hand,
	// and while filming yourself in first person, so the phone stays out of the picture your friend gets.
	public static boolean flat() {
		var type = Minecraft.getInstance().options.getCameraType();
		return type != CameraType.FIRST_PERSON || Phone.filming() && !Call.cameraOff;
	}

	private static Matrix4f resting() {
		return new Matrix4f().translate(x(), y(), z()).rotateY((float) Math.toRadians(turn()))
				.rotateZ((float) Math.toRadians(lean())).scale(size(), size(), 1);
	}

	// The exact matrix the hand was just drawn with, including the bob from walking. Depending on the
	// game version it may also undo the camera's turn, so take whichever reading faces the screen.
	public static void drawn(Matrix4f pose, float pitch, float yaw) {
		Matrix4f plain = new Matrix4f(pose);
		Matrix4f turned = new Matrix4f().rotateX((float) Math.toRadians(pitch)).rotateY((float) Math.toRadians(yaw + 180)).mul(pose);
		Matrix4f best = facing(plain) >= facing(turned) ? plain : turned;
		seen = facing(best) > 2.7F ? best : null;
		seenAt = System.nanoTime();
	}

	private static float facing(Matrix4f m) {
		Vector3f across = m.transformDirection(new Vector3f(1, 0, 0)).normalize(), up = m.transformDirection(new Vector3f(0, 1, 0)).normalize(),
				out = m.transformDirection(new Vector3f(0, 0, 1)).normalize();
		return across.x + up.y + out.z;
	}

	// The matrix for what is on screen now.
	static Matrix4f current() {
		return !flat() && seen != null && System.nanoTime() - seenAt < 200_000_000L ? new Matrix4f(seen) : resting();
	}

	// How far away, in menu pixels, the picture plane is. The hand is always drawn with a 70 degree view,
	// which narrows under water.
	private static double depth(int height) {
		var mc = Minecraft.getInstance();
		double fov = 70;
		if (mc.player != null && mc.player.isUnderWater()) fov *= 1 - mc.options.fovEffectScale().get() / 7;
		return height / 2.0 / Math.tan(Math.toRadians(fov / 2));
	}

	// A menu position turned into a pixel on the phone's screen.
	static double[] toPhone(Matrix4f pose, double x, double y, int width, int height) {
		double f = depth(height);
		Matrix4f back = new Matrix4f(pose).invert();
		Vector3f eye = back.transformPosition(new Vector3f());
		Vector3f ray = back.transformDirection(new Vector3f((float) ((x - width / 2.0) / f), (float) ((height / 2.0 - y) / f), -1));
		float t = -eye.z / ray.z;
		return new double[] {(eye.x + ray.x * t + HALF_W) / (2 * HALF_W) * Phone.W, (HALF_H - eye.y - ray.y * t) / (2 * HALF_H) * Phone.H};
	}

	private static double[] toScreen(Matrix4f pose, float u, float v, int width, int height) {
		Vector3f point = pose.transformPosition(new Vector3f(u, v, 0));
		double f = depth(height);
		return new double[] {width / 2.0 + point.x / -point.z * f, height / 2.0 - point.y / -point.z * f};
	}

	// The same slanted shape as the 3D phone, drawn one thin column at a time.
	// It is drawn in real screen pixels: in menu pixels, the slanted edges break into visible steps.
	static void draw(GuiGraphicsExtractor g, int menuWidth, int menuHeight) {
		int scale = (int) Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
		int width = menuWidth * scale, height = menuHeight * scale;
		g.pose().pushMatrix();
		g.pose().scale(1F / scale, 1F / scale);
		columns(g, width, height);
		g.pose().popMatrix();
	}

	private static void columns(GuiGraphicsExtractor g, int width, int height) {
		Matrix4f pose = resting();
		int from = (int) Math.round(toScreen(pose, -HALF_W, 0, width, height)[0]);
		int to = (int) Math.round(toScreen(pose, HALF_W, 0, width, height)[0]);
		int columns = to - from;
		if (columns < 1) return;
		double middle = toScreen(pose, 0, 0, width, height)[1];
		for (int i = 0; i < columns; i++) {
			double across = toPhone(pose, from + i + 0.5, middle, width, height)[0] / Phone.W;
			float u = (float) (across * 2 - 1) * HALF_W;
			int top = (int) Math.round(toScreen(pose, u, HALF_H, width, height)[1]);
			int tall = (int) Math.round(toScreen(pose, u, -HALF_H, width, height)[1]) - top;
			float left = (float) Math.max(0, Math.min(columns - 1, across * columns - 0.5));
			g.blit(RenderPipelines.GUI_TEXTURED, Phone.ID, from + i, top, left, 0, 1, tall, columns, tall);
		}
	}

	// F5 with no menu open, or behind a menu such as chat or the inventory.
	static void hud(GuiGraphicsExtractor g, DeltaTracker delta) {
		var mc = Minecraft.getInstance();
		if (mc.player == null || mc.gui.screen() instanceof PhoneScreen || !flat()) return;
		Phone.frame();
		if (Phone.isOut()) draw(g, g.guiWidth(), g.guiHeight());
	}
}
