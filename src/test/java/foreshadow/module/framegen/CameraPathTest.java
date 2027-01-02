package foreshadow.module.framegen;

import org.joml.Matrix4d;
import org.joml.Vector3d;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import org.junit.jupiter.api.Test;

class CameraPathTest {
	private static final long MILLI = 1_000_000;
	private static final long FRAME = 10 * MILLI;
	private static final long SLOT = 6 * MILLI;
	private static final double EXACT = 1e-6;
	private static final Object WORLD = "overworld";

	private final CameraPath path = new CameraPath();

	private CameraPose add(long nanos, double yaw, double x) {
		return add(nanos, WORLD, yaw, x);
	}

	private CameraPose add(long nanos, Object world, double yaw, double x) {
		return path.add(world, CameraPose.seen(nanos, new Vector3d(x, 64, 0),
				new Matrix4d().rotateY(Math.toRadians(yaw)), new Matrix4d().perspective(1, 1.6, 0.05, 1000)));
	}

	private static double yaw(CameraPose pose) {
		return Math.toDegrees(2 * Math.atan2(pose.rotation().y(), pose.rotation().w()));
	}

	@Test
	void theSpeedOfATurnIsThatOfTheLastFrames() {
		assertEquals(0, path.degreesPerSecond());
		add(0, 0, 0);
		assertEquals(0, path.degreesPerSecond());
		for (int frame = 1; frame <= 10; frame++) {
			add(frame * FRAME, frame, 0);
		}
		assertEquals(100, path.degreesPerSecond(), 1e-3);
		add(11 * FRAME, 10, 0);
		add(12 * FRAME, 10, 0);
		assertEquals(0, path.degreesPerSecond(), 1e-3);
	}

	@Test
	void steadyTurnIsEvenBetweenAndPastThePoses() {
		for (int i = 0; i < 6; i++) {
			add(i * FRAME, 2 * i, 0);
		}
		for (long moment = 0; moment <= 5 * FRAME + SLOT; moment += MILLI) {
			assertEquals(moment / (double) FRAME * 2, yaw(path.at(moment, SLOT)), EXACT, "at " + moment);
		}
	}

	@Test
	void goesOnForOneSlotAtMost() {
		add(0, 0, 0);
		add(FRAME, 2, 0.1);
		CameraPose last = path.at(FRAME + SLOT, SLOT);
		CameraPose later = path.at(5 * FRAME, SLOT);
		assertEquals(3.2, yaw(later), EXACT);
		assertEquals(0.16, later.position().x(), EXACT);
		assertEquals(0, last.degreesTo(later), 1e-4);
		assertEquals(FRAME + SLOT, later.nanos());
	}

	@Test
	void aFlickOvershootsByNoMoreThanItsLastStepAndAStopEndsIt() {
		add(0, 0, 0);
		add(FRAME, 0, 0);
		add(2 * FRAME, 20, 0);
		assertEquals(20 * 1.6, yaw(path.at(2 * FRAME + SLOT, SLOT)), EXACT);
		add(3 * FRAME, 20, 0);
		assertEquals(20, yaw(path.at(3 * FRAME + SLOT, SLOT)), EXACT);
		assertEquals(10, yaw(path.at(FRAME + FRAME / 2, SLOT)), EXACT, "the way there is not touched");
	}

	@Test
	void aStrafeMovesThePositionAlone() {
		add(0, 30, 0);
		add(FRAME, 30, 0.05);
		CameraPose between = path.at(FRAME / 2, SLOT);
		assertEquals(0.025, between.position().x(), EXACT);
		assertEquals(30, yaw(between), EXACT);
	}

	@Test
	void aCutForgetsWhatWasBefore() {
		int walking = add(0, 0, 0).segment();
		assertEquals(walking, add(FRAME, 0, 0.7).segment(), "one step up a block");
		int teleported = add(2 * FRAME, 0, 30).segment();
		assertNotEquals(walking, teleported);
		assertEquals(30, path.at(FRAME, SLOT).position().x(), "never back to the old place");
		assertEquals(teleported, add(3 * FRAME, 0, 30).segment());
		int nether = add(4 * FRAME, "nether", 0, 30).segment();
		assertNotEquals(teleported, nether, "another dimension at the same place");
		int stalled = add(40 * FRAME, "nether", 0, 30).segment();
		assertNotEquals(nether, stalled);
		assertNotEquals(stalled, add(41 * FRAME, "nether", 90, 30).segment(), "turned round at once");
	}

	@Test
	void leavingTheWorldForgetsThePath() {
		int before = add(0, 0, 0).segment();
		path.clear();
		assertNull(path.at(0, SLOT));
		assertNotEquals(before, add(FRAME, 0, 0).segment());
	}

	@Test
	void oneOrNoPose() {
		assertNull(path.at(0, SLOT));
		CameraPose only = add(FRAME, 5, 0);
		assertEquals(only, path.at(0, SLOT));
		assertEquals(only, path.at(9 * FRAME, SLOT));
	}
}
