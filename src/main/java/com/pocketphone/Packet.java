package com.pocketphone;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record Packet(String peer, byte kind, byte[] data) implements CustomPacketPayload {
	public static final byte RING = 0, RING_VIDEO = 1, ACCEPT = 2, END = 3, AUDIO = 4, VIDEO = 5, TEXT = 6;
	public static final Type<Packet> TYPE = new Type<>(Identifier.fromNamespaceAndPath("pocketphone", "call"));
	public static final StreamCodec<RegistryFriendlyByteBuf, Packet> CODEC = StreamCodec.composite(
			ByteBufCodecs.stringUtf8(16), Packet::peer,
			ByteBufCodecs.BYTE, Packet::kind,
			ByteBufCodecs.byteArray(24000), Packet::data,
			Packet::new);

	@Override
	public Type<Packet> type() {
		return TYPE;
	}
}
