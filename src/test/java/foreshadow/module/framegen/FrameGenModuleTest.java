package foreshadow.module.framegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class FrameGenModuleTest {
	private static final String PROBLEM = "This graphics card has no free compute queue.";

	@Test
	void theStatusSaysWhatKeepsItFromRunning() {
		assertEquals("Frame generation: off", FrameGenModule.status(false, PROBLEM, true));
		assertEquals("Frame generation: off. " + PROBLEM, FrameGenModule.status(true, PROBLEM, true));
		assertEquals("Frame generation: waiting for a shader pack", FrameGenModule.status(true, null, false));
		assertEquals("Frame generation: on", FrameGenModule.status(true, null, true));
	}

	@Test
	void theSwitchIsAnswered() {
		assertEquals("Frame generation is off.", FrameGenModule.answer(false, PROBLEM, true));
		assertEquals("Frame generation is off until you restart the game. " + PROBLEM,
				FrameGenModule.answer(true, PROBLEM, true));
		assertEquals("Frame generation is on and waits for a shader pack.", FrameGenModule.answer(true, null, false));
		assertEquals("Frame generation is on.", FrameGenModule.answer(true, null, true));
	}
}
