package foreshadow.module.framegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;

import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

/** The compiler needs no graphics card. What the shaders draw is checked by {@link ReaimWindowCheck}. */
class ReaimVkTest {
	private static final int SPIRV_MAGIC = 0x07230203;

	@Test
	void everyShaderCompiles() {
		for (boolean bgra : new boolean[] { false, true }) {
			for (ReaimVk.Step step : ReaimVk.Step.values()) {
				ByteBuffer code = ReaimVk.compile(step, bgra);
				assertEquals(SPIRV_MAGIC, code.getInt(0), step.name());
				assertTrue(code.remaining() > 1000, step.name());
				MemoryUtil.memFree(code);
			}
		}
	}

	@Test
	void aMistakeIsExplained() {
		String problem = assertThrows(IllegalStateException.class, () -> ReaimVk.compile("test", "#version 450\nvoid main() { x; }"))
				.getMessage();
		assertTrue(problem.contains("'x'"), problem);
	}
}
