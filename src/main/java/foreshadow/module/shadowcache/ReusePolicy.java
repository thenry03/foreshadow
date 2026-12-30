package foreshadow.module.shadowcache;

import foreshadow.module.shadowcache.Decision.Mode;
import foreshadow.module.shadowcache.Decision.Reason;

/**
 * Decides per frame whether the terrain of the shadow map is drawn again or reused, and remembers what the saved map
 * was drawn for. No OpenGL or Minecraft types: plain logic. Render thread.
 *
 * <p>A map that cannot be reused is drawn wide only if the wide frustum of the frame before would have held this view:
 * otherwise the camera turns too fast for the cache, the next frame could not reuse it either, and the wide frustum
 * would only cost time.
 */
final class ReusePolicy {
	private static final int SECTION_BLOCKS = 16;

	private final Limits limits;

	private ShadowView saved;
	private WideFrustum savedFrustum;
	private int age;
	private Reason lostBecause = Reason.NOTHING_SAVED;
	private ShadowView latest;
	private WideFrustum latestFrustum;

	/**
	 * @param maxAge frames a map may be reused.
	 * @param extraDegrees how much wider the frustum of a saved map is, on every side.
	 * @param pullBackBlocks how far the camera may move in any direction.
	 * @param maxLightDegrees how far the light may move.
	 */
	record Limits(int maxAge, double extraDegrees, double pullBackBlocks, double maxLightDegrees) {
		Limits {
			if (maxAge < 1) {
				throw new IllegalArgumentException("maxAge must be a whole number of at least 1");
			}
			if (!(extraDegrees > 0 && extraDegrees < 45)) {
				throw new IllegalArgumentException("extraDegrees must be a number between 0 and 45");
			}
			if (!(pullBackBlocks > 0 && pullBackBlocks < 16)) {
				throw new IllegalArgumentException("pullBackBlocks must be a number between 0 and 16");
			}
			if (!(maxLightDegrees >= 0)) {
				throw new IllegalArgumentException("maxLightDegrees must be a number of at least 0");
			}
		}
	}

	ReusePolicy(Limits limits) {
		this.limits = limits;
	}

	/**
	 * The decision for a new frame. After {@link Mode#FRESH} the map counts as saved only from {@link #mapSaved()} on.
	 *
	 * @param blocked why this frame must be stock whatever the view is, or null.
	 */
	Decision decide(ShadowView view, Reason blocked) {
		if (blocked != null) {
			forget(Reason.NOTHING_SAVED);
			latest = null;
			return new Decision(Mode.STOCK, blocked);
		}
		Reason problem = problem(view);
		boolean slowEnough = latest != null && sameScene(view, latest) && covers(latestFrustum, latest, view);
		latest = view;
		latestFrustum = WideFrustum.of(view.projection(), view.view(), limits.extraDegrees(), limits.pullBackBlocks());
		if (problem == null) {
			age++;
			return new Decision(Mode.REUSE, Reason.REUSED);
		}
		forget(Reason.NOTHING_SAVED);
		return new Decision(slowEnough ? Mode.FRESH : Mode.STOCK, problem);
	}

	/**
	 * The map of the frame of the last decision is drawn with {@link #wideFrustum()} and saved.
	 */
	void mapSaved() {
		saved = latest;
		savedFrustum = latestFrustum;
		age = 0;
	}

	/**
	 * The saved map may not be used again. The first reason counts until the next decision.
	 */
	void invalidate(Reason reason) {
		if (saved != null) {
			forget(reason);
		}
	}

	/**
	 * A chunk section left the terrain. The saved map can hold it only if it is near enough to the map's camera; its
	 * height does not count, because Iris has no limit on it when the render distance is short.
	 *
	 * @param x the section's position, in sections.
	 * @param z the section's position, in sections.
	 * @param reach how far away on each axis a section can cast a shadow, in blocks.
	 */
	void sectionRemoved(int x, int z, double reach) {
		if (saved != null && within(x, saved.camera().x(), reach) && within(z, saved.camera().z(), reach)) {
			forget(Reason.SECTION_REMOVED);
		}
	}

	/** Whether there is a map that no event has made useless. */
	boolean usable() {
		return saved != null;
	}

	/** The view the saved map was drawn for. */
	ShadowView saved() {
		return saved;
	}

	/** The wide frustum of the frame of the last decision. */
	WideFrustum wideFrustum() {
		return latestFrustum;
	}

	private Reason problem(ShadowView view) {
		if (saved == null) {
			return lostBecause;
		}
		if (view.world() != saved.world() || view.pipeline() != saved.pipeline()) {
			return Reason.WORLD_CHANGED;
		}
		if (view.width() != saved.width() || view.height() != saved.height()) {
			return Reason.WINDOW_RESIZED;
		}
		// these two are written so that a NaN never passes
		if (!(view.lightDegreesFrom(saved) <= limits.maxLightDegrees())) {
			return Reason.LIGHT_MOVED;
		}
		if (!(view.movedFrom(saved).length() <= limits.pullBackBlocks())) {
			return Reason.MOVED_FAR;
		}
		if (!covers(savedFrustum, saved, view)) {
			return Reason.VIEW_LEFT;
		}
		if (!view.sameGridCell(saved)) {
			return Reason.GRID_LINE;
		}
		return age >= limits.maxAge() ? Reason.TOO_OLD : null;
	}

	private static boolean within(int section, double camera, double reach) {
		return Math.abs((section + 0.5) * SECTION_BLOCKS - camera) <= reach + SECTION_BLOCKS / 2.0;
	}

	private void forget(Reason reason) {
		saved = null;
		savedFrustum = null;
		lostBecause = reason;
	}

	private static boolean sameScene(ShadowView view, ShadowView other) {
		return view.world() == other.world() && view.pipeline() == other.pipeline();
	}

	private static boolean covers(WideFrustum frustum, ShadowView drawn, ShadowView view) {
		return frustum.contains(view.projection(), view.view(), view.movedFrom(drawn));
	}
}
