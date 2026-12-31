package com.pocketphone;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

// Relay address, port and a few options. Opened from Mod Menu or the phone's settings.
public class ConfigScreen extends Screen {
	private final Screen parent;
	private EditBox host, port;
	private String problem = "";

	public ConfigScreen(Screen parent) {
		super(Component.literal("Pocket Phone"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int x = width / 2 - 100, y = height / 2 - 70;
		String oldHost = host == null ? Config.host() : host.getValue(), oldPort = port == null ? Config.port() : port.getValue();
		host = new EditBox(font, x, y, 200, 20, Component.literal("Relay address"));
		host.setMaxLength(253);
		host.setValue(oldHost);
		port = new EditBox(font, x, y + 36, 200, 20, Component.literal("Relay port"));
		port.setMaxLength(5);
		port.setValue(oldPort);
		addRenderableWidget(host);
		addRenderableWidget(port);
		addRenderableWidget(Button.builder(banners(), button -> {
			Config.banners = !Config.banners;
			Config.write("banners.txt", Config.banners ? "on" : "off");
			button.setMessage(banners());
		}).bounds(x, y + 64, 200, 20).build());
		addRenderableWidget(Button.builder(quality(), button -> {
			Config.highQuality = !Config.highQuality;
			Config.write("quality.txt", Config.highQuality ? "high" : "fast");
			button.setMessage(quality());
		}).bounds(x, y + 88, 200, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Save"), button -> save()).bounds(x, y + 118, 98, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Cancel"), button -> onClose()).bounds(x + 102, y + 118, 98, 20).build());
	}

	private static Component banners() {
		return Component.literal("Notification banners: " + (Config.banners ? "On" : "Off"));
	}

	private static Component quality() {
		return Component.literal("Phone quality: " + (Config.highQuality ? "High" : "Fast") + " (after restart)");
	}

	private void save() {
		String h = host.getValue().trim(), p = port.getValue().trim();
		if (!Config.validPort(p)) {
			problem = "The port must be a number from 1 to 65535";
			return;
		}
		if (h.contains(":") || h.contains(" ")) {
			problem = "Put only the address in the first box";
			return;
		}
		Config.write("relay.txt", h.isEmpty() ? "" : h + ":" + p);
		// Drop the old connection so the new address is used straight away.
		Relay.close();
		onClose();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		super.extractRenderState(g, mouseX, mouseY, delta);
		int x = width / 2 - 100, y = height / 2 - 70;
		g.centeredText(font, "Pocket Phone", width / 2, y - 28, 0xFFFFFFFF);
		g.text(font, "Relay address (empty = off)", x, y - 11, 0xFFAAAAAA);
		g.text(font, "Port (must match the relay server)", x, y + 25, 0xFFAAAAAA);
		g.centeredText(font, problem.isEmpty() ? "Relay: " + Relay.status : problem, width / 2, y + 146, problem.isEmpty() ? 0xFFAAAAAA : 0xFFFF6666);
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
