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
	private static final String IRIS_PIPELINE = "net.irisshaders.iris.pipeline.IrisRenderingPipeline";
	private static final String SHADOW_RENDERER = "net.irisshaders.iris.shadows.ShadowRenderer";
	private static final String RENDER_SECTION_MANAGER =
			"net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager";
	private static final String SHADOW_CACHE_IRIS_PIPELINE = MIXIN_PACKAGE + "ShadowCacheIrisPipelineMixin";
	private static final String SHADOW_CACHE_SHADOW_RENDERER = MIXIN_PACKAGE + "ShadowCacheShadowRendererMixin";
	private static final String SHADOW_CACHE_SECTION_MANAGER = MIXIN_PACKAGE + "ShadowCacheSectionManagerMixin";
	private static final String SHADOW_PASS_DESCRIPTOR = "(Lnet/irisshaders/iris/mixin/LevelRendererAccessor;"
			+ "Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/state/level/CameraRenderState;Z)V";

	/** Per-frame clock of the hook audit itself: {@code Minecraft.runTick} runs once per frame. */
	public static final Hook AUDIT_CLOCK = new Hook("core.auditClock", MIXIN_PACKAGE + "AuditClockMixin", MINECRAFT,
			"runTick", "(Z)V", "foreshadow$auditClock", Expectation.EVERY_FRAME);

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

	public static final List<Hook> ALL = all();

	private HookCatalog() {
	}

	private static List<Hook> all() {
		List<Hook> hooks = new ArrayList<>();
		hooks.add(AUDIT_CLOCK);
		hooks.addAll(SHADOW_CACHE);
		return List.copyOf(hooks);
	}
}
