package foreshadow.module.shadowcache;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector4d;
import org.joml.Vector4f;
import org.joml.Vector4fc;

/**
 * What a frame's shadow map depends on, as seen at the start of the frame.
 *
 * @param projection the player's projection.
 * @param view the camera's rotation.
 * @param camera the camera's position in the world.
 * @param gridInterval the steps in which Iris moves the shadow map with the camera, in blocks; 0 for no steps.
 * @param light where the light that casts the shadows is, sun or moon, on a sphere around the camera.
 * @param world the loaded world, compared by identity.
 * @param pipeline the shader pipeline that owns the shadow map, compared by identity.
 * @param width the width of the frame in pixels, with {@code height}.
 */
record ShadowView(Matrix4fc projection, Matrix4fc view, Vector3dc camera, float gridInterval,
		Vector4fc light, Object world, Object pipeline, int width, int height) {
	ShadowView {
		// Iris reuses its own objects
		projection = new Matrix4f(projection);
		view = new Matrix4f(view);
		camera = new Vector3d(camera);
		light = new Vector4f(light);
	}

	/** How far the camera moved since another view, in blocks and world axes. */
	Vector3d movedFrom(ShadowView other) {
		return new Vector3d(camera).sub(other.camera);
	}

	/** Whether Iris would put the shadow map at the same place in the world for both. Without steps there are no lines. */
	boolean sameGridCell(ShadowView other) {
		return gridInterval == 0 || snapped(camera.x()) == other.snapped(other.camera.x())
				&& snapped(camera.y()) == other.snapped(other.camera.y())
				&& snapped(camera.z()) == other.snapped(other.camera.z());
	}

	/** As Iris's {@code snapModelViewToGrid}: in floats and towards 0, so the cell around 0 is twice as wide. */
	private float snapped(double coordinate) {
		float value = (float) coordinate;
		return value - value % gridInterval;
	}

	/** How far the light moved since another view. Exact for small angles, NaN if there is no light. */
	double lightDegreesFrom(ShadowView other) {
		Vector4d chord = new Vector4d(light).sub(new Vector4d(other.light));
		return Math.toDegrees(chord.length() / new Vector4d(light).length());
	}
}
