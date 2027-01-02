package foreshadow.module.framegen;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.function.BooleanSupplier;
import java.util.function.LongPredicate;

/**
 * Hands finished frames from the render thread to the presenter thread: which copy may be written, which one is the
 * newest, and which one the presenter is using. Nothing of OpenGL or Vulkan here: a moment of the GPU's work is a number,
 * its mark, and the caller knows whether it has passed.
 */
final class FrameHandover {
	/** One to write, one that is shown, one that waits, and two that the GPU may still be reading. */
	static final int COPIES = 5;
	private static final long WAIT_MILLIS = 1;

	/** One copy of a frame. */
	static final class Copy {
		/** Which texture it is. */
		final int index;
		/** When the game began the frame, {@code System.nanoTime}, or 0 if that is not known. Set by the render thread. */
		long begun;
		/** The mark at which the GPU has drawn and copied the frame. Set by the render thread. */
		long drawn;
		/** The mark at which it has finished the last present of it, or 0. Set by the presenter thread. */
		long shown;
		/** Whether the frame has been shown before. Set by the presenter thread. */
		boolean presented;

		Copy(int index) {
			this.index = index;
		}
	}

	private final Copy[] copies = new Copy[COPIES];
	/** Handed over and not yet taken, oldest first. */
	private final Deque<Copy> waiting = new ArrayDeque<>();
	private Copy writing;
	private Copy newest;
	private Copy reading;
	private long skipped;

	FrameHandover() {
		for (int i = 0; i < COPIES; i++) {
			copies[i] = new Copy(i);
		}
	}

	/**
	 * Takes a copy to write, or null if all of them are still needed. One taken before and never handed over is given back
	 * first. Render thread.
	 *
	 * @param presentDone whether the GPU has passed a mark of a present.
	 */
	synchronized Copy beginWrite(LongPredicate presentDone) {
		writing = null;
		for (Copy copy : copies) {
			if (copy != newest && copy != reading && !waiting.contains(copy) && presentDone.test(copy.shown)) {
				writing = copy;
				break;
			}
		}
		return writing;
	}

	/** Gives the copy being written to the presenter, which shows it once the GPU has drawn it. Render thread. */
	synchronized void handOver() {
		writing.presented = false;
		waiting.addLast(writing);
		writing = null;
	}

	/**
	 * Waits while more than one drawn frame is left to show: the game would only draw frames that nobody sees. Render
	 * thread.
	 *
	 * @param drawn whether the GPU has passed a mark of a copy.
	 * @param stillOn asked every millisecond; false ends the wait.
	 * @return false if it took too long.
	 */
	synchronized boolean awaitRoom(LongPredicate drawn, BooleanSupplier stillOn, long timeoutNanos) {
		long start = System.nanoTime();
		while (waiting.stream().filter(copy -> drawn.test(copy.drawn)).count() > 1 && stillOn.getAsBoolean()) {
			if (System.nanoTime() - start > timeoutNanos) {
				return false;
			}
			try {
				wait(WAIT_MILLIS);
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				return false;
			}
		}
		return true;
	}

	/**
	 * Takes the newest frame the GPU has drawn, or the last one shown if there is no newer one, or null. Presenter
	 * thread; ends with {@link #release()}.
	 *
	 * @param drawn whether the GPU has passed a mark of a copy.
	 */
	synchronized Copy takeNewest(LongPredicate drawn) {
		Iterator<Copy> newestFirst = waiting.descendingIterator();
		while (newestFirst.hasNext()) {
			Copy copy = newestFirst.next();
			if (drawn.test(copy.drawn)) {
				while (waiting.removeFirst() != copy) {
					skipped++;
				}
				newest = copy;
				notifyAll();
				break;
			}
		}
		reading = newest;
		return reading;
	}

	synchronized void release() {
		reading = null;
	}

	/** Frames that were drawn and never shown. */
	synchronized long skipped() {
		return skipped;
	}
}
