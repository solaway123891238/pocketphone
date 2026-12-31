package com.pocketphone;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

public class Common implements ModInitializer {
	@Override
	public void onInitialize() {
		PayloadTypeRegistry.serverboundPlay().register(Packet.TYPE, Packet.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Packet.TYPE, Packet.CODEC);

		// The server only passes packets on, and stamps the real sender's name on them.
		ServerPlayNetworking.registerGlobalReceiver(Packet.TYPE, (packet, context) -> {
			var from = context.player();
			var to = context.server().getPlayerList().getPlayerByName(packet.peer());
			if (to != null && to != from && ServerPlayNetworking.canSend(to, Packet.TYPE)) {
				ServerPlayNetworking.send(to, new Packet(from.getGameProfile().name(), packet.kind(), packet.data()));
			} else {
				ServerPlayNetworking.send(from, new Packet(packet.peer(), Packet.END, new byte[0]));
			}
		});
	}
}
