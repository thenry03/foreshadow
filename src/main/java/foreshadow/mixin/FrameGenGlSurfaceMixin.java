package foreshadow.mixin;

import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.opengl.GlSurface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import foreshadow.audit.HookCatalog;
import foreshadow.module.framegen.FrameGenModule;

/** Frame generation with OpenGL: the same as {@link FrameGenSurfaceMixin}. */
@Mixin(GlSurface.class)
public abstract class FrameGenGlSurfaceMixin {
	@Shadow
	private int swapchainWidth;
	@Shadow
	private int swapchainHeight;

	/** At the end: a minimised window throws before. */
	@Inject(method = "acquireNextTexture()V", at = @At("RETURN"), require = 0)
	private void foreshadow$frameGenGlAcquire(CallbackInfo callback) {
		FrameGenModule module = FrameGenModule.INSTANCE;
		// after a failure the window must still be given back
		if (!module.active() && !module.presenting()) {
			return;
		}
		HookCatalog.FRAME_GEN_GL_ACQUIRE.hit();
		module.onAcquire(slotNanos -> module.withOpenGl(swapchainWidth, swapchainHeight, slotNanos));
	}

	@Inject(method = "blitFromTexture(Lcom/mojang/renderpearl/backend/api/CommandEncoderBackend;"
			+ "Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V", at = @At("HEAD"), cancellable = true,
			require = 0)
	private void foreshadow$frameGenGlBlit(CommandEncoderBackend encoder, GpuTextureView frame,
			CallbackInfo callback) {
		if (!FrameGenModule.INSTANCE.presenting()) {
			return;
		}
		HookCatalog.FRAME_GEN_GL_BLIT.hit();
		FrameGenModule.INSTANCE.onBlit(encoder, frame.texture());
		callback.cancel();
	}

	@Inject(method = "present()V", at = @At("HEAD"), cancellable = true, require = 0)
	private void foreshadow$frameGenGlPresent(CallbackInfo callback) {
		if (!FrameGenModule.INSTANCE.presenting()) {
			return;
		}
		HookCatalog.FRAME_GEN_GL_PRESENT.hit();
		FrameGenModule.INSTANCE.onPresent();
		callback.cancel();
	}

	@Inject(method = "configure(Lcom/mojang/renderpearl/api/device/GpuSurface$Configuration;)V", at = @At("HEAD"),
			require = 0)
	private void foreshadow$frameGenGlConfigure(GpuSurface.Configuration configuration, CallbackInfo callback) {
		if (!FrameGenModule.INSTANCE.presenting()) {
			return;
		}
		HookCatalog.FRAME_GEN_GL_CONFIGURE.hit();
		FrameGenModule.INSTANCE.giveBack();
	}

	@Inject(method = "close()V", at = @At("HEAD"), require = 0)
	private void foreshadow$frameGenGlClose(CallbackInfo callback) {
		if (!FrameGenModule.INSTANCE.presenting()) {
			return;
		}
		HookCatalog.FRAME_GEN_GL_CLOSE.hit();
		FrameGenModule.INSTANCE.giveBack();
	}
}
