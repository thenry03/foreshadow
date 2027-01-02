package foreshadow.module.shadowcache;

import net.irisshaders.iris.shadows.ShadowRenderTargets;

/** A copy of a region of the shadow map, with only the opaque terrain in it. Render thread. */
interface MapCopy {
	/**
	 * Saves what is in the shadow map now. Allocates on first use and when the pack's targets change.
	 *
	 * @return null, or why the map cannot be saved.
	 */
	String save(ShadowRenderTargets targets, MapRegion wanted);

	/**
	 * Puts the saved terrain back into the shadow map.
	 *
	 * @return null, or what went wrong.
	 */
	String restore();

	/** Copies the depth of the region to the depth without water, as Iris does with the whole map. */
	void copyDepth(ShadowRenderTargets targets);

	void free();

	String describe();
}
