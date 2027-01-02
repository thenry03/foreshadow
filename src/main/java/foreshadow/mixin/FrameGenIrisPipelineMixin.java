package foreshadow.mixin;

import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import foreshadow.audit.HookCatalog;
import foreshadow.module.framegen.FrameCapture;
import foreshadow.module.framegen.FrameGenModule;

/**
 * Frame generation: the camera and the depth of a frame. Iris takes the camera's matrices at {@code LevelRenderer.render}
 * HEAD and calls {@code beginLevelRendering} next; after {@code finalizeLevelRendering} the main target holds the
 * finished world with the hand, and the depth of both.
 */
@Mixin(IrisRenderingPipeline.class)
public abstract class FrameGenIrisPipelineMixin {
	@Inject(method = "beginLevelRendering()V", at = @At("HEAD"), require = 0)
	private void foreshadow$frameGenLevelBegin(CallbackInfo callback) {
		FrameCapture capture = FrameGenModule.INSTANCE.capture();
		if (capture == null) {
			return;
		}
		HookCatalog.FRAME_GEN_LEVEL_BEGIN.hit();
		capture.onLevelBegin();
	}

	@Inject(method = "finalizeLevelRendering()V", at = @At("RETURN"), require = 0)
	private void foreshadow$frameGenLevelEnd(CallbackInfo callback) {
		FrameCapture capture = FrameGenModule.INSTANCE.capture();
		if (capture == null) {
			return;
		}
		HookCatalog.FRAME_GEN_LEVEL_END.hit();
		capture.onLevelEnd();
	}
}
