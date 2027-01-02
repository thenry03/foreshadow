package foreshadow.module.framegen;

import org.joml.Matrix3d;
import org.joml.Matrix3dc;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Vector3d;

/**
 * What the shader needs to look at a captured frame from another pose. Plain maths, in doubles.
 *
 * <p>With {@code p} = (x, y, 1), a pixel of the wanted picture in OpenGL's screen coordinates (-1 to 1), and
 * {@code nearness} = 1 / its distance in front of the wanted camera, the same point lies in the captured frame at
 * {@code s.xy / s.z} with {@code s = homography * p + nearness * translation}, and {@code nearness / s.z} is 1 / its
 * distance in front of the captured camera. Nearness 0 is infinitely far: the turn alone.
 *
 * <p>The game keeps its depth reversed, 1 near and 0 infinitely far, also with a shader pack: Iris turns it round where
 * a pack reads it, and gives it matrices as if it were not. A value {@code d} of the depth buffer stands for
 * 1 / distance = {@code depthOffset + d * depthScale}.
 *
 * @param homography column by column.
 */
record Reaim(float[] homography, float[] translation, float depthOffset, float depthScale) {
	/** Below this the captured and the wanted camera stand at the same place, up to rounding: only the turn counts. */
	private static final double STANDSTILL = 1e-7;
	/** Of the turn, until what is left of it is far less than a pixel. */
	private static final int HALVINGS = 20;

	static Reaim of(CameraPose captured, CameraPose wanted) {
		Vector3d capturedShift = new Vector3d();
		Vector3d wantedShift = new Vector3d();
		Matrix3d toCaptured = view(captured, capturedShift);
		Matrix3d fromWanted = view(wanted, wantedShift).invert();
		// the wanted eye as seen from the captured camera's position; bobbing moves the eye away from the position
		Vector3d eye = fromWanted.transform(wantedShift, new Vector3d()).negate().add(wanted.position())
				.sub(captured.position());
		Vector3d translation = toCaptured.transform(eye).add(capturedShift);
		if (translation.length() < STANDSTILL) {
			translation.zero();
		}
		Matrix4dc projection = captured.projection();
		Vector3d depthRow = new Vector3d(projection.m02(), projection.m12(), projection.m22());
		Vector3d distanceRow = new Vector3d(projection.m03(), projection.m13(), projection.m23());
		// 1 / distance from the matrix's own depth, -1 to 1, is (depth + part) / scale; that depth is 1 - 2d
		double part = -depthRow.dot(distanceRow) / distanceRow.lengthSquared();
		double scale = projection.m32() + part * projection.m33();
		Matrix3dc homography = toCaptured.mul(fromWanted, new Matrix3d());
		return new Reaim(homography.get(new float[9]),
				new float[] { (float) translation.x, (float) translation.y, (float) translation.z },
				(float) ((1 + part) / scale), (float) (-2 / scale));
	}

	/**
	 * The wanted pose, or if a part of its picture would lie behind the captured camera, the furthest one on the turn
	 * there where none does. Behind it {@code s.z} is negative, and the shader would take those pixels from the
	 * opposite edge of the captured frame. Only the turn is held back: a position held back with it could step back.
	 */
	static CameraPose withinReach(CameraPose captured, CameraPose wanted) {
		if (liesAhead(captured, wanted)) {
			return wanted;
		}
		double reached = 0;
		double tooFar = 1;
		for (int i = 0; i < HALVINGS; i++) {
			double part = (reached + tooFar) / 2;
			if (liesAhead(captured, turnedPartly(captured, wanted, part))) {
				reached = part;
			} else {
				tooFar = part;
			}
		}
		return turnedPartly(captured, wanted, reached);
	}

	/** With the time at which the camera had turned that far. */
	private static CameraPose turnedPartly(CameraPose captured, CameraPose wanted, double part) {
		long nanos = captured.nanos() + Math.round((wanted.nanos() - captured.nanos()) * part);
		return new CameraPose(nanos, wanted.segment(), wanted.position(),
				captured.towards(wanted, part, nanos).rotation(), wanted.projection());
	}

	/** Whether all four corners of the wanted picture, and so all of it, lie ahead of the captured camera. */
	private static boolean liesAhead(CameraPose captured, CameraPose wanted) {
		float[] homography = of(captured, wanted).homography;
		return homography[8] > Math.abs(homography[2]) + Math.abs(homography[5]);
	}

	/** Directions of the world to (x, y, distance) of the screen; what a shift of the eye adds goes into the vector. */
	private static Matrix3d view(CameraPose pose, Vector3d shift) {
		Matrix4d matrix = new Matrix4d(pose.projection()).rotate(pose.rotation());
		shift.set(matrix.m30(), matrix.m31(), matrix.m33());
		return new Matrix3d(matrix.m00(), matrix.m01(), matrix.m03(), matrix.m10(), matrix.m11(), matrix.m13(),
				matrix.m20(), matrix.m21(), matrix.m23());
	}
}
