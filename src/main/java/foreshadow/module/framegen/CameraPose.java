package foreshadow.module.framegen;

import org.joml.Matrix3d;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Where a frame was seen from, and when the game took that from the player.
 *
 * <p>The projection is the one the shader pack gets, in OpenGL's own depth range (-1 near, 1 far).
 *
 * @param nanos when the game read the inputs and the clock for this frame, {@code System.nanoTime}.
 * @param segment poses with another number lie behind a cut: a teleport, another world, a long stall.
 * @param position the eye in the world, view bobbing included.
 * @param rotation the world's directions to the camera's.
 */
record CameraPose(long nanos, int segment, Vector3dc position, Quaterniondc rotation, Matrix4dc projection) {
	/** What rounding does to a view matrix; the wobble of nausea and portals is far more. */
	private static final double RIGID_TOLERANCE = 1e-4;

	/**
	 * A pose as the game gives it, in segment 0.
	 *
	 * @param camera the camera's position in the world.
	 * @param view directions from the camera's position to the view, with the turn and the shift of view bobbing.
	 * @param projection kept as it is, so a copy if the game goes on changing it.
	 * @return the pose, or null if the view also stretches the world, as nausea and portals do.
	 */
	static CameraPose seen(long nanos, Vector3dc camera, Matrix4dc view, Matrix4dc projection) {
		Matrix3d turn = view.get3x3(new Matrix3d());
		if (!turn.transpose(new Matrix3d()).mul(turn).equals(new Matrix3d(), RIGID_TOLERANCE)) {
			return null;
		}
		Quaterniond rotation = new Quaterniond().setFromNormalized(turn);
		Vector3d shift = rotation.transformInverse(view.getTranslation(new Vector3d()));
		return new CameraPose(nanos, 0, new Vector3d(camera).sub(shift), rotation, projection);
	}

	/**
	 * The pose at a part of the way to another, 0 is this one, above 1 goes on in the same direction.
	 */
	CameraPose towards(CameraPose other, double part, long atNanos) {
		Quaterniond turned = rotation.slerp(other.rotation, part, new Quaterniond()).normalize();
		return new CameraPose(atNanos, segment, position.lerp(other.position, part, new Vector3d()), turned,
				new Matrix4d(projection).lerp(other.projection, part));
	}

	/** The angle between the two directions of view, in degrees. */
	double degreesTo(CameraPose other) {
		double cosine = Math.abs(rotation.dot(other.rotation));
		return Math.toDegrees(2 * Math.acos(Math.min(1, cosine)));
	}

	double blocksTo(CameraPose other) {
		return position.distance(other.position);
	}
}
