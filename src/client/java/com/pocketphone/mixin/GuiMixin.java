package com.pocketphone.mixin;

import com.pocketphone.Phone;
import net.minecraft.client.gui.render.GuiRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// The world is drawn and the menus are not yet, which is the moment to take a call's picture.
@Mixin(GuiRenderer.class)
public class GuiMixin {
	@Inject(method = "render", at = @At("HEAD"))
	private void beforeMenus(CallbackInfo ci) {
		Phone.grabFrame();
	}
}
