package foreshadow.module.framegen;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

/** Windows is played by a map of contexts and their priorities. */
class GpuContextsTest {
	private final Map<Integer, Integer> windows = new HashMap<>(Map.of(64, 0, 128, 2));
	private int refused = -1;

	private final GpuContexts contexts = new GpuContexts(new GpuContexts.Scheduler() {
		@Override
		public Integer priority(int handle) {
			return windows.get(handle);
		}

		@Override
		public int setPriority(int handle, int priority) {
			if (handle == refused || !windows.containsKey(handle)) {
				return 0xC000000D;
			}
			windows.put(handle, priority);
			return 0;
		}
	}, Map.copyOf(windows));

	@Test
	void everyContextGetsItsOwnPriorityBack() {
		assertNull(contexts.lower());
		assertEquals(Map.of(64, -7, 128, -7), windows);
		assertNull(contexts.restore());
		assertEquals(Map.of(64, 0, 128, 2), windows);
	}

	@Test
	void aContextThatIsGoneIsNoProblem() {
		windows.remove(64);
		assertNull(contexts.lower());
		assertNull(contexts.restore());
		assertEquals(Map.of(128, 2), windows);
	}

	@Test
	void theyAreOnlyLookedForAgainAfterOneIsGone() {
		assertTrue(contexts.allThere());
		contexts.lower();
		contexts.restore();
		assertTrue(contexts.allThere());
		windows.remove(64);
		assertFalse(contexts.allThere());
		// also once it is no longer in the list
		contexts.lower();
		assertFalse(contexts.allThere());
	}

	@Test
	void theyAreLoweredAgainTenTimesASecond() {
		long milli = 1_000_000;
		assertNull(contexts.keepLowered(5 * milli));
		assertEquals(Map.of(64, -7, 128, -7), windows);
		windows.put(64, 0);
		assertNull(contexts.keepLowered(104 * milli));
		assertEquals(0, windows.get(64));
		assertNull(contexts.keepLowered(105 * milli));
		assertEquals(Map.of(64, -7, 128, -7), windows);
		// and at once after they had their own again
		contexts.restore();
		assertNull(contexts.keepLowered(106 * milli));
		assertEquals(Map.of(64, -7, 128, -7), windows);
	}

	@Test
	void aRefusalIsReportedAndTheOthersAreStillChanged() {
		refused = 64;
		assertTrue(contexts.lower().contains("0xc000000d"));
		assertEquals(Map.of(64, 0, 128, -7), windows);
	}

	@Test
	void withoutAnyContextThereIsNothingToLower() {
		windows.clear();
		assertTrue(contexts.lower().contains("no GPU context"));
	}
}
