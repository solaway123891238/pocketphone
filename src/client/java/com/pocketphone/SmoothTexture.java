package com.pocketphone;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.client.renderer.texture.DynamicTexture;

// A normal dynamic texture, but smoothed when it is scaled, so the phone does not look pixelated.
final class SmoothTexture extends DynamicTexture {
	SmoothTexture(String label, int width, int height) {
		super(() -> label, width, height, true);
		sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
	}
}
