package com.pocketphone.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.pocketphone.HandView;
import com.pocketphone.Phone;
import com.pocketphone.PhoneScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Draws the phone's screen where the offhand is. No item and no slot involved.
@Mixin(ItemInHandRenderer.class)
public class HandMixin {
	@Inject(method = "submitHandsWithItems", at = @At("TAIL"))
	private void drawPhone(float partial, PoseStack poseStack, SubmitNodeCollector collector, LocalPlayer player, int light, CallbackInfo ci) {
		Phone.frame();
		var screen = Minecraft.getInstance().gui.screen();
		// The full phone opened with its key is drawn by its own screen. With only the cursor unlocked it stays here.
		if (!Phone.isOut() || screen instanceof PhoneScreen phone && !phone.pocket() || HandView.flat()) return;
		poseStack.pushPose();
		poseStack.translate(HandView.x(), HandView.y(), HandView.z());
		poseStack.mulPose(Axis.YP.rotationDegrees(HandView.turn()));
		poseStack.mulPose(Axis.ZP.rotationDegrees(HandView.lean()));
		poseStack.scale(HandView.size(), HandView.size(), 1);
		HandView.drawn(poseStack.last().pose(), player.getViewXRot(partial), player.getViewYRot(partial));
		collector.submitCustomGeometry(poseStack, RenderTypes.entityCutout(Phone.ID), (pose, buffer) -> {
			corner(pose, buffer, -HandView.HALF_W, -HandView.HALF_H, 0, 1);
			corner(pose, buffer, HandView.HALF_W, -HandView.HALF_H, 1, 1);
			corner(pose, buffer, HandView.HALF_W, HandView.HALF_H, 1, 0);
			corner(pose, buffer, -HandView.HALF_W, HandView.HALF_H, 0, 0);
		});
		poseStack.popPose();
	}

	private static void corner(PoseStack.Pose pose, VertexConsumer buffer, float x, float y, float u, float v) {
		buffer.addVertex(pose, x, y, 0).setColor(-1).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
				.setLight(0xF000F0).setNormal(pose, 0, 1, 0);
	}
}
