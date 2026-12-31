package com.pocketphone;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import org.lwjgl.glfw.GLFW;

public class PhoneClient implements ClientModInitializer {
	private static KeyMapping accept, decline, mute, hangUp;
	static KeyMapping cursorKey, openKey;
	// Their own heading on the Controls > Key Binds page.
	private static final KeyMapping.Category KEYS = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("pocketphone", "phone"));

	static String answerKeys() {
		return accept.getTranslatedKeyMessage().getString() + " answer, " + decline.getTranslatedKeyMessage().getString() + " decline";
	}

	@Override
	public void onInitializeClient() {
		KeyMapping open = openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.pocketphone.open", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_P, KEYS));
		accept = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.pocketphone.accept", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Y, KEYS));
		decline = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.pocketphone.decline", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_N, KEYS));
		cursorKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.pocketphone.cursor", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT, KEYS));
		// Not set until you choose keys for them.
		mute = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.pocketphone.mute", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, KEYS));
		hangUp = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.pocketphone.hangup", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, KEYS));
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("pocketphone", "phone"), HandView::hud);
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("pocketphone", "notification"), Notify::hud);
		ClientPlayNetworking.registerGlobalReceiver(Packet.TYPE, (packet, context) -> context.client().execute(() -> Call.receive(packet)));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
			// A call in progress is kept, in case you are only changing servers.
			boolean keep = Call.state == Call.State.TALKING && !Call.demo && Relay.ready();
			if (keep) Call.away();
			else {
				// Through the relay the other person can still be told that you left.
				if (Relay.ready() && Call.state != Call.State.IDLE && !Call.demo) for (String n : Call.group() ? Call.MEMBERS : java.util.List.of(Call.peer)) Relay.send(n, Packet.END, new byte[0]);
				Call.reset();
			}
			YouTube.stop();
			if (!keep) Relay.close();
		}));
		// Before the player moves, so walking with the phone open has no delay.
		ClientTickEvents.START_CLIENT_TICK.register(client -> {
			if (client.player != null && client.gui.screen() instanceof PhoneScreen phone) phone.walk(client);
		});
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (open.consumeClick()) show(client, false);
			while (cursorKey.consumeClick()) show(client, true);
			while (mute.consumeClick()) if (Call.state == Call.State.TALKING) {
				Call.muted = !Call.muted;
				Phone.poke();
			}
			while (hangUp.consumeClick()) if (Call.state != Call.State.IDLE) Call.hangUp();
			while (accept.consumeClick()) if (Call.state == Call.State.RINGING) Call.accept();
			while (decline.consumeClick()) if (Call.state == Call.State.RINGING) Call.hangUp();
			if (client.player != null) {
				Call.back();
				Relay.tick(client);
				Updater.check();
			}
			else Call.away();
			Phone.tick(client);
		});
	}

	private static void show(Minecraft client, boolean pocket) {
		if (client.player != null && client.gui.screen() == null) {
			// P puts away a phone that is in your offhand.
			if (!pocket && Phone.held && !Phone.closing && Call.state == Call.State.IDLE) {
				Phone.held = false;
				Phone.closing = true;
				return;
			}
			Skin.load();
			client.gui.setScreen(new PhoneScreen(pocket));
		}
	}
}
