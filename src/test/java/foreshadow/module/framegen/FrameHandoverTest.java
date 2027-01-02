package foreshadow.module.framegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

/** The GPU is played by two counters: the last frame it has drawn and the last present it has finished. */
class FrameHandoverTest {
	private static final long TIMEOUT_NANOS = 20_000_000;

	private final FrameHandover handover = new FrameHandover();
	private long drawn;
	private long shown;

	private FrameHandover.Copy handOver(long frame) {
		FrameHandover.Copy copy = handover.beginWrite(value -> value <= shown);
		assertNotNull(copy);
		copy.drawn = frame;
		handover.handOver();
		return copy;
	}

	private FrameHandover.Copy take() {
		FrameHandover.Copy copy = handover.takeNewest(value -> value <= drawn);
		handover.release();
		return copy;
	}

	@Test
	void nothingIsShownBeforeTheGpuHasDrawnAFrame() {
		assertNull(take());
		handOver(1);
		assertNull(take());
	}

	@Test
	void theLastFrameIsRepeatedUntilANewerOneIsDrawn() {
		FrameHandover.Copy first = handOver(1);
		drawn = 1;
		assertSame(first, take());
		FrameHandover.Copy second = handOver(2);
		assertSame(first, take());
		drawn = 2;
		assertSame(second, take());
		assertEquals(0, handover.skipped());
	}

	@Test
	void anOlderFrameIsSkippedWhenANewerOneIsDrawn() {
		handOver(1);
		FrameHandover.Copy second = handOver(2);
		drawn = 2;
		assertSame(second, take());
		assertEquals(1, handover.skipped());
	}

	@Test
	void noCopyIsWrittenThatIsStillNeeded() {
		FrameHandover.Copy first = handOver(1);
		drawn = 1;
		assertSame(first, handover.takeNewest(value -> value <= drawn));
		first.shown = 1;
		FrameHandover.Copy second = handOver(2);
		assertNotSame(first, second);
		drawn = 2;
		handover.release();
		assertSame(second, take());
		// no longer the newest, but the GPU still reads it for its last present
		for (int i = 0; i < FrameHandover.COPIES - 2; i++) {
			assertNotSame(first, handOver(3 + i));
		}
		assertNull(handover.beginWrite(value -> value <= shown));
		shown = 1;
		assertSame(first, handover.beginWrite(value -> value <= shown));
	}

	@Test
	void aCopyThatIsNeverHandedOverIsNotLost() {
		handOver(1);
		drawn = 1;
		take();
		for (int i = 0; i < 2 * FrameHandover.COPIES; i++) {
			assertNotNull(handover.beginWrite(value -> value <= shown));
		}
		FrameHandover.Copy second = handOver(2);
		drawn = 2;
		assertSame(second, take());
	}

	@Test
	void aCopyIsNewAgainWhenItHoldsAnotherFrame() {
		FrameHandover.Copy first = handOver(1);
		first.presented = true;
		drawn = 1;
		take();
		assertTrue(first.presented);
		handOver(2);
		drawn = 2;
		take();
		assertSame(first, handOver(3));
		assertFalse(first.presented);
	}

	@Test
	void theGameWaitsOnlyWhileADrawnFrameIsLeftToShow() {
		handOver(1);
		handOver(2);
		assertTrue(handover.awaitRoom(value -> value <= drawn, () -> true, TIMEOUT_NANOS));
		drawn = 2;
		assertFalse(handover.awaitRoom(value -> value <= drawn, () -> true, TIMEOUT_NANOS));
		assertTrue(handover.awaitRoom(value -> value <= drawn, () -> false, TIMEOUT_NANOS));
		take();
		assertTrue(handover.awaitRoom(value -> value <= drawn, () -> true, TIMEOUT_NANOS));
	}
}
