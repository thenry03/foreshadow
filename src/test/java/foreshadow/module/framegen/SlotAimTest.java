package foreshadow.module.framegen;

import org.joml.Matrix4d;
import org.joml.Vector3d;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class SlotAimTest {
	private static final long MILLI = 1_000_000;
	private static final long SLOT = 6 * MILLI;
	/** Two slots to a frame, which is shown first 15 ms after its pose was taken. */
	private static final long FRAME = 2 * SLOT;
	private static final long DELAY = 15 * MILLI;
	private static final double DEGREES_PER_FRAME = 2;

	private final CameraPath path = new CameraPath();
	private final SlotAim aim = new SlotAim(path, SLOT);

	private static CameraPose pose(long nanos, double yaw, double x) {
		return CameraPose.seen(nanos, new Vector3d(x, 64, 0), new Matrix4d().rotateY(Math.toRadians(yaw)),
				new Matrix4d().perspective(1, 1.6, 0.05, 1000));
	}

	private CameraPose add(int frame, double x) {
		return path.add(this, pose(frame * FRAME, frame * DEGREES_PER_FRAME, x));
	}

	/** What a turn of this many degrees looks like. */
	private static float[] turn(double degrees) {
		return Reaim.of(pose(0, 0, 0), pose(0, degrees, 0)).homography();
	}

	@Test
	void aSteadyTurnIsAimedEvenlyInEverySlot() {
		CameraPose shown = add(0, 0);
		for (int frame = 1; frame < 30; frame++) {
			CameraPose next = add(frame, 0);
			long slot = shown.nanos() + DELAY;
			// one slot ahead of the delay, so the first showing is aimed half a frame on, and the second a whole one
			assertArrayEquals(turn(DEGREES_PER_FRAME / 2), aim.aim(shown, slot, true).homography(), 1e-5f);
			assertArrayEquals(turn(DEGREES_PER_FRAME), aim.aim(shown, slot + SLOT, false).homography(), 1e-5f);
			shown = next;
		}
	}

	@Test
	void aFastTurnIsNotAimedAhead() {
		double degrees = 8;
		CameraPose shown = path.add(this, pose(0, 0, 0));
		for (int frame = 1; frame < 30; frame++) {
			CameraPose next = path.add(this, pose(frame * FRAME, frame * degrees, 0));
			long slot = shown.nanos() + DELAY;
			Reaim first = aim.aim(shown, slot, true);
			Reaim second = aim.aim(shown, slot + SLOT, false);
			if (frame > 10) {
				assertArrayEquals(turn(0), first.homography(), 1e-5f);
				assertArrayEquals(turn(degrees / 2), second.homography(), 1e-5f);
			}
			shown = next;
		}
	}

	@Test
	void howFarAheadChangesSlowlyOrTheCameraWouldJump() {
		path.add(this, pose(0, 0, 0));
		long before = aim.ahead(DELAY);
		assertEquals(SLOT, before);
		path.add(this, pose(FRAME, 20, 0));
		for (int slot = 1; slot < 30; slot++) {
			long now = aim.ahead(DELAY + slot * SLOT);
			assertTrue(now <= before && before - now <= SLOT / 8, before + " then " + now);
			before = now;
		}
		assertEquals(0, before);
	}

	@Test
	void aFrameFromBeforeACutIsShownAsItIs() {
		CameraPose before = add(0, 0);
		assertNotNull(aim.aim(before, DELAY, true));
		CameraPose after = add(1, 500);
		assertNull(aim.aim(before, DELAY + SLOT, false));
		assertNotNull(aim.aim(after, FRAME + DELAY, true));
		path.clear();
		assertNull(aim.aim(after, FRAME + DELAY + SLOT, false));
	}

	@Test
	void withoutAFirstShowingTheDelayIsUnknown() {
		assertNull(aim.aim(add(0, 0), DELAY, false));
	}

	@Test
	void aVeryShortSlotIsNeverAimedFurtherAheadThanItself() {
		SlotAim fast = new SlotAim(path, 2 * MILLI);
		CameraPose shown = add(0, 0);
		add(1, 0);
		assertArrayEquals(turn(DEGREES_PER_FRAME * 2 * MILLI / FRAME), fast.aim(shown, DELAY, true).homography(),
				1e-5f);
	}
}
