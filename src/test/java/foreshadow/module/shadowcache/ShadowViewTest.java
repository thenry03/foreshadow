package foreshadow.module.shadowcache;

import com.mojang.blaze3d.vertex.PoseStack;
import net.irisshaders.iris.shadows.ShadowMatrices;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector4f;
import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ShadowViewTest {
	private static final double STEP = 0.05;
	private static final double TOLERANCE = 1e-4;

	/** Two cameras share a cell exactly where the installed Iris puts the map at the same place in the world. */
	@ParameterizedTest
	@ValueSource(floats = {2, 3})
	void theCellsAreThoseOfIris(float interval) {
		for (double coordinate = -9.02; coordinate < 9; coordinate += STEP) {
			Vector3d camera = new Vector3d(coordinate, -coordinate, coordinate - 300);
			Vector3d next = new Vector3d(camera).add(STEP, -STEP, STEP);
			assertEquals(mapPosition(camera, interval).distance(mapPosition(next, interval)) < TOLERANCE,
					view(camera, interval).sameGridCell(view(next, interval)), "from " + camera);
		}
	}

	/** Where Iris's own code puts the middle of the map. */
	private static Vector3d mapPosition(Vector3d camera, float interval) {
		PoseStack stack = new PoseStack();
		ShadowMatrices.snapModelViewToGrid(stack, interval, camera.x, camera.y, camera.z);
		Matrix4f pose = stack.last().pose();
		return new Vector3d(camera).sub(pose.m30(), pose.m31(), pose.m32());
	}

	private static ShadowView view(Vector3d camera, float interval) {
		return new ShadowView(new Matrix4f(), new Matrix4f(), camera, interval, new Vector4f(), null, null, 1920, 1200);
	}
}
