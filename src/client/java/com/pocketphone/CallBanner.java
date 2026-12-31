package com.pocketphone;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.*;
import java.awt.image.BufferedImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

// The cards shown while the phone is put away. Calls and messages share one look.
final class CallBanner {
	private static final Identifier ID = Identifier.fromNamespaceAndPath("pocketphone", "callbanner");
	private static final int W = 170, H = 52, S = 3;
	private static DynamicTexture texture;
	private static String painted = "";

	// An incoming call.
	static void draw(GuiGraphicsExtractor g) {
		var skin = Skins.get(Call.peer);
		String keys = PhoneClient.answerKeys();
		String now = "call" + Call.peer + Call.video + (skin != null) + Avatars.version + Config.blocky + keys + Call.MEMBERS + Call.MEMBERS.stream().filter(n -> Skins.get(n) != null).count();
		show(g, now, c -> call(c, keys), 1);
	}

	// A message or any other notification, sliding in from the top.
	static void note(GuiGraphicsExtractor g, Notify.Note note, double slide) {
		show(g, "note" + note.time() + note.title() + note.body() + Config.blocky, c -> {
			c.translate(-5, 2);
			Screens.note(c, note, 0, false);
		}, slide);
	}

	private static void show(GuiGraphicsExtractor g, String now, java.util.function.Consumer<Graphics2D> paint, double slide) {
		if (texture == null) {
			texture = new SmoothTexture("call banner", W * S, H * S);
			Minecraft.getInstance().getTextureManager().register(ID, texture);
		}
		if (!now.equals(painted)) {
			painted = now;
			var out = new BufferedImage(W * S, H * S, BufferedImage.TYPE_INT_ARGB);
			Graphics2D c = out.createGraphics();
			c.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			c.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			c.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
			c.scale(S, S);
			paint.accept(c);
			c.dispose();
			NativeImage pixels = texture.getPixels();
			for (int y = 0; y < H * S; y++) for (int x = 0; x < W * S; x++) pixels.setPixel(x, y, out.getRGB(x, y));
			texture.upload();
		}
		int w = Math.min(204 * Config.bannerSize / 100, g.guiWidth() - 8), h = w * H / W;
		int y = (int) Math.round(-h + (h + 6) * slide);
		g.blit(RenderPipelines.GUI_TEXTURED, ID, (g.guiWidth() - w) / 2, y, 0, 0, w, h, w, h);
	}

	private static void call(Graphics2D g, String keys) {
		Screens.card(g, 4, 2, 162, 49, 18, new Color(0x2C2C2E), false);
		if (Call.group()) {
			var people = new java.util.ArrayList<>(Call.MEMBERS);
			people.add(Messages.me());
			for (int i = 0; i < Math.min(4, people.size()); i++) {
				Screens.avatar(g, people.get(i), false, 10 + i % 2 * 13, 13 + i / 2 * 13, 12);
			}
		} else Screens.avatar(g, Call.peer, false, 11, 14, 24);
		Screens.write(g, Screens.fit(g, Screens.shortName(Call.peer), 72, Font.BOLD, 10), 40, 19, Font.BOLD, 10, Color.WHITE);
		Screens.write(g, Call.video ? "FaceTime Video" : "Phone call", 40, 31, Font.PLAIN, 9, new Color(0xD1D1D6));
		Screens.write(g, Screens.fit(g, keys, 118, Font.PLAIN, 7), 40, 43, Font.PLAIN, 7, new Color(0x8E8E93));
		for (int i = 0; i < 2; i++) {
			int x = 116 + i * 24;
			g.setColor(new Color(i == 0 ? 0xFF3B30 : 0x30D158));
			Ui.fillOval(g, x, 12, 21, 21);
			Graphics2D h = (Graphics2D) g.create();
			h.translate(x + 10.5, 22.5);
			if (i == 1) h.rotate(-Math.PI * 0.75);
			h.setColor(Color.WHITE);
			h.setStroke(new BasicStroke(3, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			h.drawArc(-6, -1, 12, 7, 30, 120);
			h.dispose();
		}
	}
}
