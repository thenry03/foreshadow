package foreshadow.module.framegen;

import org.joml.Matrix3f;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector4d;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class ReaimTest {
	private static final double PIXEL = 2e-5;

	private static final Matrix4d PROJECTION = new Matrix4d().perspective(1.2, 1.6, 0.05, 1024);

	/** A camera as the game has it: with a shader pack, view bobbing is part of the view. */
	private record Shot(Vector3d camera, Matrix4d view) {
		CameraPose pose() {
			return CameraPose.seen(0, camera, view, PROJECTION);
		}

		/** OpenGL's own way to the screen: x, y, the depth as the game keeps it (1 near, 0 far), and the distance. */
		Vector4d screen(Vector3d point) {
			Vector4d clip = new Matrix4d(PROJECTION).mul(view)
					.transform(new Vector4d(new Vector3d(point).sub(camera), 1));
			return new Vector4d(clip.x / clip.w, clip.y / clip.w, 0.5 - clip.z / clip.w / 2, clip.w);
		}
	}

	private static Shot shot(double yaw, double pitch, double x, double z, double bob) {
		return new Shot(new Vector3d(x, 70, z), new Matrix4d().translate(bob, -bob, 0).rotateZ(bob)
				.rotateX(Math.toRadians(pitch)).rotateY(Math.toRadians(yaw)));
	}

	@Test
	void findsAPointOfTheWorldInTheCapturedFrame() {
		Shot captured = shot(10, 5, 300_000, -4, 0.02);
		Shot wanted = shot(12, 4, 300_000.1, -4.2, 0.05);
		Reaim reaim = Reaim.of(captured.pose(), wanted.pose());
		for (Vector3d point : new Vector3d[] {new Vector3d(300_000.5, 70.4, -7), new Vector3d(300_020, 60, -90),
			new Vector3d(300_002, 71, -900)}) {
			Vector4d there = wanted.screen(point);
			Vector4d expected = captured.screen(point);
			float nearness = (float) (1 / there.w);
			Vector3f found = new Matrix3f().set(reaim.homography()).transform(
					new Vector3f((float) there.x, (float) there.y, 1))
					.add(new Vector3f(reaim.translation()).mul(nearness));
			assertEquals(expected.x, found.x / found.z, PIXEL);
			assertEquals(expected.y, found.y / found.z, PIXEL);
			assertEquals(1 / expected.w, nearness / found.z, 1e-5);
			assertEquals(1 / expected.w, reaim.depthOffset() + expected.z * reaim.depthScale(), 1e-5);
		}
	}

	/** The depth value comes from a reversed projection made on its own, not from turning OpenGL's round. */
	@Test
	void aReversedDepthGivesTheNearness() {
		for (double far : new double[] { 300, 1024, Double.POSITIVE_INFINITY }) {
			CameraPose pose = CameraPose.seen(0, new Vector3d(), new Matrix4d(),
					new Matrix4d().perspective(1.2, 1.6, 0.05, far));
			Reaim reaim = Reaim.of(pose, pose);
			Matrix4d reversed = new Matrix4d().perspective(1.2, 1.6, far, 0.05, true);
			for (double distance : new double[] { 0.05, 0.3, 4, 90, 299 }) {
				Vector4d clip = reversed.transform(new Vector4d(0, 0, -distance, 1));
				assertEquals(1 / distance, reaim.depthOffset() + clip.z / clip.w * reaim.depthScale(), 1e-4);
			}
			assertEquals(1 / 0.05, reaim.depthOffset() + reaim.depthScale(), 1e-4, "1 is near");
			assertEquals(1 / far, reaim.depthOffset(), 1e-4, "0 is far");
		}
	}

	@Test
	void theSamePoseChangesNothing() {
		CameraPose pose = shot(77, -20, 1234.5, 99, 0.05).pose();
		Reaim reaim = Reaim.of(pose, pose);
		assertArrayEquals(new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1}, reaim.homography(), 1e-6f);
		assertArrayEquals(new float[3], reaim.translation());
	}

	@Test
	void aStretchedViewIsNoPose() {
		Shot nausea = shot(77, -20, 0, 0, 0);
		nausea.view.scaleLocal(0.95, 1, 1);
		assertNull(nausea.pose());
	}

	private static CameraPose turned(double degrees, double yawPart, double pitchPart, double x, double fieldOfView) {
		double turn = Math.toRadians(degrees);
		return CameraPose.seen(Math.round(degrees * 1e6), new Vector3d(x, 70, 0),
				new Matrix4d().rotate(turn, new Vector3d(pitchPart, yawPart, 0).normalize()),
				new Matrix4d().perspective(Math.toRadians(fieldOfView), 1.6, 0.05, 1024));
	}

	/** Distance in front of the captured camera of the corner furthest back, 1 block ahead of the wanted one. */
	private static double furthestBack(CameraPose captured, CameraPose wanted) {
		double least = Double.MAX_VALUE;
		for (int corner = 0; corner < 4; corner++) {
			Vector3d ray = new Vector3d((corner % 2 * 2 - 1) / wanted.projection().m00(),
					(corner / 2 * 2 - 1) / wanted.projection().m11(), -1);
			least = Math.min(least, -captured.rotation().transform(wanted.rotation().transformInverse(ray)).z);
		}
		return least;
	}

	@Test
	void aTurnWithinReachIsLeftAsItIs() {
		CameraPose captured = turned(0, 1, 0, 0, 105);
		for (double degrees = -25.5; degrees <= 25.5; degrees += 0.5) {
			CameraPose wanted = turned(degrees, 1, 0, 0.2, 105);
			assertSame(wanted, Reaim.withinReach(captured, wanted));
		}
	}

	@Test
	void aWiderTurnStopsWhereACornerWouldLieBehindTheCapturedCamera() {
		for (double fieldOfView : new double[] { 30, 70, 105, 120 }) {
			CameraPose captured = turned(0, 1, 0, 0, fieldOfView);
			double halfHeight = Math.tan(Math.toRadians(fieldOfView / 2));
			assertEquals(90 - Math.toDegrees(Math.atan(1.6 * halfHeight)),
					captured.degreesTo(Reaim.withinReach(captured, turned(80, 1, 0, 0, fieldOfView))), 0.01);
			assertEquals(90 - fieldOfView / 2,
					captured.degreesTo(Reaim.withinReach(captured, turned(80, 0, 1, 0, fieldOfView))), 0.01);
			for (double pitchPart : new double[] { -2, -0.5, 0, 0.5, 2 }) {
				CameraPose wanted = turned(-80, 1, pitchPart, 0, fieldOfView);
				assertTrue(furthestBack(captured, wanted) < 0);
				assertEquals(0, furthestBack(captured, Reaim.withinReach(captured, wanted)), 1e-3);
				assertTrue(furthestBack(captured, Reaim.withinReach(captured, wanted)) > 0);
			}
		}
	}

	@Test
	void aFlickNeverRunsBackwards() {
		CameraPose shown = turned(0, 1, 0.3, 0, 105);
		CameraPose captured = shown;
		CameraPose start = shown;
		for (int slot = 1; slot <= 40; slot++) {
			// 4 degrees a slot, and a new frame only every 10 slots, 5 slots old
			captured = slot % 10 == 0 ? turned(4 * (slot - 5), 1, 0.3, 0.05 * (slot - 5), 105) : captured;
			CameraPose wanted = turned(4 * slot, 1, 0.3, 0.05 * slot, 105);
			CameraPose next = Reaim.withinReach(captured, wanted);
			assertTrue(start.degreesTo(next) >= start.degreesTo(shown) - 1e-3, "slot " + slot);
			assertTrue(next.nanos() >= shown.nanos() - 1000 && next.nanos() <= wanted.nanos());
			// only the turn is held back
			assertSame(wanted.position(), next.position());
			shown = next;
		}
	}
}
