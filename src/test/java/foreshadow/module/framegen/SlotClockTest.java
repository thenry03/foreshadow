package foreshadow.module.framegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class SlotClockTest {
	private static final long SLOT = 100;

	@Test
	void slotsFollowEachOtherEvenlyHoweverEarlyTheThreadAsks() {
		SlotClock clock = new SlotClock(SLOT);
		assertEquals(1000, clock.next(1000));
		assertEquals(1100, clock.next(1010));
		assertEquals(1200, clock.next(1199));
	}

	@Test
	void afterALateFrameTheNextSlotsCountFromThere() {
		SlotClock clock = new SlotClock(SLOT);
		clock.next(1000);
		assertEquals(1250, clock.next(1250));
		assertEquals(1350, clock.next(1260));
	}

	@Test
	void aSlotIsALittleLongerThanOneRefreshOfTheScreen() {
		for (double hertz : new double[] { 60, 144, 165, 240 }) {
			double refreshNanos = 1e9 / hertz;
			long slot = SlotClock.slotNanos(hertz);
			assertTrue(slot > refreshNanos && slot < refreshNanos * 1.05, hertz + " Hz: " + slot);
		}
	}

	@Test
	void anUnknownScreenCountsAs60Hertz() {
		assertEquals(SlotClock.slotNanos(60), SlotClock.slotNanos(0));
	}
}
