package com.pocketphone;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

// The open phone: drawn flat and large, so the mouse lands exactly where you point.
public class PhoneScreen extends Screen {
	// Slides from the middle (0) to the left side (1) during FaceTime.
	private final Anim.Spring side = new Anim.Spring(0, 160, 24);
	private long lastFrame = System.nanoTime();
	// Where the phone was last drawn.
	private int left, top, wide, tall;

	// Which movement keys are being passed on to the game.
	private final boolean[] held = new boolean[7];
	// Set once you walk or look around, so the phone moves out of your view.
	private boolean aside;
	// How far the mouse moved while the right button was held.
	private double dragged;
	// The right button went down on the chess board, so it draws instead of looking around.
	private boolean arrowing;
	// Dragging the size slider. The phone resizes underneath, so remember where it was.
	private boolean sliding;
	private int slideLeft, slideWide;
	private org.joml.Matrix4f slidePose;

	// True when only the cursor was unlocked: the phone stays where the offhand is.
	private final boolean pocket;

	public PhoneScreen() {
		this(false);
	}

	PhoneScreen(boolean pocket) {
		super(Component.literal("Phone"));
		this.pocket = pocket;
		Phone.closing = false;
		Phone.held = true;
		if (Phone.filming()) side.snap(1);
	}

	public boolean pocket() {
		return pocket;
	}

	// Drag a picture or sound from your computer onto the game.
	@Override
	public void onFilesDrop(java.util.List<java.nio.file.Path> files) {
		files.forEach(Uploads::add);
	}

	// Escape lets the phone slide away first.
	@Override
	public void onClose() {
		// Only Escape on the home screen puts the phone away. Anywhere else it stays in your offhand.
		if (pocket || Call.state != Call.State.IDLE || !Phone.onHome()) super.onClose();
		else {
			Phone.held = false;
			Phone.closing = true;
		}
	}

	// The game lets go of every key when a screen opens, so pass the movement keys on ourselves.
	void walk(Minecraft mc) {
		var o = mc.options;
		KeyMapping[] keys = {o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keyShift, o.keySprint};
		for (int i = 0; i < keys.length; i++) {
			var key = KeyMappingHelper.getBoundKeyOf(keys[i]);
			boolean down = !Phone.typing() && key.getType() == InputConstants.Type.KEYSYM && key.getValue() >= 0
					&& InputConstants.isKeyDown(mc.getWindow(), key.getValue());
			// Only report changes, so "toggle sneak" and "toggle sprint" keep working.
			if (down != held[i]) {
				held[i] = down;
				keys[i].setDown(down);
			}
			if (down && i < 5) aside = true;
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		Phone.poke();
		// The same key locks the cursor again.
		if (PhoneClient.cursorKey.matches(event)) {
			super.onClose();
			return true;
		}
		// P closes the phone from any app. Where you are writing, it stays a letter.
		if (PhoneClient.openKey.matches(event) && !Phone.writing()) {
			if (Call.state != Call.State.IDLE) super.onClose();
			else {
				Phone.held = false;
				Phone.closing = true;
			}
			return true;
		}
		// The game ignores its keys while a screen is open, so switch the view here.
		if (minecraft.options.keyTogglePerspective.matches(event)) {
			minecraft.options.setCameraType(minecraft.options.getCameraType().cycle());
			return true;
		}
		if (Phone.on("Browser")) {
			// Escape keeps the page playing on the phone in your offhand. Right click goes back.
			if (event.key() == GLFW.GLFW_KEY_ESCAPE) onClose();
			else Browser.key(event.key(), true);
			return true;
		}
		if (Phone.on("Snake") && Apps.steer(event.key())) return true;
		if (Phone.on("Flappy") && event.key() == GLFW.GLFW_KEY_SPACE) {
			Apps.flap();
			return true;
		}
		if (Phone.on("Tetris") && Tetris.key(event.key())) return true;
		switch (event.key()) {
			case GLFW.GLFW_KEY_UP -> Phone.vertical(-1);
			case GLFW.GLFW_KEY_LEFT -> {
				if (!Phone.nudge(-1)) Phone.move(-1);
			}
			case GLFW.GLFW_KEY_RIGHT -> {
				if (!Phone.nudge(1)) Phone.move(1);
			}
			case GLFW.GLFW_KEY_DOWN -> Phone.vertical(1);
			case GLFW.GLFW_KEY_ENTER -> Phone.press();
			case GLFW.GLFW_KEY_BACKSPACE -> {
				if (!Phone.typed.isEmpty()) Phone.typed = Phone.typed.substring(0, Phone.typed.length() - 1);
			}
			default -> {
				return super.keyPressed(event);
			}
		}
		return true;
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		Phone.poke();
		if (Phone.on("Browser")) {
			Browser.type(event.codepointAsString());
			return true;
		}
		if (Phone.typed.length() < 100) Phone.typed += event.codepointAsString();
		return true;
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		if (!Phone.on("Browser")) return super.keyReleased(event);
		Browser.key(event.key(), false);
		return true;
	}

	// Passes a click on to the web page.
	private boolean web(String what, double x, double y) {
		double[] at = at(x, y);
		if (!Phone.on("Browser") || !Browser.inside(at[0], at[1])) return false;
		Browser.mouse(what, at[0], at[1]);
		return true;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() == 0 && web("mousePressed", event.x(), event.y())) return true;
		if (event.button() == 1) {
			dragged = 0;
			double[] on = at(event.x(), event.y());
			arrowing = Chess.press(on[0], on[1]);
			return true;
		}
		if (event.button() != 0) return false;
		double[] at = at(event.x(), event.y());
		if (Phone.slide(at[0], at[1])) {
			sliding = true;
			slidePose = pocket ? HandView.current() : null;
			slideLeft = left;
			slideWide = wide;
			return true;
		}
		return Phone.click(at[0], at[1]);
	}

	// Hold the right button and drag to look around.
	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (event.button() == 0 && sliding) {
			Phone.drag(slidePose != null ? HandView.toPhone(slidePose, event.x(), event.y(), width, height)[0]
					: (event.x() - slideLeft) * Phone.W / Math.max(1, slideWide));
			return true;
		}
		if (event.button() == 1 && arrowing) {
			double[] on = at(event.x(), event.y());
			Chess.drag(on[0], on[1]);
			return true;
		}
		if (event.button() != 1 || minecraft.player == null) return false;
		dragged += Math.abs(dx) + Math.abs(dy);
		double s = minecraft.options.sensitivity().get() * 0.6 + 0.2;
		double speed = s * s * s * 8 * minecraft.getWindow().getGuiScale();
		minecraft.player.turn(dx * speed, dy * speed);
		if (dragged >= 4) aside = true;
		return true;
	}

	// A right click without dragging still goes back.
	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (event.button() == 0 && web("mouseReleased", event.x(), event.y())) return true;
		if (event.button() == 0 && sliding) {
			sliding = false;
			Config.saveSize();
			Volume.save();
			return true;
		}
		if (event.button() != 1) return super.mouseReleased(event);
		if (arrowing) {
			arrowing = false;
			if (!Chess.release()) Phone.back();
		} else if (dragged < 4) Phone.back();
		return true;
	}

	@Override
	public void mouseMoved(double x, double y) {
		double[] at = at(x, y);
		Phone.hover(at[0], at[1]);
		if (Phone.on("Browser") && Browser.inside(at[0], at[1])) Browser.mouse("mouseMoved", at[0], at[1]);
	}

	// Turn a mouse position into a pixel on the phone's screen.
	private double[] at(double x, double y) {
		if (pocket) return HandView.toPhone(HandView.current(), x, y, width, height);
		return new double[] {(x - left) * Phone.W / Math.max(1, wide), (y - top) * Phone.H / Math.max(1, tall)};
	}

	@Override
	public boolean mouseScrolled(double x, double y, double dx, double dy) {
		double[] at = at(x, y);
		if (Phone.on("Browser") && Browser.inside(at[0], at[1])) Browser.wheel(at[0], at[1], dy);
		else if (dy != 0) Phone.wheel(dy);
		return true;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		Phone.frame();
		long time = System.nanoTime();
		side.target = Phone.filming() || Phone.usingCamera() || aside ? 1 : 0;
		double at = Anim.clamp(side.update(Math.min(0.1, (time - lastFrame) / 1e9)));
		lastFrame = time;
		// During FaceTime the phone must stay clear of the middle, which is what your camera sends.
		// At the side it also stays left of the hearts and hotbar.
		int clear = width / 2 - Math.max(height * 27 / 160 + 14, 103);
		int full = Math.min((height - 12) * 9 / 16, width - 12);
		int small = Math.min(full, Math.max(80, clear));
		wide = (int) Math.round(full + (small - full) * at);
		wide = Math.round(wide * Phone.size());
		tall = wide * 16 / 9;
		// At the side, leave room for the fingers.
		left = (int) Math.round((width - wide) / 2.0 * (1 - at) + 8 * at);
		// Opened with its key: in the middle of the screen.
		top = (height - tall) / 2 + Math.round((1 - Phone.openAmount()) * height);
		// With only the cursor unlocked, the phone stays in your hand, where the game draws it.
		if (!pocket) g.blit(RenderPipelines.GUI_TEXTURED, Phone.ID, left, top, 0, 0, wide, tall, wide, tall);
		else if (HandView.flat()) HandView.draw(g, width, height);
		if (Phone.closing && Phone.openAmount() < 0.05F) super.onClose();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
