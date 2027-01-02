package foreshadow.module.framegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class PresentDelayTest {
	private static final long MILLI = 1_000_000;
	private static final long SLOT = 6 * MILLI;

	private final PresentDelay delay = new PresentDelay();

	@Test
	void aFrameShownOnTimeNeedsNoCorrection() {
		assertFalse(delay.isKnown());
		for (int i = 0; i < 20; i++) {
			long pose = i * 2 * SLOT;
			delay.shown(pose, pose + 15 * MILLI);
			assertEquals(pose, pose + 15 * MILLI - delay.at(pose + 15 * MILLI));
		}
	}

	@Test
	void oneLateFrameChangesNothing() {
		for (int i = 0; i < 20; i++) {
			delay.shown(i * SLOT, i * SLOT + (i == 10 ? 30 : 15) * MILLI);
			assertEquals(15 * MILLI, delay.at(i * SLOT + 15 * MILLI));
		}
	}

	@Test
	void followsANewPaceSlowly() {
		long slot = 0;
		long previous = 0;
		for (int i = 0; i < 16; i++) {
			slot += SLOT;
			delay.shown(slot - 15 * MILLI, slot);
			previous = delay.at(slot);
		}
		for (int i = 0; i < 1000; i++) {
			slot += SLOT;
			delay.shown(slot - 20 * MILLI, slot);
			long now = delay.at(slot);
			assertTrue(Math.abs(now - previous) <= SLOT / 100, "at most one percent of the time passed");
			previous = now;
		}
		assertEquals(20 * MILLI, previous);
	}

	@Test
	void anOddFirstFrameIsForgottenWithinAFewFrames() {
		delay.shown(0, 45 * MILLI);
		assertEquals(45 * MILLI, delay.at(45 * MILLI));
		for (int i = 1; i <= 2; i++) {
			delay.shown(100 * MILLI + i * SLOT, 115 * MILLI + i * SLOT);
			delay.at(115 * MILLI + i * SLOT);
		}
		assertEquals(15 * MILLI, delay.at(116 * MILLI + 2 * SLOT));
	}
}
