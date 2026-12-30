package foreshadow.module.shadowcache;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

class WideFrustumTest {
	private static final double EXTRA_DEGREES = 6;
	private static final double PULL_BACK_BLOCKS = 1;
	private static final float FAR = 2048;
	private static final Vector3d STILL = new Vector3d();

	private final Matrix4f projection = projection(70);

	@Test
	void holdsTheViewItWasMadeFor() {
		WideFrustum frustum = frustum(30, 40);

		assertTrue(frustum.contains(projection, view(30, 40), STILL));
	}

	@Test
	void holdsATurnBelowTheExtraAngleAndNoLargerOne() {
		WideFrustum frustum = frustum(0, 0);

		assertTrue(frustum.contains(projection, view(5.5f, 0), STILL));
		assertTrue(frustum.contains(projection, view(0, -5.5f), STILL));
		assertFalse(frustum.contains(projection, view(6.5f, 0), STILL));
		assertFalse(frustum.contains(projection, view(0, 6.5f), STILL));
		assertFalse(frustum.contains(projection, view(180, 0), STILL));
	}

	@Test
	void holdsAMoveInEveryDirection() {
		WideFrustum frustum = frustum(77, -20);
		for (int axis = 0; axis < 3; axis++) {
			assertTrue(frustum.contains(projection, view(77, -20), new Vector3d().setComponent(axis, 0.99)));
			assertTrue(frustum.contains(projection, view(77, -20), new Vector3d().setComponent(axis, -0.99)));
		}
		assertFalse(frustum.contains(projection, view(77, -20), new Vector3d(20, 0, 0)));
	}

	@Test
	void holdsAWiderFieldOfViewOnlyWithinTheExtraAngle() {
		WideFrustum frustum = frustum(0, 0);

		assertTrue(frustum.contains(projection(76), view(0, 0), STILL));
		assertFalse(frustum.contains(projection(100), view(0, 0), STILL));
	}

	/** The matrix Iris gets has to agree with the answer: whatever a held view shows is inside its side planes. */
	@Test
	void everyPointOfAHeldViewIsInsideTheMatrix() {
		Random random = new Random(4);
		int held = 0;
		for (int i = 0; i < 2000; i++) {
			float yaw = random.nextFloat() * 360;
			float pitch = random.nextFloat() * 180 - 90;
			Matrix4f later = view(yaw + random.nextFloat() * 12 - 6, pitch + random.nextFloat() * 12 - 6);
			Vector3d moved = new Vector3d(random.nextDouble() - 0.5, random.nextDouble() - 0.5,
					random.nextDouble() - 0.5);
			WideFrustum frustum = frustum(yaw, pitch);
			if (!frustum.contains(projection, later, moved)) {
				continue;
			}
			held++;
			Vector4f point = new Vector4f(random.nextFloat() * 2 - 1, random.nextFloat() * 2 - 1, -1, 1);
			// from the near plane to the far one, evenly in blocks
			float distance = 0.05f + random.nextFloat() * 500;
			point.set(point.x * distance / projection.m00(), point.y * distance / projection.m11(), -distance, 1);
			point.mul(new Matrix4f(later).invert()).add((float) moved.x, (float) moved.y, (float) moved.z, 0);
			point.mul(frustum.matrix(new Matrix4f()));
			float slack = 1e-3f * Math.max(1, point.w);
			assertTrue(Math.abs(point.x) <= point.w + slack && Math.abs(point.y) <= point.w + slack, () -> "" + point);
		}
		assertTrue(held > 200, "only " + held + " views were held");
	}

	private WideFrustum frustum(float yaw, float pitch) {
		return WideFrustum.of(projection, view(yaw, pitch), EXTRA_DEGREES, PULL_BACK_BLOCKS);
	}

	private static Matrix4f projection(double fieldOfViewDegrees) {
		return new Matrix4f().perspective((float) Math.toRadians(fieldOfViewDegrees), 1.6f, 0.05f, FAR);
	}

	private static Matrix4f view(float yaw, float pitch) {
		return new Matrix4f().rotateX((float) Math.toRadians(pitch)).rotateY((float) Math.toRadians(yaw + 180));
	}
}
