package foreshadow.module.shadowcache;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.api.v0.IrisApi;
import net.irisshaders.iris.helpers.OptionalBoolean;
import net.irisshaders.iris.pipeline.programs.ComputeProgram;
import net.irisshaders.iris.shaderpack.properties.PackShadowDirectives;
import net.irisshaders.iris.shaderpack.properties.ShadowCullState;
import net.irisshaders.iris.shadows.ShadowRenderCallbacks;
import net.irisshaders.iris.shadows.ShadowRenderTargets;
import net.irisshaders.iris.shadows.ShadowRenderer;
import net.irisshaders.iris.uniforms.CameraUniforms;
import net.irisshaders.iris.uniforms.CapturedRenderingState;
import net.irisshaders.iris.uniforms.CelestialUniforms;
import net.minecraft.client.Minecraft;
import net.minecraft.core.SectionPos;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import foreshadow.ChatNotices;
import foreshadow.Foreshadow;
import foreshadow.audit.Hook;
import foreshadow.audit.HookCatalog;
import foreshadow.check.ShaderPackFile;
import foreshadow.check.SupportedPack;
import foreshadow.mixin.ShadowCacheRenderPassAccessor;
import foreshadow.module.Module;
import foreshadow.module.shadowcache.Decision.Mode;
import foreshadow.module.shadowcache.Decision.Reason;

/**
 * Reuses the opaque terrain of the shadow map for a few frames. Entities, block entities
 * and water are drawn in every frame, water only in the middle of the map, where entity shadows can be.
 *
 * <p>At the start of a frame {@link ReusePolicy} decides. In a fresh frame Iris draws the map as always, but culled
 * with a wider frustum, and the map is saved after the opaque terrain. In a reuse frame the map is not cleared, Iris's
 * search for sections and its opaque draws are skipped, the saved terrain is put back, and the shadow matrix is the
 * saved map's, moved by what the camera moved: the map lies fixed in the world, so its shadows stay where they are.
 * Sodium's own terrain setup runs in every frame, because it also advances its buffers and builds chunks that only the
 * shadow pass sees.
 *
 * <p>It works only with the packs it was made for: what may be reused depends on what its shadow programs do. Other
 * versions of them have to pass {@link ShadowPrograms}. With any other pack, dimension or shadow setting Iris draws
 * every map as always. Render thread.
 */
public final class ShadowCacheModule extends Module {
	public static final String ID = "shadowCache";

	private static final Logger LOGGER = LoggerFactory.getLogger(Foreshadow.MOD_ID);
	private static final String NAME = "Shadow cache";
	private static final Decision OFF = new Decision(Mode.STOCK, Reason.UNSUPPORTED);
	private static final String OPENGL = "OpenGL";
	private static final String VULKAN = "Vulkan";
	/** Mods that draw into the shadow map in their own way, which nobody has tried with the cache. */
	private static final List<String> UNTRIED_MODS = List.of("colorwheel", "distanthorizons", "voxy");
	/**
	 * A map is reused in at most 2 frames, while the camera turned less than 6 degrees and moved less than 1 block, and
	 * the light turned less than 0.02 degrees.
	 */
	private static final ReusePolicy.Limits LIMITS = new ReusePolicy.Limits(2, 6, 1, 0.02);
	/** The pack draws the shadows of entities up to this distance; around the camera its map is not distorted. */
	private static final double ENTITY_RANGE_BLOCKS = 26;
	private static final double UNDISTORTED_BLOCKS = 25.6;
	private static final int MAX_EDITS = 1024;
	/** Iris rounds its shadow distance down to whole chunks, and the camera moves while a map is reused. */
	private static final int REACH_MARGIN_CHUNKS = 2;

	/** After the constants: it uses them. */
	public static final ShadowCacheModule INSTANCE = new ShadowCacheModule();

	private MapCopy savedMap = new SavedMap();
	/** With Vulkan nothing can be copied while Iris draws the terrain, only when that render pass is closed. */
	private boolean copiesAfterPass;
	/** Sections with a change of the player whose mesh has not arrived. */
	private final LongSet editedSections = new LongOpenHashSet();
	private final long[] modeCounts = new long[Mode.values().length];
	private final long[] reasonCounts = new long[Reason.values().length];

	private final CacheMessages messages = new CacheMessages(NAME, ChatNotices.INSTANCE::tell, ChatNotices.INSTANCE::warn,
			this::log);

	private ReusePolicy policy = new ReusePolicy(LIMITS);
	private Decision decision = OFF;
	private Object checkedPipeline;
	/** Why this shader pipeline is never reused, or null. */
	private String pipelineProblem;
	/** The shader pack of this pipeline, or null if the cache does not know it. */
	private SupportedPack pack;
	/** What the player should know about an untested version of the pack, or null. */
	private String packWarning;
	private boolean wideFrustumUsed;
	private boolean copied;
	private Object savedManager;
	private Matrix4f savedMatrix;
	private Matrix4f reuseMatrix;
	private MapRegion region;

	private ShadowCacheModule() {
		super(ID, NAME, HookCatalog.SHADOW_CACHE);
	}

	// Handlers, called by the mixins only while active (render thread)

	/**
	 * {@code IrisRenderingPipeline.beginLevelRendering} HEAD: decides what this frame's shadow pass does.
	 *
	 * @param targets the shadow map, or null if the pack has none in this dimension.
	 */
	public void onBeginLevel(Object pipeline, ShadowRenderTargets targets, PackShadowDirectives directives,
			ComputeProgram[] computes) {
		HookCatalog.SHADOW_CACHE_BEGIN.hit();
		wideFrustumUsed = false;
		copied = false;
		runs(() -> decide(pipeline, targets, directives, computes));
	}

	private void decide(Object pipeline, ShadowRenderTargets targets, PackShadowDirectives directives,
			ComputeProgram[] computes) {
		ShadowView view = view(pipeline, directives.getIntervalSize());
		decision = policy.decide(view, blocked(pipeline, targets, directives, computes));
		if (reusing()) {
			// every point keeps its place in the map: only its position relative to the camera changed
			reuseMatrix = savedMatrix.translate(new Vector3f(view.movedFrom(policy.saved())), new Matrix4f());
		}
		modeCounts[decision.mode().ordinal()]++;
		reasonCounts[decision.reason().ordinal()]++;
	}

	/** Whether to leave the map's depth as it is. */
	public boolean keepDepth() {
		HookCatalog.SHADOW_CACHE_CLEAR_DEPTH.hit();
		return reusing();
	}

	/** Whether to leave the map's colours as they are. */
	public boolean keepColors() {
		HookCatalog.SHADOW_CACHE_CLEAR_COLORS.hit();
		return reusing();
	}

	/**
	 * {@code ShadowRenderer.createShadowModelView} HEAD, called by the shadow pass and by the pack's uniforms.
	 *
	 * @return the saved map's matrix for this frame's camera, or null for Iris's own.
	 */
	public PoseStack savedModelView() {
		HookCatalog.SHADOW_CACHE_MODEL_VIEW.hit();
		return reusing() ? guarded(() -> stackOf(reuseMatrix), null) : null;
	}

	/** A stack with this matrix, which only turns and moves, and the normals turned with it, as in Iris's own. */
	static PoseStack stackOf(Matrix4fc matrix) {
		PoseStack stack = new PoseStack();
		stack.last().pose().set(matrix);
		stack.last().normal().set(matrix);
		return stack;
	}

	/**
	 * The player's projection times view inside {@code createShadowFrustum}: the wide one for the terrain of a map that
	 * will be saved. The second call of a frame is for the entities.
	 */
	public Matrix4f onFrustum(Matrix4fc projection, Matrix4fc view, Matrix4f result) {
		HookCatalog.SHADOW_CACHE_FRUSTUM.hit();
		if (decision.mode() != Mode.FRESH || wideFrustumUsed) {
			return projection.mul(view, result);
		}
		wideFrustumUsed = true;
		return runs(() -> policy.wideFrustum().matrix(result)) ? result
				: projection.mul(view, result);
	}

	/**
	 * {@code RenderSectionManager.renderOutOfGraph} HEAD.
	 *
	 * @return whether the shadow pass keeps the sections it found for the saved map.
	 */
	public boolean keepSections(Object manager) {
		HookCatalog.SHADOW_CACHE_SECTION_SEARCH.hit();
		return guarded(() -> ShadowRenderer.ACTIVE && reusing() && policy.usable() && manager == savedManager, false);
	}

	/**
	 * {@code RenderSectionManager.renderOutOfGraph} end.
	 *
	 * @return whether these are the sections of a map that will be saved.
	 */
	public boolean onSectionsFound(Object manager) {
		HookCatalog.SHADOW_CACHE_SECTIONS_FOUND.hit();
		if (!ShadowRenderer.ACTIVE || decision.mode() != Mode.FRESH) {
			return false;
		}
		savedManager = manager;
		return true;
	}

	/**
	 * The opaque terrain of the shadow pass.
	 */
	public void onOpaque(ShadowRenderTargets targets, Runnable draw) {
		HookCatalog.SHADOW_CACHE_OPAQUE.hit();
		if (copiesAfterPass) {
			if (!reusing()) {
				draw.run();
			}
			return;
		}
		if (reusing() && attempt(savedMap::restore)) {
			return;
		}
		draw.run();
		save(targets);
	}

	/**
	 * The render pass of the opaque terrain is closed. If putting the map back fails, this one frame lacks the shadows of
	 * the terrain.
	 */
	public void onOpaqueEnd(ShadowRenderTargets targets) {
		HookCatalog.SHADOW_CACHE_OPAQUE_END.hit();
		if (!copiesAfterPass) {
			return;
		}
		if (reusing()) {
			attempt(savedMap::restore);
		} else {
			save(targets);
		}
	}

	/**
	 * Iris copies the map's depth, opaque terrain and entities, before the water is drawn. Outside the region a reused
	 * map still has the old water in its depth, and the old copy without it is right.
	 */
	public void onDepthCopy(ShadowRenderTargets targets) {
		HookCatalog.SHADOW_CACHE_DEPTH_COPY.hit();
		if (reusing() && !region.isWhole(targets.getResolution())
				&& runs(() -> savedMap.copyDepth(targets))) {
			return;
		}
		targets.copyPreTranslucentDepth();
	}

	/**
	 * The water of the shadow pass: only the region was put back without it.
	 */
	public void onTranslucent(ShadowRenderTargets targets, RenderPass pass, Runnable draw) {
		HookCatalog.SHADOW_CACHE_TRANSLUCENT.hit();
		int resolution = targets.getResolution();
		boolean limited = reusing() && !region.isWhole(resolution)
				&& runs(() -> ((ShadowCacheRenderPassAccessor) pass).foreshadow$backend().enableScissor(region.start(),
						region.start(), region.size(), region.size()));
		draw.run();
		if (limited) {
			runs(() -> {
				pass.disableScissor();
				if (!copiesAfterPass) {
					// with OpenGL that only counts for a next draw of this pass, and there is none
					GL11C.glScissor(0, 0, resolution, resolution);
				}
			});
		}
	}

	/**
	 * {@code ShadowRenderer.renderShadowPass} RETURN.
	 */
	public void onShadowReturn() {
		HookCatalog.SHADOW_CACHE_SHADOW_RETURN.hit();
		if (copied) {
			copied = false;
			runs(() -> {
				savedMatrix = new Matrix4f(ShadowRenderer.MODELVIEW);
				policy.mapSaved();
			});
		}
	}

	/**
	 * A chunk section left the terrain. The lists of the saved map may hold it.
	 */
	public void onSectionRemoved(int x, int z) {
		HookCatalog.SHADOW_CACHE_SECTION_REMOVED.hit();
		double reach = SectionPos.sectionToBlockCoord(ShadowRenderer.renderDistance + REACH_MARGIN_CHUNKS);
		runs(() -> policy.sectionRemoved(x, z, reach));
	}

	/**
	 * A section will be built again. Only the player's own changes matter: their shadow has to follow at once, the
	 * others may wait for the next fresh map.
	 */
	public void onRebuildScheduled(int x, int y, int z, boolean playerChanged) {
		HookCatalog.SHADOW_CACHE_REBUILD.hit();
		if (!playerChanged) {
			return;
		}
		// shortcut: above the limit the waiting edits only show with the next fresh map, raise it if edits lag
		runs(() -> {
			if (editedSections.size() >= MAX_EDITS) {
				editedSections.clear();
			}
			editedSections.add(SectionPos.asLong(x, y, z));
		});
	}

	/**
	 * The new mesh of a section goes into the terrain of this frame.
	 */
	public void onMeshArrived(RenderSection section) {
		HookCatalog.SHADOW_CACHE_MESH.hit();
		if (editedSections.isEmpty()) {
			return;
		}
		runs(() -> {
			if (editedSections.remove(SectionPos.asLong(section.getChunkX(), section.getChunkY(),
					section.getChunkZ()))) {
				policy.invalidate(Reason.PLAYER_EDIT);
			}
		});
	}

	// State

	/**
	 * Switches the cache off for the session if the graphics backend or another mod rules it out. Once, at the start of
	 * the client. Render thread.
	 */
	public void checkEnvironment() {
		String problem = guarded(this::environmentProblem, null);
		if (problem != null) {
			stopForGood(problem);
		}
	}

	static String backendProblem(String backend) {
		return backend.equals(OPENGL) || backend.equals(VULKAN) ? null
				: "It works only with OpenGL and Vulkan, and the game uses " + backend + ".";
	}

	private String environmentProblem() {
		GpuDevice device = RenderSystem.tryGetDevice();
		String backend = device == null ? "an unknown backend" : device.getDeviceInfo().backendName();
		String backendProblem = backendProblem(backend);
		if (backendProblem != null) {
			return backendProblem;
		}
		if (backend.equals(VULKAN)) {
			savedMap = new SavedGpuMap(device);
			copiesAfterPass = true;
		} else {
			String missing = SavedMap.missingFunction(GL.getCapabilities());
			if (missing != null) {
				return "It can't copy the shadow map: " + missing + ".";
			}
		}
		for (String mod : UNTRIED_MODS) {
			if (FabricLoader.getInstance().isModLoaded(mod)) {
				return "It hasn't been tried together with the mod " + mod + ".";
			}
		}
		return null;
	}

	@Override
	public void onSwitched(boolean on) {
		messages.onSwitched(on, failureReason());
		if (!IrisApi.getInstance().isShaderPackInUse()) {
			// the player may choose a pack before the chat is seen
			ChatNotices.INSTANCE.tellWhenShown(() -> messages.waiting(IrisApi.getInstance().isShaderPackInUse()));
		}
	}

	/** One line for the player: whether the cache works now, and if not, why. */
	public String status() {
		if (!enabled()) {
			return NAME + ": off";
		}
		if (failureReason() != null) {
			return NAME + ": off. " + failureReason();
		}
		if (!IrisApi.getInstance().isShaderPackInUse()) {
			return NAME + ": waiting for a shader pack";
		}
		if (messages.problem() != null) {
			return NAME + ": off. " + messages.problem();
		}
		long frames = Arrays.stream(modeCounts).sum();
		return frames == 0 ? NAME + ": on" : String.format(Locale.ROOT, "%s: on, %d %% of the shadow maps reused", NAME,
				100 * modeCounts[Mode.REUSE.ordinal()] / frames);
	}

	/** Lines for a bug report. */
	public List<String> details() {
		List<String> lines = new ArrayList<>();
		lines.add(String.format(Locale.ROOT, "Frames: %d reused, %d fresh, %d normal; %s",
				modeCounts[Mode.REUSE.ordinal()], modeCounts[Mode.FRESH.ordinal()], modeCounts[Mode.STOCK.ordinal()],
				savedMap.describe()));
		StringBuilder reasons = new StringBuilder();
		for (Reason reason : Reason.values()) {
			if (reasonCounts[reason.ordinal()] > 0) {
				reasons.append(' ').append(reason).append(' ').append(reasonCounts[reason.ordinal()]);
			}
		}
		if (!reasons.isEmpty()) {
			lines.add("Reasons:" + reasons);
		}
		if (packWarning != null) {
			lines.add(packWarning);
		}
		return lines;
	}

	@Override
	protected boolean expectsHookNow(Hook hook) {
		return IrisApi.getInstance().isShaderPackInUse();
	}

	@Override
	protected void onActiveChanged(boolean nowActive) {
		reset();
	}

	/**
	 * Lets go of the world, the shader pipeline and the saved map. All is read again when the module next runs.
	 */
	public void reset() {
		policy = new ReusePolicy(LIMITS);
		decision = OFF;
		checkedPipeline = null;
		pipelineProblem = null;
		pack = null;
		packWarning = null;
		messages.forgetProblem();
		savedManager = null;
		editedSections.clear();
		if (RenderSystem.isOnRenderThread()) {
			savedMap.free();
		}
	}

	private void save(ShadowRenderTargets targets) {
		// without the wide frustum a caster could be missing in the next frame
		if (decision.mode() == Mode.FRESH && wideFrustumUsed) {
			copied = attempt(() -> savedMap.save(targets, region));
		}
	}

	private boolean reusing() {
		return decision.mode() == Mode.REUSE;
	}

	private static ShadowView view(Object pipeline, float gridInterval) {
		CapturedRenderingState state = CapturedRenderingState.INSTANCE;
		Minecraft minecraft = Minecraft.getInstance();
		RenderTarget target = minecraft.gameRenderer.mainRenderTarget();
		// the angle between two light positions does not depend on the pack's sun path, so 0 will do
		return new ShadowView(state.getGbufferProjection(), state.getGbufferModelView(),
				CameraUniforms.getUnshiftedCameraPosition(), gridInterval,
				new CelestialUniforms(0).getShadowLightPositionInWorldSpace(), minecraft.level, pipeline, target.width,
				target.height);
	}

	/** Why this frame is stock whatever the camera does, or null. */
	private Reason blocked(Object pipeline, ShadowRenderTargets targets, PackShadowDirectives directives,
			ComputeProgram[] computes) {
		if (pipeline != checkedPipeline) {
			checkedPipeline = pipeline;
			// the ids of the old pipeline's textures may be given to new ones
			savedMap.free();
			pipelineProblem = pipelineProblem(targets, directives, computes);
			region = region(directives);
		}
		messages.onFrame(CacheMessages.reason(pipelineProblem, problemNow()));
		if (messages.problem() != null) {
			return Reason.UNSUPPORTED;
		}
		messages.warnOnce(packWarning);
		return targets.isFullClearRequired() ? Reason.FULL_CLEAR : null;
	}

	/** What the player is not told in chat. */
	private void log(String problem) {
		LOGGER.info(Foreshadow.LOG_PREFIX + "{}: {}", NAME, problem == null ? "on, " + region : problem);
	}

	/** What can change without a new shader pipeline: some shader options, and mods that draw shadows through Iris. */
	private String problemNow() {
		if (!ShadowRenderCallbacks.isEmpty()) {
			return "Another mod draws its own shadows through Iris.";
		}
		// an unknown pack is a problem of the pipeline already
		return pack == null ? null : Iris.getCurrentPack()
				.map(current -> pack.options().problem(current.getShaderPackOptions().getOptionValues())).orElse(null);
	}

	/**
	 * The part of the map that changes in every frame; all of it if the pack draws entities farther out, or if it is not
	 * known how the pack distorts its map.
	 */
	private MapRegion region(PackShadowDirectives directives) {
		int resolution = directives.getResolution();
		double halfPlane = directives.getDistance();
		float entityShare = directives.getEntityShadowDistanceMul();
		if (packWarning != null || entityShare < 0 || !(halfPlane * entityShare <= ENTITY_RANGE_BLOCKS)) {
			return MapRegion.whole(resolution);
		}
		return MapRegion.around(resolution, halfPlane, UNDISTORTED_BLOCKS,
				MapRegion.cylinderRadius(ENTITY_RANGE_BLOCKS), directives.getIntervalSize(), LIMITS.pullBackBlocks());
	}

	private String pipelineProblem(ShadowRenderTargets targets, PackShadowDirectives directives,
			ComputeProgram[] computes) {
		pack = null;
		packWarning = null;
		if (targets == null || directives.isShadowEnabled() == OptionalBoolean.FALSE) {
			return CacheMessages.NO_SHADOW_MAP;
		}
		ShaderPackFile file = ShaderPackFile.read(Iris.getShaderpacksDirectory(), Iris.getCurrentPackName());
		if (file.problem() != null) {
			return file.problem();
		}
		pack = file.pack();
		packWarning = file.warning();
		if (directives.getCullingState() != ShadowCullState.DEFAULT) {
			return CacheMessages.OTHER_CULLING;
		}
		for (ComputeProgram compute : computes) {
			if (compute != null) {
				return CacheMessages.SHADOW_COMPUTE;
			}
		}
		return packWarning == null ? null : Iris.getCurrentPack()
				.map(current -> ShadowPrograms.problem(current.getProgramSet(Iris.getCurrentDimension()))).orElse(null);
	}

	/** Runs a step that returns its problem or null; switches the module off if there is one. */
	private boolean attempt(Supplier<String> step) {
		return guarded(() -> {
			String problem = step.get();
			if (problem != null) {
				stopForGood("It stopped at an OpenGL problem: " + problem + ".");
			}
			return problem == null;
		}, false);
	}

	/** Runs a step; returns false, with the module off, if it failed. */
	private boolean runs(Runnable step) {
		return guarded(() -> {
			step.run();
			return true;
		}, false);
	}

	/** An exception switches the module off, and the caller goes on with the stock value. */
	private <T> T guarded(Supplier<T> step, T stock) {
		try {
			return step.get();
		} catch (RuntimeException | LinkageError problem) {
			LOGGER.error(Foreshadow.LOG_PREFIX + "shadow cache failed", problem);
			stopForGood("It failed (" + problem.getClass().getSimpleName() + "). The log has the details.");
			return stock;
		}
	}

	private void stopForGood(String problem) {
		ChatNotices.INSTANCE.warn(NAME + " is off until you restart the game. " + problem);
		failSelf(problem, true);
	}
}
