package com.pocketphone;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import net.minecraft.client.Minecraft;

// The fast camera: the graphics card shrinks the picture, and only the small copy is read back,
// one frame later, so the game never waits. OpenGL only; anything else uses a normal screenshot.
final class Capture {
	static final int WIDE = 216, TALL = 384;
	private static int source, target, image, buffer;
	private static boolean pending, broken;
	private static final ByteBuffer PIXELS = BufferUtils.createByteBuffer(WIDE * TALL * 4);

	// False means this way does not work here. "done" gets the previous frame.
	static boolean grab(java.util.function.Consumer<BufferedImage> done) {
		if (broken) return false;
		try {
			Object screen = Minecraft.getInstance().gameRenderer.mainRenderTarget();
			Object color = screen.getClass().getMethod("getColorTexture").invoke(screen);
			var id = color.getClass().getMethod("glId");
			id.setAccessible(true);
			read(color, (int) id.invoke(color), done);
			return true;
		} catch (Throwable e) {
			broken = true;
			System.out.println("Pocket Phone: fast camera not available, using screenshots (" + e + ")");
			return false;
		}
	}

	private static void read(Object color, int texture, java.util.function.Consumer<BufferedImage> done) throws Exception {
		int oldRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING), oldDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
		int oldPack = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING), oldTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
		int oldRender = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING), oldRow = GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH);
		boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
		try {
			if (buffer == 0) {
				source = GL30.glGenFramebuffers();
				target = GL30.glGenFramebuffers();
				image = GL30.glGenRenderbuffers();
				GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, image);
				GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL11.GL_RGBA8, WIDE, TALL);
				GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target);
				GL30.glFramebufferRenderbuffer(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL30.GL_RENDERBUFFER, image);
				buffer = GL15.glGenBuffers();
				GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, buffer);
				GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, (long) WIDE * TALL * 4, GL15.GL_STREAM_READ);
			}
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, buffer);
			if (pending) {
				PIXELS.clear();
				GL15.glGetBufferSubData(GL21.GL_PIXEL_PACK_BUFFER, 0, PIXELS);
				var out = new BufferedImage(WIDE, TALL, BufferedImage.TYPE_INT_RGB);
				int[] rgb = ((java.awt.image.DataBufferInt) out.getRaster().getDataBuffer()).getData();
				for (int i = 0; i < rgb.length; i++) {
					rgb[i] = (PIXELS.get(i * 4) & 255) << 16 | (PIXELS.get(i * 4 + 1) & 255) << 8 | PIXELS.get(i * 4 + 2) & 255;
				}
				pending = false;
				done.accept(out);
			}
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
			int width = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
			int height = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
			if (width < 2 || height < 2) throw new IllegalStateException("no picture");
			// The full height of the screen, so your friend sees as much as your view allows.
			int tall = height, wide = Math.min(width, tall * Video.WIDTH / Video.HEIGHT);
			int x = (width - wide) / 2, y = (height - tall) / 2;
			GL11.glDisable(GL11.GL_SCISSOR_TEST);
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, source);
			GL30.glFramebufferTexture2D(GL30.GL_READ_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target);
			if (GL30.glCheckFramebufferStatus(GL30.GL_READ_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("cannot read the screen");
			// OpenGL's picture is upside down, so flip it while shrinking.
			GL30.glBlitFramebuffer(x, y, x + wide, y + tall, 0, TALL, WIDE, 0, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, target);
			GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
			GL11.glReadPixels(0, 0, WIDE, TALL, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
			pending = true;
		} finally {
			// Put everything back the way the game left it.
			GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, oldRow);
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, oldTexture);
			GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, oldRender);
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, oldPack);
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, oldRead);
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, oldDraw);
			if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
		}
	}
}
