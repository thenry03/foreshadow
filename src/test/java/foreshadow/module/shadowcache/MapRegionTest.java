package foreshadow.module.shadowcache;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

class MapRegionTest {
	private static final int RESOLUTION = 2048;
	private static final double HALF_PLANE = 192;
	private static final double UNDISTORTED = 25.6;
	private static final double FADE = 26;
	private static final double INTERVAL = 2;
	private static final double MOVED = 1;

	private final MapRegion region = MapRegion.around(RESOLUTION, HALF_PLANE, UNDISTORTED,
			MapRegion.cylinderRadius(FADE), INTERVAL, MOVED);

	/** 26 blocks are 54 % of the side: distances and texels are not proportional. */
	@Test
	void theShareOfTheSideFollowsThePacksDistortion() {
		assertEquals(0.54, MapRegion.share(HALF_PLANE, UNDISTORTED, 26), 0.005);
		assertEquals(0.5, MapRegion.share(HALF_PLANE, HALF_PLANE, 96), 1e-9, "no distortion");
		assertEquals(1, MapRegion.share(HALF_PLANE, UNDISTORTED, 192));
		assertEquals(1, MapRegion.share(HALF_PLANE, UNDISTORTED, 500));
	}

	@Test
	void theRegionIsCentredAndSmallerThanTheMap() {
		assertEquals(RESOLUTION, 2 * region.start() + region.size());
		assertEquals(0.68, (double) region.size() / RESOLUTION, 0.01);
		assertTrue(MapRegion.around(RESOLUTION, HALF_PLANE, UNDISTORTED, 1000, INTERVAL, MOVED).isWhole(RESOLUTION));
	}

	/** An entity at the edge of its fade-out, wherever the light is and however the camera moved, is inside. */
	@Test
	void everyEntityShadowIsInTheRegion() {
		Random random = new Random(7);
		for (int i = 0; i < 20_000; i++) {
			double angle = random.nextDouble() * 2 * Math.PI;
			Vector3d fromMiddle = new Vector3d(FADE * Math.cos(angle), random.nextBoolean() ? FADE : -FADE,
					FADE * Math.sin(angle));
			fromMiddle.add(offset(random, 1.5 * INTERVAL), offset(random, 1.5 * INTERVAL),
					offset(random, 1.5 * INTERVAL));
			fromMiddle.add(new Vector3d(offset(random, 1), offset(random, 1), offset(random, 1)).normalize(MOVED));
			fromMiddle.rotateX(offset(random, Math.PI)).rotateY(offset(random, Math.PI));
			double fromAxis = Math.hypot(fromMiddle.x, fromMiddle.y) / HALF_PLANE;
			double bias = 1 - UNDISTORTED / HALF_PLANE;
			double texel = (fromMiddle.x / HALF_PLANE / (fromAxis * bias + 1 - bias) + 1) / 2 * RESOLUTION;
			assertTrue(texel >= region.start() && texel <= region.start() + region.size(), "texel " + texel);
		}
	}

	private static double offset(Random random, double limit) {
		return (random.nextDouble() * 2 - 1) * limit;
	}
}
