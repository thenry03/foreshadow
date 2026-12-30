package foreshadow.mixin;

import java.util.List;

import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildOutput;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.SectionTree;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import foreshadow.module.shadowcache.ShadowCacheModule;

/**
 * Shadow cache, terrain: Iris searches the sections of the shadow pass again in every frame
 * ({@code renderOutOfGraph}), which a reused map does not need; and the events that make a saved map useless.
 */
@Mixin(RenderSectionManager.class)
public abstract class ShadowCacheSectionManagerMixin {
	@Shadow
	private SectionTree renderTree;

	@Unique
	private SectionTree foreshadow$savedTree;

	@Inject(method = "renderOutOfGraph(Lnet/caffeinemc/mods/sodium/client/render/viewport/Viewport;"
			+ "Lnet/caffeinemc/mods/sodium/client/util/FogParameters;)V", at = @At("HEAD"), cancellable = true,
			require = 0)
	private void foreshadow$shadowCacheSectionSearch(CallbackInfo callback) {
		if (!ShadowCacheModule.INSTANCE.active()) {
			return;
		}
		if (ShadowCacheModule.INSTANCE.keepSections(this)) {
			// Iris keeps the lists of the shadow pass between frames, but not the tree its entity culling asks
			renderTree = foreshadow$savedTree;
			callback.cancel();
		}
	}

	@Inject(method = "renderOutOfGraph(Lnet/caffeinemc/mods/sodium/client/render/viewport/Viewport;"
			+ "Lnet/caffeinemc/mods/sodium/client/util/FogParameters;)V", at = @At("TAIL"), require = 0)
	private void foreshadow$shadowCacheSectionsFound(CallbackInfo callback) {
		if (!ShadowCacheModule.INSTANCE.active()) {
			return;
		}
		if (ShadowCacheModule.INSTANCE.onSectionsFound(this)) {
			foreshadow$savedTree = renderTree;
		}
	}

	@Inject(method = "onSectionRemoved(III)V", at = @At("HEAD"), require = 0)
	private void foreshadow$shadowCacheSectionRemoved(int x, int y, int z, CallbackInfo callback) {
		if (!ShadowCacheModule.INSTANCE.active()) {
			return;
		}
		ShadowCacheModule.INSTANCE.onSectionRemoved(x, z);
	}

	@Inject(method = "scheduleRebuild(IIIZ)V", at = @At("HEAD"), require = 0)
	private void foreshadow$shadowCacheRebuild(int x, int y, int z, boolean playerChanged, CallbackInfo callback) {
		if (!ShadowCacheModule.INSTANCE.active()) {
			return;
		}
		ShadowCacheModule.INSTANCE.onRebuildScheduled(x, y, z, playerChanged);
	}

	@Inject(method = "updateWithResult(Lnet/caffeinemc/mods/sodium/client/render/viewport/Viewport;"
			+ "Lnet/caffeinemc/mods/sodium/client/render/chunk/RenderSection;"
			+ "Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildOutput;Ljava/util/List;)I",
			at = @At("HEAD"), require = 0)
	private void foreshadow$shadowCacheMesh(Viewport viewport, RenderSection section, ChunkBuildOutput output,
			List<RenderSection> sections, CallbackInfoReturnable<Integer> callback) {
		if (!ShadowCacheModule.INSTANCE.active()) {
			return;
		}
		ShadowCacheModule.INSTANCE.onMeshArrived(section);
	}
}
