package foreshadow.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import foreshadow.audit.HookCatalog;
import foreshadow.module.framegen.FrameCapture;
import foreshadow.module.framegen.FrameGenModule;

/**
 * Frame generation: the moment of a frame's camera. {@code Minecraft.run} polls the events, the mouse among them, right
 * before {@code runTick}, and {@code runTick} advances the game's clock, which places the player between two ticks,
 * right at its start.
 */
@Mixin(Minecraft.class)
public abstract class FrameGenMinecraftMixin {
	@Inject(method = "runTick(Z)V", at = @At("HEAD"), require = 0)
	private void foreshadow$frameGenFrameStart(CallbackInfo callback) {
		FrameCapture capture = FrameGenModule.INSTANCE.capture();
		if (capture == null) {
			return;
		}
		HookCatalog.FRAME_GEN_FRAME_START.hit();
		capture.onFrameStart();
	}
}
