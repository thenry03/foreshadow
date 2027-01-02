package foreshadow.mixin;

import com.mojang.renderpearl.backend.api.RenderPassBackend;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The OpenGL or Vulkan side of a render pass. In the shadow pass the front side still believes it draws to the window, and
 * refuses a scissor that is larger than that.
 */
@Mixin(FrontendRenderPass.class)
public interface ShadowCacheRenderPassAccessor {
	@Accessor("backend")
	RenderPassBackend foreshadow$backend();
}
