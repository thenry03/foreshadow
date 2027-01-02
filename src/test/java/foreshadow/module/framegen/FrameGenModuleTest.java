package foreshadow.module.framegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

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

	@Test
	void theDetailsSayThatThePriorityIsNotLowered() {
		String status = FrameGenModule.status(true, null, true);
		assertEquals(List.of(), FrameGenModule.details(status, null));
		List<String> details = FrameGenModule.details(status, "Windows refused.");
		assertEquals(1, details.size());
		assertTrue(details.getFirst().contains("without a lower priority"), details.getFirst());
		assertTrue(details.getFirst().endsWith("Windows refused."), details.getFirst());
		// while it does not run, that says nothing
		assertEquals(List.of(), FrameGenModule.details(FrameGenModule.status(false, null, true), "Windows refused."));
		assertEquals(List.of(), FrameGenModule.details(FrameGenModule.status(true, PROBLEM, true), "Windows refused."));
	}

	@Test
	void aWindowOfDirectXIsAReasonToBeOff() {
		assertNull(FrameGenModule.reason(null, false));
		assertEquals(PROBLEM, FrameGenModule.reason(PROBLEM, true));
		String reason = FrameGenModule.reason(null, true);
		assertTrue(reason.contains("\"Prefer DXGI Present\""), reason);
		assertEquals("Frame generation: off. " + reason, FrameGenModule.status(true, reason, true));
	}
}
