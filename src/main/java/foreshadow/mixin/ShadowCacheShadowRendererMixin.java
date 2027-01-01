package foreshadow.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.irisshaders.iris.shadows.ShadowRenderTargets;
import net.irisshaders.iris.shadows.ShadowRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import foreshadow.module.shadowcache.ShadowCacheModule;

/**
 * Shadow cache, the shadow pass itself: the matrix of the saved map, the wide frustum it is drawn with, and the opaque
 * terrain, which is saved after it is drawn or put back instead of drawn. Entities are drawn as always, water only
 * where the map was put back.
 */
@Mixin(ShadowRenderer.class)
public abstract class ShadowCacheShadowRendererMixin {
	@Shadow
	@Final
	private ShadowRenderTargets targets;

	@Inject(method = "createShadowModelView(FFFF)Lcom/mojang/blaze3d/vertex/PoseStack;", at = @At("HEAD"),
			cancellable = true, require = 0)
	private static void foreshadow$shadowCacheModelView(CallbackInfoReturnable<PoseStack> callback) {
		if (!ShadowCacheModule.INSTANCE.active()) {
			return;
		}
		PoseStack saved = ShadowCacheModule.INSTANCE.savedModelView();
		if (saved != null) {
			callback.setReturnValue(saved);
		}
	}

	@Redirect(method = "createShadowFrustum(FLnet/irisshaders/iris/shadows/frustum/FrustumHolder;)"
			+ "Lnet/irisshaders/iris/shadows/frustum/FrustumHolder;", at = @At(value = "INVOKE",
			target = "Lorg/joml/Matrix4fc;mul(Lorg/joml/Matrix4fc;Lorg/joml/Matrix4f;)Lorg/joml/Matrix4f;"),
			require = 0)
	private Matrix4f foreshadow$shadowCacheFrustum(Matrix4fc projection, Matrix4fc view, Matrix4f result) {
		if (!ShadowCacheModule.INSTANCE.active()) {
			return projection.mul(view, result);
		}
		return ShadowCacheModule.INSTANCE.onFrustum(projection, view, result);
	}

	@Redirect(method = "renderShadowPass(Lnet/irisshaders/iris/mixin/LevelRendererAccessor;"
			+ "Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/state/level/CameraRenderState;Z)V",
			at = @At(value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup("
					+ "Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;"
					+ "Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/textures/GpuSampler;"
					+ "Lcom/mojang/renderpearl/api/textures/GpuTextureView;"
					+ "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender$ImprovedFogTextures;ZZ)V", ordinal = 0),
			require = 0)
	private void foreshadow$shadowCacheOpaque(ChunkSectionsToRender sections, ChunkSectionLayerGroup group, RenderPass pass,
			GpuSampler sampler, GpuTextureView atlas, ChunkSectionsToRender.ImprovedFogTextures fog, boolean wireframe,
			boolean waterMask) {
		if (!ShadowCacheModule.INSTANCE.active()) {
			sections.renderGroup(group, pass, sampler, atlas, fog, wireframe, waterMask);
			return;
		}
		ShadowCacheModule.INSTANCE.onOpaque(targets,
				() -> sections.renderGroup(group, pass, sampler, atlas, fog, wireframe, waterMask));
	}

	/** The first close is the one after the opaque terrain. */
	@Inject(method = "renderShadowPass(Lnet/irisshaders/iris/mixin/LevelRendererAccessor;"
			+ "Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/state/level/CameraRenderState;Z)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/RenderPass;close()V", ordinal = 0,
					shift = At.Shift.AFTER), require = 0)
	private void foreshadow$shadowCacheOpaqueEnd(CallbackInfo callback) {
		if (!ShadowCacheModule.INSTANCE.active()) {
			return;
		}
		ShadowCacheModule.INSTANCE.onOpaqueEnd(targets);
	}

	@Redirect(method = "copyPreTranslucentDepth(Lnet/irisshaders/iris/mixin/LevelRendererAccessor;)V",
			at = @At(value = "INVOKE",
					target = "Lnet/irisshaders/iris/shadows/ShadowRenderTargets;copyPreTranslucentDepth()V"),
			require = 0)
	private void foreshadow$shadowCacheDepthCopy(ShadowRenderTargets shadowTargets) {
		if (!ShadowCacheModule.INSTANCE.active()) {
			shadowTargets.copyPreTranslucentDepth();
			return;
		}
		ShadowCacheModule.INSTANCE.onDepthCopy(shadowTargets);
	}

	@Redirect(method = "renderShadowPass(Lnet/irisshaders/iris/mixin/LevelRendererAccessor;"
			+ "Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/state/level/CameraRenderState;Z)V",
			at = @At(value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup("
					+ "Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;"
					+ "Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/textures/GpuSampler;"
					+ "Lcom/mojang/renderpearl/api/textures/GpuTextureView;"
					+ "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender$ImprovedFogTextures;ZZ)V", ordinal = 1),
			require = 0)
	private void foreshadow$shadowCacheTranslucent(ChunkSectionsToRender sections, ChunkSectionLayerGroup group,
			RenderPass pass, GpuSampler sampler, GpuTextureView atlas, ChunkSectionsToRender.ImprovedFogTextures fog,
			boolean wireframe, boolean waterMask) {
		if (!ShadowCacheModule.INSTANCE.active()) {
			sections.renderGroup(group, pass, sampler, atlas, fog, wireframe, waterMask);
			return;
		}
		ShadowCacheModule.INSTANCE.onTranslucent(targets, pass,
				() -> sections.renderGroup(group, pass, sampler, atlas, fog, wireframe, waterMask));
	}

	@Inject(method = "renderShadowPass(Lnet/irisshaders/iris/mixin/LevelRendererAccessor;"
			+ "Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/state/level/CameraRenderState;Z)V",
			at = @At("RETURN"), require = 0)
	private void foreshadow$shadowCacheShadowReturn(CallbackInfo callback) {
		if (!ShadowCacheModule.INSTANCE.active()) {
			return;
		}
		ShadowCacheModule.INSTANCE.onShadowReturn();
	}
}
