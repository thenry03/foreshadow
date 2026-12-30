package foreshadow.module.shadowcache;

import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3dc;
import org.joml.Vector4d;

/**
 * The view frustum of one frame, made wider, and the test whether a later view still lies inside it.
 *
 * <p>Iris culls the shadow pass to what the camera can see, so a shadow map lacks casters as soon as the camera moves.
 * A map drawn with this frustum has every caster a view inside it needs: any turn below {@code extraDegrees} and any
 * move below {@code pullBackBlocks}. The projection is scaled in clip space and the eye is moved back along the view,
 * so it works with whatever is in the projection (field of view, view bobbing). JOML only. Render thread.
 */
final class WideFrustum {
	/** Two points on each corner ray: on the near plane and beyond it. The far plane can be too far for a float. */
	private static final double[] RAY_DEPTHS = {-1, 0};
	private static final double[][] CORNERS = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
	private static final double MAX_HALF_DEGREES = 89;

	private final Matrix4d matrix;
	private final Vector4d[] sidePlanes;

	private WideFrustum(Matrix4d matrix) {
		this.matrix = matrix;
		Vector4d x = matrix.getRow(0, new Vector4d());
		Vector4d y = matrix.getRow(1, new Vector4d());
		Vector4d w = matrix.getRow(3, new Vector4d());
		sidePlanes = new Vector4d[] {new Vector4d(w).add(x), new Vector4d(w).sub(x), new Vector4d(w).add(y),
				new Vector4d(w).sub(y)};
	}

	/**
	 * @param projection the player's projection, depth from -1 to 1 (Iris's {@code gbufferProjection}).
	 * @param view the camera's rotation: positions are relative to the camera.
	 */
	static WideFrustum of(Matrix4fc projection, Matrix4fc view, double extraDegrees, double pullBackBlocks) {
		double tangentX = 1 / Math.abs(projection.m00());
		double tangentY = 1 / Math.abs(projection.m11());
		double wideX = widen(tangentX, extraDegrees);
		double wideY = widen(tangentY, extraDegrees);
		// this far back, every side plane is pullBackBlocks from the camera
		double back = pullBackBlocks / Math.sin(Math.min(wideX, wideY));
		Matrix4d wide = new Matrix4d().scaling(tangentX / Math.tan(wideX), tangentY / Math.tan(wideY), 1)
				.mul(new Matrix4d(projection)).translate(0, 0, -back).mul(new Matrix4d(view));
		return new WideFrustum(wide);
	}

	/**
	 * Whether everything a later camera sees is inside.
	 *
	 * @param moved how far that camera is from this one, in blocks and world axes.
	 */
	boolean contains(Matrix4fc projection, Matrix4fc view, Vector3dc moved) {
		Matrix4d inverse = new Matrix4d(projection).mul(new Matrix4d(view)).invert();
		for (double[] corner : CORNERS) {
			Vector4d near = point(inverse, corner, RAY_DEPTHS[0]);
			Vector4d direction = point(inverse, corner, RAY_DEPTHS[1]).sub(near);
			near.add(moved.x(), moved.y(), moved.z(), 0);
			for (Vector4d plane : sidePlanes) {
				// written so that a NaN counts as outside
				if (!(plane.dot(near) >= 0 && plane.dot(direction) >= 0)) {
					return false;
				}
			}
		}
		return true;
	}

	/**
	 * Projection times view, for Iris's culling.
	 */
	Matrix4f matrix(Matrix4f target) {
		return target.set(matrix);
	}

	private static double widen(double tangent, double extraDegrees) {
		return Math.toRadians(Math.min(Math.toDegrees(Math.atan(tangent)) + extraDegrees, MAX_HALF_DEGREES));
	}

	/** A point of clip space in camera-relative blocks, with w = 1; so a difference of two has w = 0. */
	private static Vector4d point(Matrix4d inverse, double[] corner, double depth) {
		Vector4d point = new Vector4d(corner[0], corner[1], depth, 1).mul(inverse);
		return point.div(point.w);
	}
}
