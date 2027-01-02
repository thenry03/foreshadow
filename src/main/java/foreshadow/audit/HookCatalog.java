package foreshadow.audit;

import java.util.ArrayList;
import java.util.List;

import foreshadow.audit.Hook.Expectation;

/**
 * Every hook of the mod, in one place, so the mixin plugin can check them before any module exists.
 *
 * <p>Adding a mixin means adding its hook here and to its module's hook list.
 */
public final class HookCatalog {
	private static final String MIXIN_PACKAGE = "foreshadow.mixin.";
	private static final String MINECRAFT = "net.minecraft.client.Minecraft";
	private static final String DEBUG_SCREEN = "net.minecraft.client.gui.components.debug.";
	private static final String IRIS_PIPELINE = "net.irisshaders.iris.pipeline.IrisRenderingPipeline";
	private static final String SHADOW_RENDERER = "net.irisshaders.iris.shadows.ShadowRenderer";
	private static final String RENDER_SECTION_MANAGER =
			"net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager";
	private static final String SHADOW_CACHE_IRIS_PIPELINE = MIXIN_PACKAGE + "ShadowCacheIrisPipelineMixin";
	private static final String SHADOW_CACHE_SHADOW_RENDERER = MIXIN_PACKAGE + "ShadowCacheShadowRendererMixin";
	private static final String SHADOW_CACHE_SECTION_MANAGER = MIXIN_PACKAGE + "ShadowCacheSectionManagerMixin";
	private static final String VULKAN = "com.mojang.renderpearl.backend.vulkan.";
	private static final String FRAME_GEN_SURFACE = MIXIN_PACKAGE + "FrameGenSurfaceMixin";
	private static final String FRAME_GEN_GL_SURFACE = MIXIN_PACKAGE + "FrameGenGlSurfaceMixin";
	private static final String GL_SURFACE = "com.mojang.renderpearl.backend.opengl.GlSurface";
	private static final String FRAME_GEN_IRIS_PIPELINE = MIXIN_PACKAGE + "FrameGenIrisPipelineMixin";
	private static final String SHADOW_PASS_DESCRIPTOR = "(Lnet/irisshaders/iris/mixin/LevelRendererAccessor;"
			+ "Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/state/level/CameraRenderState;Z)V";

	/** Per-frame clock of the hook audit itself: {@code Minecraft.runTick} runs once per frame. */
	public static final Hook AUDIT_CLOCK = new Hook("core.auditClock", MIXIN_PACKAGE + "AuditClockMixin", MINECRAFT,
			"runTick", "(Z)V", "foreshadow$auditClock", Expectation.EVERY_FRAME);

	/** F3: the game knows the mod's lines. Without this or the next one they are missing, and nothing else. */
	public static final Hook DEBUG_ENTRY = new Hook("core.debugEntry", MIXIN_PACKAGE + "DebugScreenEntriesMixin",
			DEBUG_SCREEN + "DebugScreenEntries", "bootstrap", "(Lnet/minecraft/core/WritableRegistry;)V",
			"foreshadow$debugEntry", Expectation.SOMETIMES);
	/** F3: and shows them. */
	public static final Hook DEBUG_ENTRY_SHOWN = new Hook("core.debugEntryShown",
			MIXIN_PACKAGE + "DebugScreenEntryListMixin", DEBUG_SCREEN + "DebugScreenEntryList", "rebuildCurrentList", "()V",
			"foreshadow$debugEntryShown", Expectation.SOMETIMES);

	/** Shadow cache: decides about the frame before Iris clears the shadow map; only with a shader pack in use. */
	public static final Hook SHADOW_CACHE_BEGIN = new Hook("shadowCache.begin",
			SHADOW_CACHE_IRIS_PIPELINE, IRIS_PIPELINE, "beginLevelRendering", "()V",
			"foreshadow$shadowCacheBegin", Expectation.EVERY_FRAME);
	/** Shadow cache: no clear of the depth of a map that is reused. */
	public static final Hook SHADOW_CACHE_CLEAR_DEPTH = new Hook("shadowCache.clearDepth",
			SHADOW_CACHE_IRIS_PIPELINE, IRIS_PIPELINE, "beginLevelRendering", "()V",
			"foreshadow$shadowCacheClearDepth", Expectation.SOMETIMES);
	/** Shadow cache: nor of its colours. */
	public static final Hook SHADOW_CACHE_CLEAR_COLORS = new Hook("shadowCache.clearColors",
			SHADOW_CACHE_IRIS_PIPELINE, IRIS_PIPELINE, "beginLevelRendering", "()V",
			"foreshadow$shadowCacheClearColors", Expectation.SOMETIMES);
	/** Shadow cache: the matrix of the saved map, for the shadow pass and for the pack's uniforms. */
	public static final Hook SHADOW_CACHE_MODEL_VIEW = new Hook("shadowCache.modelView",
			SHADOW_CACHE_SHADOW_RENDERER, SHADOW_RENDERER, "createShadowModelView",
			"(FFFF)Lcom/mojang/blaze3d/vertex/PoseStack;",
			"foreshadow$shadowCacheModelView", Expectation.SOMETIMES);
	/** Shadow cache: the wide frustum of a map that will be saved. */
	public static final Hook SHADOW_CACHE_FRUSTUM = new Hook("shadowCache.frustum",
			SHADOW_CACHE_SHADOW_RENDERER, SHADOW_RENDERER, "createShadowFrustum",
			"(FLnet/irisshaders/iris/shadows/frustum/FrustumHolder;)"
					+ "Lnet/irisshaders/iris/shadows/frustum/FrustumHolder;",
			"foreshadow$shadowCacheFrustum", Expectation.SOMETIMES);
	/** Shadow cache: the opaque terrain is drawn and saved, or put back. */
	public static final Hook SHADOW_CACHE_OPAQUE = new Hook("shadowCache.opaque",
			SHADOW_CACHE_SHADOW_RENDERER, SHADOW_RENDERER, "renderShadowPass", SHADOW_PASS_DESCRIPTOR,
			"foreshadow$shadowCacheOpaque", Expectation.SOMETIMES);
	/** Shadow cache: the same with Vulkan, where the map can only be copied after the render pass. */
	public static final Hook SHADOW_CACHE_OPAQUE_END = new Hook("shadowCache.opaqueEnd",
			SHADOW_CACHE_SHADOW_RENDERER, SHADOW_RENDERER, "renderShadowPass", SHADOW_PASS_DESCRIPTOR,
			"foreshadow$shadowCacheOpaqueEnd", Expectation.SOMETIMES);
	/** Shadow cache: Iris's copy of the depth before the water, only of the part that was put back. */
	public static final Hook SHADOW_CACHE_DEPTH_COPY = new Hook("shadowCache.depthCopy",
			SHADOW_CACHE_SHADOW_RENDERER, SHADOW_RENDERER, "copyPreTranslucentDepth",
			"(Lnet/irisshaders/iris/mixin/LevelRendererAccessor;)V", "foreshadow$shadowCacheDepthCopy",
			Expectation.SOMETIMES);
	/** Shadow cache: and the water, there too. */
	public static final Hook SHADOW_CACHE_TRANSLUCENT = new Hook("shadowCache.translucent",
			SHADOW_CACHE_SHADOW_RENDERER, SHADOW_RENDERER, "renderShadowPass", SHADOW_PASS_DESCRIPTOR,
			"foreshadow$shadowCacheTranslucent", Expectation.SOMETIMES);
	/** Shadow cache: the map of this frame is complete. */
	public static final Hook SHADOW_CACHE_SHADOW_RETURN = new Hook("shadowCache.shadowReturn",
			SHADOW_CACHE_SHADOW_RENDERER, SHADOW_RENDERER, "renderShadowPass", SHADOW_PASS_DESCRIPTOR,
			"foreshadow$shadowCacheShadowReturn", Expectation.SOMETIMES);
	/** Shadow cache: Iris's search for the sections of the shadow pass. */
	public static final Hook SHADOW_CACHE_SECTION_SEARCH = new Hook("shadowCache.sectionSearch",
			SHADOW_CACHE_SECTION_MANAGER, RENDER_SECTION_MANAGER, "renderOutOfGraph",
			"(Lnet/caffeinemc/mods/sodium/client/render/viewport/Viewport;"
					+ "Lnet/caffeinemc/mods/sodium/client/util/FogParameters;)V",
			"foreshadow$shadowCacheSectionSearch", Expectation.SOMETIMES);
	/** Shadow cache: what it found, for the entity culling of a reuse frame. */
	public static final Hook SHADOW_CACHE_SECTIONS_FOUND = new Hook("shadowCache.sectionsFound",
			SHADOW_CACHE_SECTION_MANAGER, RENDER_SECTION_MANAGER, "renderOutOfGraph",
			"(Lnet/caffeinemc/mods/sodium/client/render/viewport/Viewport;"
					+ "Lnet/caffeinemc/mods/sodium/client/util/FogParameters;)V",
			"foreshadow$shadowCacheSectionsFound", Expectation.SOMETIMES);
	/** Shadow cache: the lists of a saved map may hold this section. */
	public static final Hook SHADOW_CACHE_SECTION_REMOVED = new Hook("shadowCache.sectionRemoved",
			SHADOW_CACHE_SECTION_MANAGER, RENDER_SECTION_MANAGER, "onSectionRemoved", "(III)V",
			"foreshadow$shadowCacheSectionRemoved", Expectation.SOMETIMES);
	/** Shadow cache: the player changed a block. */
	public static final Hook SHADOW_CACHE_REBUILD = new Hook("shadowCache.rebuild",
			SHADOW_CACHE_SECTION_MANAGER, RENDER_SECTION_MANAGER, "scheduleRebuild", "(IIIZ)V",
			"foreshadow$shadowCacheRebuild", Expectation.SOMETIMES);
	/** Shadow cache: and that change is about to be drawn. */
	public static final Hook SHADOW_CACHE_MESH = new Hook("shadowCache.mesh",
			SHADOW_CACHE_SECTION_MANAGER, RENDER_SECTION_MANAGER, "updateWithResult",
			"(Lnet/caffeinemc/mods/sodium/client/render/viewport/Viewport;"
					+ "Lnet/caffeinemc/mods/sodium/client/render/chunk/RenderSection;"
					+ "Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildOutput;Ljava/util/List;)I",
			"foreshadow$shadowCacheMesh", Expectation.SOMETIMES);

	/** Every hook of the shadow cache module. */
	public static final List<Hook> SHADOW_CACHE = List.of(SHADOW_CACHE_BEGIN, SHADOW_CACHE_CLEAR_DEPTH,
			SHADOW_CACHE_CLEAR_COLORS, SHADOW_CACHE_MODEL_VIEW, SHADOW_CACHE_FRUSTUM, SHADOW_CACHE_OPAQUE,
			SHADOW_CACHE_OPAQUE_END, SHADOW_CACHE_DEPTH_COPY, SHADOW_CACHE_TRANSLUCENT, SHADOW_CACHE_SHADOW_RETURN,
			SHADOW_CACHE_SECTION_SEARCH, SHADOW_CACHE_SECTIONS_FOUND, SHADOW_CACHE_SECTION_REMOVED,
			SHADOW_CACHE_REBUILD, SHADOW_CACHE_MESH);

	/** Frame generation: one more compute queue. */
	public static final Hook FRAME_GEN_QUEUE = new Hook("frameGen.queue", MIXIN_PACKAGE + "FrameGenPhysicalDeviceMixin",
			VULKAN + "VulkanPhysicalDevice", "queueFamilyCreateInfoMap",
			"()Lit/unimi/dsi/fastutil/ints/Int2IntMap;",
			"foreshadow$frameGenQueue", Expectation.SOMETIMES);
	/** Frame generation: and its priority. */
	public static final Hook FRAME_GEN_PRIORITY = new Hook("frameGen.priority", MIXIN_PACKAGE + "FrameGenVulkanBackendMixin",
			VULKAN + "VulkanBackend", "createDevice",
			"(Lcom/mojang/renderpearl/backend/vulkan/init/FeatureSet;"
					+ "Lcom/mojang/renderpearl/backend/vulkan/VulkanPhysicalDevice;)Lorg/lwjgl/vulkan/VkDevice;",
			"foreshadow$frameGenPriority", Expectation.SOMETIMES);
	/** Frame generation: who has the window for the next frame. */
	public static final Hook FRAME_GEN_ACQUIRE = new Hook("frameGen.acquire", FRAME_GEN_SURFACE,
			VULKAN + "VulkanGpuSurface", "acquireNextTexture",
			"()V",
			"foreshadow$frameGenAcquire", Expectation.SOMETIMES);
	/** Frame generation: the finished frame. */
	public static final Hook FRAME_GEN_BLIT = new Hook("frameGen.blit", FRAME_GEN_SURFACE,
			VULKAN + "VulkanGpuSurface", "blitFromTexture",
			"(Lcom/mojang/renderpearl/backend/api/CommandEncoderBackend;"
					+ "Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V",
			"foreshadow$frameGenBlit", Expectation.SOMETIMES);
	/** Frame generation: and when it has been sent to the GPU. */
	public static final Hook FRAME_GEN_PRESENT = new Hook("frameGen.present", FRAME_GEN_SURFACE,
			VULKAN + "VulkanGpuSurface", "present",
			"()V",
			"foreshadow$frameGenPresent", Expectation.SOMETIMES);
	/** Frame generation: the window gets new images. */
	public static final Hook FRAME_GEN_CONFIGURE = new Hook("frameGen.configure", FRAME_GEN_SURFACE,
			VULKAN + "VulkanGpuSurface", "configure",
			"(Lcom/mojang/renderpearl/api/device/GpuSurface$Configuration;)V",
			"foreshadow$frameGenConfigure", Expectation.SOMETIMES);
	/** Frame generation: the window is closed. */
	public static final Hook FRAME_GEN_CLOSE = new Hook("frameGen.close", FRAME_GEN_SURFACE,
			VULKAN + "VulkanGpuSurface", "close",
			"()V",
			"foreshadow$frameGenClose", Expectation.SOMETIMES);
	/** Frame generation: where a frame can be cut into pieces. */
	public static final Hook FRAME_GEN_PASS_END = new Hook("frameGen.passEnd", MIXIN_PACKAGE + "FrameGenCommandEncoderMixin",
			VULKAN + "VulkanCommandEncoder", "submitRenderPass",
			"()V",
			"foreshadow$frameGenPassEnd", Expectation.SOMETIMES);
	/** Frame generation: a frame has been sent to the GPU. */
	public static final Hook FRAME_GEN_SUBMITTED = new Hook("frameGen.submitted",
			MIXIN_PACKAGE + "FrameGenCommandEncoderMixin", VULKAN + "VulkanCommandEncoder", "submit", "()V",
			"foreshadow$frameGenSubmitted", Expectation.SOMETIMES);
	/** Frame generation: with OpenGL, who has the window for the next frame. */
	public static final Hook FRAME_GEN_GL_ACQUIRE = new Hook("frameGen.glAcquire", FRAME_GEN_GL_SURFACE,
			GL_SURFACE, "acquireNextTexture",
			"()V",
			"foreshadow$frameGenGlAcquire", Expectation.SOMETIMES);
	/** Frame generation: with OpenGL, the finished frame. */
	public static final Hook FRAME_GEN_GL_BLIT = new Hook("frameGen.glBlit", FRAME_GEN_GL_SURFACE,
			GL_SURFACE, "blitFromTexture",
			"(Lcom/mojang/renderpearl/backend/api/CommandEncoderBackend;"
					+ "Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V",
			"foreshadow$frameGenGlBlit", Expectation.SOMETIMES);
	/** Frame generation: with OpenGL, and when it has been sent to the GPU. */
	public static final Hook FRAME_GEN_GL_PRESENT = new Hook("frameGen.glPresent", FRAME_GEN_GL_SURFACE,
			GL_SURFACE, "present",
			"()V",
			"foreshadow$frameGenGlPresent", Expectation.SOMETIMES);
	/** Frame generation: with OpenGL, the size of the window changes. */
	public static final Hook FRAME_GEN_GL_CONFIGURE = new Hook("frameGen.glConfigure", FRAME_GEN_GL_SURFACE,
			GL_SURFACE, "configure",
			"(Lcom/mojang/renderpearl/api/device/GpuSurface$Configuration;)V",
			"foreshadow$frameGenGlConfigure", Expectation.SOMETIMES);
	/** Frame generation: with OpenGL, the window is closed. */
	public static final Hook FRAME_GEN_GL_CLOSE = new Hook("frameGen.glClose", FRAME_GEN_GL_SURFACE,
			GL_SURFACE, "close",
			"()V",
			"foreshadow$frameGenGlClose", Expectation.SOMETIMES);
	/** Frame generation: the moment of a frame's camera. */
	public static final Hook FRAME_GEN_FRAME_START = new Hook("frameGen.frameStart",
			MIXIN_PACKAGE + "FrameGenMinecraftMixin", MINECRAFT, "runTick", "(Z)V",
			"foreshadow$frameGenFrameStart", Expectation.EVERY_FRAME);
	/** Frame generation: where a frame is seen from. */
	public static final Hook FRAME_GEN_LEVEL_BEGIN = new Hook("frameGen.levelBegin", FRAME_GEN_IRIS_PIPELINE,
			IRIS_PIPELINE, "beginLevelRendering", "()V",
			"foreshadow$frameGenLevelBegin", Expectation.EVERY_FRAME);
	/** Frame generation: the depth of the finished world. */
	public static final Hook FRAME_GEN_LEVEL_END = new Hook("frameGen.levelEnd", FRAME_GEN_IRIS_PIPELINE,
			IRIS_PIPELINE, "finalizeLevelRendering", "()V",
			"foreshadow$frameGenLevelEnd", Expectation.EVERY_FRAME);
	/** Frame generation: the picture before the GUI. */
	public static final Hook FRAME_GEN_BEFORE_GUI = new Hook("frameGen.beforeGui",
			MIXIN_PACKAGE + "FrameGenGameRendererMixin", "net.minecraft.client.renderer.GameRenderer", "render", "()V",
			"foreshadow$frameGenBeforeGui", Expectation.EVERY_FRAME);
	/** Frame generation: the GUI's draws; there may be none, as for a spectator. */
	public static final Hook FRAME_GEN_GUI_DRAWN = new Hook("frameGen.guiDrawn",
			MIXIN_PACKAGE + "FrameGenGuiRendererMixin", "net.minecraft.client.gui.render.GuiRenderer", "executeDrawRange",
			"(Ljava/util/function/Supplier;Lcom/mojang/blaze3d/pipeline/RenderTarget;"
					+ "Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;II)V",
			"foreshadow$frameGenGuiDrawn", Expectation.SOMETIMES);

	/** Every hook of the frame generation module. */
	public static final List<Hook> FRAME_GEN = List.of(FRAME_GEN_QUEUE, FRAME_GEN_PRIORITY, FRAME_GEN_ACQUIRE,
			FRAME_GEN_BLIT, FRAME_GEN_PRESENT, FRAME_GEN_CONFIGURE, FRAME_GEN_CLOSE, FRAME_GEN_PASS_END,
			FRAME_GEN_SUBMITTED,
			FRAME_GEN_GL_ACQUIRE, FRAME_GEN_GL_BLIT, FRAME_GEN_GL_PRESENT, FRAME_GEN_GL_CONFIGURE, FRAME_GEN_GL_CLOSE,
			FRAME_GEN_FRAME_START, FRAME_GEN_LEVEL_BEGIN, FRAME_GEN_LEVEL_END, FRAME_GEN_BEFORE_GUI, FRAME_GEN_GUI_DRAWN);

	public static final List<Hook> ALL = all();

	private HookCatalog() {
	}

	private static List<Hook> all() {
		List<Hook> hooks = new ArrayList<>();
		hooks.add(AUDIT_CLOCK);
		hooks.add(DEBUG_ENTRY);
		hooks.add(DEBUG_ENTRY_SHOWN);
		hooks.addAll(SHADOW_CACHE);
		hooks.addAll(FRAME_GEN);
		return List.copyOf(hooks);
	}
}
