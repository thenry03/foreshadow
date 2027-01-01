package foreshadow.mixin;

import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.device.SurfaceException;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuSurface;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTexture;
import it.unimi.dsi.fastutil.longs.LongList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import foreshadow.audit.HookCatalog;
import foreshadow.module.framegen.FrameGenModule;
import foreshadow.module.framegen.WindowImages;

/**
 * Frame generation: while the presenter thread has the window, the game's frames go to that thread. A frame that began
 * with one of them ends with it: only {@code acquireNextTexture} changes who has the window.
 */
@Mixin(VulkanGpuSurface.class)
public abstract class FrameGenSurfaceMixin {
	@Shadow
	@Final
	private VulkanDevice device;
	@Shadow
	@Final
	private LongList swapchainImages;
	@Shadow
	@Final
	private int swapchainImageFormat;
	@Shadow
	private long swapchain;
	@Shadow
	private int swapchainWidth;
	@Shadow
	private int swapchainHeight;
	@Shadow
	private long[] presentSemaphores;
	@Shadow
	private SurfaceException eatenException;
	@Shadow
	private boolean swapchainOutOfDate;

	@Inject(method = "acquireNextTexture()V", at = @At("HEAD"), cancellable = true, require = 0)
	private void foreshadow$frameGenAcquire(CallbackInfo callback) {
		FrameGenModule module = FrameGenModule.INSTANCE;
		// after a failure the window must still be given back
		if (!module.active() && !module.presenting()) {
			return;
		}
		HookCatalog.FRAME_GEN_ACQUIRE.hit();
		if (!module.presenting() && (eatenException != null || swapchainOutOfDate)) {
			return;
		}
		long count = ((FrameGenCommandEncoderAccessor) device.createCommandEncoder()).foreshadow$submitSemaphore();
		if (module.onAcquire(device, this::foreshadow$window, count)) {
			callback.cancel();
		}
	}

	@Inject(method = "blitFromTexture(Lcom/mojang/renderpearl/backend/api/CommandEncoderBackend;"
			+ "Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V", at = @At("HEAD"), cancellable = true,
			require = 0)
	private void foreshadow$frameGenBlit(CommandEncoderBackend encoder, GpuTextureView frame, CallbackInfo callback) {
		FrameGenModule module = FrameGenModule.INSTANCE;
		if (!module.presenting()) {
			return;
		}
		HookCatalog.FRAME_GEN_BLIT.hit();
		module.onBlit((VulkanCommandEncoder) encoder, (VulkanGpuTexture) frame.texture(),
				((FrameGenCommandEncoderAccessor) encoder).foreshadow$currentSubmitIndex());
		callback.cancel();
	}

	@Inject(method = "present()V", at = @At("HEAD"), cancellable = true, require = 0)
	private void foreshadow$frameGenPresent(CallbackInfo callback) {
		FrameGenModule module = FrameGenModule.INSTANCE;
		if (!module.presenting()) {
			return;
		}
		HookCatalog.FRAME_GEN_PRESENT.hit();
		module.onPresent();
		callback.cancel();
	}

	@Inject(method = "configure(Lcom/mojang/renderpearl/api/device/GpuSurface$Configuration;)V", at = @At("HEAD"),
			require = 0)
	private void foreshadow$frameGenConfigure(GpuSurface.Configuration configuration, CallbackInfo callback) {
		if (!FrameGenModule.INSTANCE.presenting()) {
			return;
		}
		HookCatalog.FRAME_GEN_CONFIGURE.hit();
		FrameGenModule.INSTANCE.giveBack();
	}

	@Inject(method = "close()V", at = @At("HEAD"), require = 0)
	private void foreshadow$frameGenClose(CallbackInfo callback) {
		if (!FrameGenModule.INSTANCE.presenting()) {
			return;
		}
		HookCatalog.FRAME_GEN_CLOSE.hit();
		FrameGenModule.INSTANCE.giveBack();
	}

	@Unique
	private WindowImages foreshadow$window() {
		return new WindowImages(swapchain, swapchainImageFormat, swapchainImages.toLongArray(), presentSemaphores,
				swapchainWidth, swapchainHeight);
	}
}
