package foreshadow.module.shadowcache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector4f;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import foreshadow.module.shadowcache.Decision.Mode;
import foreshadow.module.shadowcache.Decision.Reason;

class ReusePolicyTest {
	private static final int MAX_AGE = 2;
	/** Vertical degrees in the captures: the 105 of the options, times 1.1 while flying. */
	private static final double FLYING_FOV = 115.5;

	private final ReusePolicy policy = new ReusePolicy(new ReusePolicy.Limits(MAX_AGE, 6, 1, 0.02));
	private Object world = "overworld";
	private Object pipeline = "pipeline";
	private int width = 1920;
	/** The steps of Iris's shadow grid. */
	private float interval = 2;
	private double x;
	private double y = 81;
	private double z = -301;
	private float yaw;
	private double sunDegrees = 45;

	/** The first frame only shows how fast the camera turns, the second one is drawn wide and saved. */
	@BeforeEach
	void saveAMap() {
		assertEquals(new Decision(Mode.STOCK, Reason.NOTHING_SAVED), frame());
		assertEquals(new Decision(Mode.FRESH, Reason.NOTHING_SAVED), frame());
	}

	@Test
	void standingReusesAMapUntilItIsTooOld() {
		for (int i = 0; i < 3; i++) {
			assertReused();
			assertReused();
			assertEquals(new Decision(Mode.FRESH, Reason.TOO_OLD), frame());
		}
	}

	@Test
	void aSlowTurnReusesEveryMap() {
		for (int i = 0; i < 6; i++) {
			yaw += 1.8f;
			Decision decision = frame();
			assertEquals(i % 3 == 2 ? Reason.TOO_OLD : Reason.REUSED, decision.reason());
		}
	}

	@Test
	void aFastTurnIsStockUntilItEnds() {
		for (int i = 0; i < 4; i++) {
			yaw += 20;
			assertEquals(Mode.STOCK, frame().mode());
		}
		assertEquals(Mode.FRESH, frame().mode());
		assertReused();
	}

	@Test
	void aTurnOutOfTheSavedFrustumDrawsANewMapAtOnce() {
		yaw += 5;
		assertReused();
		yaw += 5;
		assertEquals(new Decision(Mode.FRESH, Reason.VIEW_LEFT), frame());
	}

	@Test
	void strafingAndFallingReuseWithinTheAllowedMove() {
		x += 0.4;
		assertReused();
		y -= 0.8;
		assertReused();
	}

	@Test
	void aLongerMoveDrawsANewMap() {
		x += 0.7;
		assertReused();
		x += 0.7;
		assertEquals(new Decision(Mode.FRESH, Reason.MOVED_FAR), frame());
	}

	/** Iris rounds towards 0, so at -300 the step comes on the way to 0, just after the line. */
	@Test
	void aLineOfTheShadowGridDrawsANewMapOnEveryAxis() {
		x = 1.9;
		saveNewMap();
		x = 2;
		assertEquals(new Decision(Mode.FRESH, Reason.GRID_LINE), frame());
		x = 2.5;
		assertReused();

		y = 80.1;
		saveNewMap();
		y = 80;
		assertReused();
		y = 79.9;
		assertEquals(new Decision(Mode.FRESH, Reason.GRID_LINE), frame());

		z = -300.1;
		saveNewMap();
		z = -300;
		assertReused();
		z = -299.9;
		assertEquals(new Decision(Mode.FRESH, Reason.GRID_LINE), frame());
	}

	@Test
	void noLineOfTheShadowGridLiesAtZeroOrBetweenTheLines() {
		x = -0.4;
		z = -301.4;
		saveNewMap();
		x = 0.4;
		z = -300.9;
		assertReused();
	}

	@Test
	void theLinesOfTheShadowGridFollowThePacksInterval() {
		interval = 3;
		x = 2.9;
		saveNewMap();
		x = 3.1;
		assertEquals(new Decision(Mode.FRESH, Reason.GRID_LINE), frame());
		x = 3.9;
		assertReused();
		x = 4.05;
		assertReused();
	}

	@Test
	void anIntervalOfZeroHasNoLines() {
		interval = 0;
		x = 1.9;
		saveNewMap();
		x = 2.1;
		assertReused();
	}

	@Test
	void aTeleportIsStock() {
		y += 100;
		assertEquals(new Decision(Mode.STOCK, Reason.MOVED_FAR), frame());
	}

	@Test
	void aSunStepDrawsANewMap() {
		sunDegrees += 0.003;
		assertReused();
		sunDegrees += 0.02;
		assertEquals(new Decision(Mode.FRESH, Reason.LIGHT_MOVED), frame());
	}

	@Test
	void theChangeFromSunToMoonDrawsANewMap() {
		sunDegrees += 180;
		assertEquals(Reason.LIGHT_MOVED, frame().reason());
	}

	@Test
	void anUnloadedSectionOrAnEditDrawsANewMap() {
		policy.invalidate(Reason.SECTION_REMOVED);
		assertFalse(policy.usable());
		assertEquals(new Decision(Mode.FRESH, Reason.SECTION_REMOVED), frame());

		policy.invalidate(Reason.PLAYER_EDIT);
		policy.invalidate(Reason.SECTION_REMOVED);
		assertEquals(new Decision(Mode.FRESH, Reason.PLAYER_EDIT), frame());
		assertReused();
	}

	@Test
	void anUnloadedSectionOutOfReachKeepsTheMap() {
		// the camera is at x 0, z -301
		policy.sectionRemoved(15, -19, 224);
		policy.sectionRemoved(0, 0, 224);
		assertReused();
		// its nearest edge is exactly 224 blocks away
		policy.sectionRemoved(14, -19, 224);
		assertEquals(new Decision(Mode.FRESH, Reason.SECTION_REMOVED), frame());
	}

	/** Without a copy there is nothing to reuse, however often a frame was meant to be saved. */
	@Test
	void aFreshFrameThatWasNotSavedIsNotReused() {
		policy.invalidate(Reason.SECTION_REMOVED);
		assertEquals(Mode.FRESH, policy.decide(view(), null).mode());
		assertEquals(new Decision(Mode.FRESH, Reason.NOTHING_SAVED), policy.decide(view(), null));
	}

	@Test
	void anotherDimensionOrPipelineStartsAgain() {
		world = "nether";
		assertEquals(new Decision(Mode.STOCK, Reason.WORLD_CHANGED), frame());
		assertEquals(Mode.FRESH, frame().mode());

		pipeline = "reloaded pipeline";
		assertEquals(new Decision(Mode.STOCK, Reason.WORLD_CHANGED), frame());
		assertEquals(Mode.FRESH, frame().mode());
		assertReused();
	}

	@Test
	void aResizeDrawsANewMap() {
		width = 1280;
		assertEquals(new Decision(Mode.FRESH, Reason.WINDOW_RESIZED), frame());
	}

	@Test
	void aBlockedFrameIsStockAndForgetsTheMap() {
		assertEquals(new Decision(Mode.STOCK, Reason.FULL_CLEAR), policy.decide(view(), Reason.FULL_CLEAR));
		assertFalse(policy.usable());
		assertEquals(new Decision(Mode.STOCK, Reason.NOTHING_SAVED), frame());
		assertEquals(Mode.FRESH, frame().mode());
	}

	@Test
	void aMissingLightNeverReuses() {
		ShadowView view = view();
		ShadowView dark = new ShadowView(view.projection(), view.view(), view.camera(), interval, new Vector4f(),
				world, pipeline, width, 1200);
		assertEquals(Reason.LIGHT_MOVED, policy.decide(dark, null).reason());
	}

	@Test
	void limitsThatCannotWorkAreRefused() {
		assertThrows(IllegalArgumentException.class, () -> new ReusePolicy.Limits(0, 6, 1, 0.02));
		assertThrows(IllegalArgumentException.class, () -> new ReusePolicy.Limits(2, Double.NaN, 1, 0.02));
		assertThrows(IllegalArgumentException.class, () -> new ReusePolicy.Limits(2, 6, 0, 0.02));
		assertThrows(IllegalArgumentException.class, () -> new ReusePolicy.Limits(2, 6, 1, Double.NaN));
	}

	/** However far the camera jumped to get here. */
	private void saveNewMap() {
		policy.decide(view(), Reason.FULL_CLEAR);
		saveAMap();
	}

	private void assertReused() {
		assertEquals(new Decision(Mode.REUSE, Reason.REUSED), frame());
		assertTrue(policy.usable());
	}

	/** One frame as the module drives it: a fresh map is always saved. */
	private Decision frame() {
		Decision decision = policy.decide(view(), null);
		if (decision.mode() == Mode.FRESH) {
			policy.mapSaved();
		}
		return decision;
	}

	private ShadowView view() {
		double sun = Math.toRadians(sunDegrees);
		return new ShadowView(new Matrix4f().perspective((float) Math.toRadians(70), 1.6f, 0.05f, 2048),
				new Matrix4f().rotateY((float) Math.toRadians(yaw)), new Vector3d(x, y, z), interval,
				new Vector4f((float) (100 * Math.cos(sun)), (float) (100 * Math.sin(sun)), 0, 0), world, pipeline,
				width, 1200);
	}
}
