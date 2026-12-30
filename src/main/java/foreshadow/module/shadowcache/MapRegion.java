package foreshadow.module.shadowcache;

/**
 * The square of the shadow map, centred on the camera, that is saved and put back: all of it, or only the part an
 * entity shadow can touch. What lies outside that part keeps the terrain, the water and the animated blocks (a chest
 * lid, a moving piston) of the frame it was drawn in.
 *
 * @param start the first texel, the same in x and y.
 * @param size the side in texels.
 */
record MapRegion(int start, int size) {
	/** Iris moves the map in steps of its interval. The camera is up to 1.5 steps from the middle on each axis. */
	private static final double SNAP_STEPS = 1.5 * Math.sqrt(3);
	/** Texels around the part, for rounding. */
	private static final int MARGIN = 2;

	static MapRegion whole(int resolution) {
		return new MapRegion(0, resolution);
	}

	/**
	 * The part within a radius around the camera. The pack squeezes the outer map with {@code d = r * b + 1 - b}, where
	 * {@code b = 1 - undistortedBlocks / halfPlane}: a point at {@code r} of the half side is drawn at {@code r / d},
	 * so distances and texels are not proportional.
	 *
	 * @param resolution the side of the shadow map in texels.
	 * @param halfPlane half the side of the map in blocks, Iris's shadow distance.
	 * @param undistortedBlocks the pack's constant.
	 * @param radiusBlocks how far from the camera an entity shadow can be.
	 * @param intervalBlocks Iris's shadow interval size.
	 * @param movedBlocks how far the camera may move while the map is reused.
	 */
	static MapRegion around(int resolution, double halfPlane, double undistortedBlocks, double radiusBlocks,
			double intervalBlocks, double movedBlocks) {
		double share = share(halfPlane, undistortedBlocks,
				radiusBlocks + SNAP_STEPS * Math.abs(intervalBlocks) + movedBlocks);
		int half = (int) Math.ceil(share * resolution / 2) + MARGIN;
		int start = resolution / 2 - half;
		return start <= 0 ? whole(resolution) : new MapRegion(start, 2 * half);
	}

	/**
	 * The share of the map's side within a radius, 1 being all of it.
	 */
	static double share(double halfPlane, double undistortedBlocks, double radiusBlocks) {
		double radius = radiusBlocks / halfPlane;
		if (!(radius < 1)) {
			return 1;
		}
		double bias = 1 - undistortedBlocks / halfPlane;
		return radius / (radius * bias + 1 - bias);
	}

	/**
	 * How far an entity shadow can be, for a pack that fades them out in a cylinder: the horizontal distance and the
	 * height are each at most {@code fadeBlocks}.
	 */
	static double cylinderRadius(double fadeBlocks) {
		return fadeBlocks * Math.sqrt(2);
	}

	boolean isWhole(int resolution) {
		return size == resolution;
	}
}
