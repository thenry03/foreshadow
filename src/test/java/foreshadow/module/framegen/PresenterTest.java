package foreshadow.module.framegen;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;

import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

/** The thread itself, with a graphics card that is always done at once. */
class PresenterTest {
	private static final long SLOT_NANOS = 2_000_000;

	private static final class FakePresenter extends Presenter {
		final List<Long> shown = new CopyOnWriteArrayList<>();
		final List<Long> shownFirst = new CopyOnWriteArrayList<>();
		final List<Long> slots = new CopyOnWriteArrayList<>();
		final List<Integer> written = new CopyOnWriteArrayList<>();
		final List<String> calls = new CopyOnWriteArrayList<>();
		final CountDownLatch enough = new CountDownLatch(3);
		RuntimeException broken;
		boolean windowGone;
		long frame;

		FakePresenter() {
			super(SLOT_NANOS);
		}

		@Override
		protected void copy(CommandEncoderBackend encoder, GpuTexture picture, FrameHandover.Copy into) {
			into.drawn = ++frame;
			written.add(into.index);
		}

		@Override
		protected boolean isDrawn(long mark) {
			return true;
		}

		@Override
		protected boolean isShown(long mark) {
			return true;
		}

		@Override
		protected void attach() {
			calls.add("attach");
		}

		@Override
		protected boolean present(FrameHandover.Copy copy, long slotStart, boolean first) {
			if (broken != null) {
				throw broken;
			}
			shown.add(copy.drawn);
			slots.add(slotStart);
			if (first) {
				shownFirst.add(copy.drawn);
			}
			enough.countDown();
			if (windowGone) {
				outdate();
			}
			return true;
		}

		@Override
		protected void detach() {
			calls.add("detach");
		}

		@Override
		protected void free() {
			calls.add("free");
		}

		void frame() {
			copyFrame(null, null);
			handOver();
		}
	}

	@Test
	void aFrameIsShownAgainUntilTheGameTakesTheWindowBack() throws InterruptedException {
		FakePresenter presenter = new FakePresenter();
		presenter.start();
		presenter.frame();
		assertTrue(presenter.enough.await(5, TimeUnit.SECONDS));
		presenter.stop();
		int count = presenter.shown.size();
		assertEquals(List.of(1L), presenter.shown.stream().distinct().toList());
		assertEquals(List.of("attach", "detach", "free"), presenter.calls);
		Thread.sleep(20);
		assertEquals(count, presenter.shown.size());
		assertNull(presenter.failure());
	}

	@Test
	void everyFrameIsNewOnceAndEverySlotIsLater() throws InterruptedException {
		FakePresenter presenter = new FakePresenter();
		presenter.start();
		for (long frame = 1; frame <= 2 * FrameHandover.COPIES; frame++) {
			presenter.frame();
			for (int i = 0; i < 500 && !presenter.shown.contains(frame); i++) {
				Thread.sleep(1);
			}
		}
		Thread.sleep(20);
		presenter.stop();
		assertEquals(LongStream.rangeClosed(1, 2 * FrameHandover.COPIES).boxed().toList(), presenter.shownFirst);
		assertTrue(presenter.shown.size() > presenter.shownFirst.size());
		for (int i = 1; i < presenter.slots.size(); i++) {
			assertTrue(presenter.slots.get(i) - presenter.slots.get(i - 1) >= SLOT_NANOS);
		}
	}

	@Test
	void theFrameGoesIntoTheCopyReservedForIt() {
		FakePresenter presenter = new FakePresenter();
		int reserved = presenter.reserveCopy();
		presenter.frame();
		// nobody shows anything here, so the next frame needs another copy
		int next = presenter.reserveCopy();
		assertNotEquals(reserved, next);
		presenter.frame();
		assertEquals(List.of(reserved, next), presenter.written);
	}

	@Test
	void aReservedFrameThatIsNeverBlittedLosesNoCopy() {
		FakePresenter presenter = new FakePresenter();
		for (int i = 0; i < 2 * FrameHandover.COPIES; i++) {
			assertNotEquals(Presenter.NO_COPY, presenter.reserveCopy());
			// a present without a blit has nothing to hand over
			presenter.handOver();
		}
		for (int i = 0; i < FrameHandover.COPIES; i++) {
			presenter.frame();
		}
		assertEquals(FrameHandover.COPIES, presenter.written.stream().distinct().count());
		assertEquals(Presenter.NO_COPY, presenter.reserveCopy());
	}

	@Test
	void aFailureIsReportedAndTheGameDoesNotWaitForIt() {
		FakePresenter presenter = new FakePresenter();
		presenter.broken = new IllegalStateException("no more");
		presenter.start();
		for (int i = 0; i < 20; i++) {
			presenter.frame();
		}
		presenter.stop();
		assertEquals("java.lang.IllegalStateException: no more", presenter.failure());
		assertEquals(List.of("attach", "detach", "free"), presenter.calls);
	}

	@Test
	void nothingIsShownInAWindowThatHasChanged() throws InterruptedException {
		FakePresenter presenter = new FakePresenter();
		presenter.windowGone = true;
		presenter.start();
		assertFalse(presenter.outdated());
		presenter.frame();
		for (int i = 0; i < 500 && !presenter.outdated(); i++) {
			Thread.sleep(10);
		}
		assertTrue(presenter.outdated());
		presenter.stop();
		assertEquals(1, presenter.shown.size());
		assertNull(presenter.failure());
	}

	@Test
	void aProblemOfTheCopyEndsItToo() {
		FakePresenter presenter = new FakePresenter();
		presenter.start();
		presenter.fail("refused");
		presenter.frame();
		presenter.stop();
		assertEquals("refused", presenter.failure());
		assertEquals(List.of("attach", "detach", "free"), presenter.calls);
	}
}
