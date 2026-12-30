package foreshadow.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class SilenceCounterTest {
	private static final int LIMIT = 600;

	@Test
	void tripsExactlyAtTheLimit() {
		SilenceCounter counter = new SilenceCounter(LIMIT);
		for (int i = 1; i < LIMIT; i++) {
			assertFalse(counter.observe(true, 0), "frame " + i);
		}
		assertTrue(counter.observe(true, 0));
	}

	@Test
	void ineligibleFramesNeitherCountNorReset() {
		SilenceCounter counter = new SilenceCounter(LIMIT);
		for (int i = 0; i < LIMIT - 1; i++) {
			counter.observe(true, 0);
		}
		for (int i = 0; i < 10 * LIMIT; i++) {
			assertFalse(counter.observe(false, 0));
		}
		assertEquals(LIMIT - 1, counter.silentFrames());
		assertTrue(counter.observe(true, 0));
	}

	@Test
	void anyCallResets() {
		SilenceCounter counter = new SilenceCounter(LIMIT);
		for (int i = 0; i < LIMIT - 1; i++) {
			counter.observe(true, 0);
		}
		assertFalse(counter.observe(true, 1));
		assertEquals(0, counter.silentFrames());
		assertFalse(counter.observe(false, 2));
		assertEquals(0, counter.silentFrames());
	}

	@Test
	void aHookThatRunsEveryFrameNeverTrips() {
		SilenceCounter counter = new SilenceCounter(LIMIT);
		for (int frame = 1; frame <= 10 * LIMIT; frame++) {
			assertFalse(counter.observe(true, frame));
		}
	}

	@Test
	void resetStartsFromTheCurrentCount() {
		SilenceCounter counter = new SilenceCounter(LIMIT);
		for (int i = 0; i < LIMIT - 1; i++) {
			counter.observe(true, 5);
		}
		counter.reset(5);
		assertEquals(0, counter.silentFrames());
		assertFalse(counter.observe(true, 5));
	}
}
