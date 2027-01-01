package foreshadow.module.shadowcache;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class ShadowCacheModuleTest {
	private static final float EPSILON = 1e-6f;

	@Test
	void theStatusOfACacheThatIsOffNeedsNoGame() {
		assertEquals("Shadow cache: off", ShadowCacheModule.INSTANCE.status());
	}

	@Test
	void withVulkanThePlayerLearnsHowToGetOpenGl() {
		assertNull(ShadowCacheModule.backendProblem("OpenGL"));
		assertEquals("It works only with OpenGL, and the game uses Vulkan. To use it, set \"Graphics API\" to"
				+ " \"Prefer OpenGL\" in the video settings and restart the game.",
				ShadowCacheModule.backendProblem("Vulkan"));
	}

	@Test
	void theSavedMatrixTurnsNormalsAsIrissOwnStackDoes() {
		// the steps of Iris's ShadowMatrices.createModelViewMatrix
		PoseStack iris = new PoseStack();
		iris.rotateDegrees(Axis.XP, 90);
		iris.rotateDegrees(Axis.ZP, 37);
		iris.rotateDegrees(Axis.XP, -40);
		iris.last().pose().translate(1.5f, -0.25f, 0.75f);
		PoseStack saved = ShadowCacheModule.stackOf(iris.last().pose());
		assertTrue(iris.last().pose().equals(saved.last().pose(), EPSILON));
		assertTrue(iris.last().normal().equals(saved.last().normal(), EPSILON), saved.last().normal().toString());
	}
}
