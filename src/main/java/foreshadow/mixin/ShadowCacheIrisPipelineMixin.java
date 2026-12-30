package foreshadow.mixin;

import com.google.common.collect.ImmutableList;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.irisshaders.iris.pipeline.programs.ComputeProgram;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.shaderpack.properties.PackShadowDirectives;
import net.irisshaders.iris.shadows.ShadowRenderTargets;
import net.irisshaders.iris.targets.ClearPass;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import foreshadow.module.shadowcache.ShadowCacheModule;

/**
 * Shadow cache, start of the frame: Iris clears its shadow map in {@code beginLevelRendering}, long before the shadow
 * pass, so whether the saved map is reused has to be decided here.
 */
@Mixin(IrisRenderingPipeline.class)
public abstract class ShadowCacheIrisPipelineMixin {
	@Shadow
	private ShadowRenderTargets shadowRenderTargets;

	@Shadow
	private ImmutableList<ClearPass> shadowClearPasses;

	@Shadow
	@Final
	private PackShadowDirectives shadowDirectives;

	@Shadow
	@Final
	private ComputeProgram[] shadowComputes;

	@Inject(method = "beginLevelRendering()V", at = @At("HEAD"), require = 0)
	private void foreshadow$shadowCacheBegin(CallbackInfo callback) {
		if (!ShadowCacheModule.INSTANCE.active()) {
			return;
		}
		ShadowCacheModule.INSTANCE.onBeginLevel(this, shadowRenderTargets, shadowDirectives, shadowComputes);
	}

	@Redirect(method = "beginLevelRendering()V", at = @At(value = "INVOKE",
			target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;clearDepthTexture("
					+ "Lcom/mojang/renderpearl/api/textures/GpuTexture;D)V"), require = 0)
	private void foreshadow$shadowCacheClearDepth(CommandEncoder encoder, GpuTexture texture, double depth) {
		if (!ShadowCacheModule.INSTANCE.active() || !ShadowCacheModule.INSTANCE.keepDepth()) {
			encoder.clearDepthTexture(texture, depth);
		}
	}

	@Redirect(method = "beginLevelRendering()V", at = @At(value = "FIELD",
			target = "Lnet/irisshaders/iris/pipeline/IrisRenderingPipeline;"
					+ "shadowClearPasses:Lcom/google/common/collect/ImmutableList;",
			opcode = Opcodes.GETFIELD), require = 0)
	private ImmutableList<ClearPass> foreshadow$shadowCacheClearColors(IrisRenderingPipeline pipeline) {
		if (!ShadowCacheModule.INSTANCE.active() || !ShadowCacheModule.INSTANCE.keepColors()) {
			return shadowClearPasses;
		}
		return ImmutableList.of();
	}
}
