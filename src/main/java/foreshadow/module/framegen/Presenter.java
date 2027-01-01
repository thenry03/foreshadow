package foreshadow.module.framegen;

import java.util.concurrent.TimeUnit;

import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import foreshadow.Foreshadow;

/**
 * Shows the newest finished frame at every slot of a {@link SlotClock}, from a thread of its own. While it lives, only it
 * shows anything in the window: the render thread copies its frames and hands them over. How that is done is different
 * with OpenGL and with Vulkan. Mistakes are exceptions; the first one on the presenter thread ends it.
 *
 * <p>A mark is a number that stands for a moment of the GPU's work.
 */
public abstract class Presenter {
	private static final Logger LOGGER = LoggerFactory.getLogger(Foreshadow.MOD_ID);
	private static final long ROOM_TIMEOUT_NANOS = TimeUnit.MILLISECONDS.toNanos(250);
	/** The end of a wait is spent watching the clock: a timer returns late. */
	private static final long SPIN_NANOS = TimeUnit.MILLISECONDS.toNanos(1);

	private final FrameHandover handover = new FrameHandover();
	private final Thread thread = new Thread(this::run, "foreshadow-presenter");
	private final long slotNanos;

	// Render thread
	private FrameHandover.Copy writing;
	private long frames;
	private long framesWithoutCopy;

	private volatile boolean stopping;
	private volatile boolean outdated;
	private volatile String failure;
	// Presenter thread; read by others only after its end
	private long presents;
	private long longestGapNanos;

	Presenter(long slotNanos) {
		this.slotNanos = slotNanos;
		thread.setDaemon(true);
		// as the game's render thread: a late wake-up is a late frame
		thread.setPriority(Thread.MAX_PRIORITY);
	}

	// Render thread

	/** Copies the finished frame and sets {@code into.drawn} to the mark at which the GPU has done that. */
	protected abstract void copy(CommandEncoderBackend encoder, GpuTexture frame, FrameHandover.Copy into);

	/** Frees everything, after the end of the presenter thread. */
	protected abstract void free();

	// Either thread

	/** Whether the GPU has passed a mark of {@link #copy}. */
	protected abstract boolean isDrawn(long mark);

	/** Whether the GPU has passed a mark of {@link #present}, or 0. */
	protected abstract boolean isShown(long mark);

	// Presenter thread

	protected abstract void attach();

	/**
	 * Shows a copy and sets {@code copy.shown} to the mark at which the GPU no longer needs it.
	 *
	 * @return whether it was shown.
	 */
	protected abstract boolean present(FrameHandover.Copy copy);

	/** Also after an {@link #attach()} that failed. */
	protected abstract void detach();

	/** The window needs new images, because its size has changed for example. */
	protected final void outdate() {
		outdated = true;
	}

	// Render thread

	final void start() {
		thread.start();
	}

	/** What went wrong, or null. */
	final String failure() {
		return failure;
	}

	final boolean outdated() {
		return outdated;
	}

	/** In place of the game's copy into the window. */
	final void copyFrame(CommandEncoderBackend encoder, GpuTexture frame) {
		frames++;
		writing = handover.beginWrite(this::isShown);
		if (writing == null) {
			framesWithoutCopy++;
		} else {
			copy(encoder, frame, writing);
		}
	}

	/** In place of the game's present, after its submission. */
	final void handOver() {
		if (writing == null) {
			return;
		}
		writing = null;
		handover.handOver();
		if (!handover.awaitRoom(this::isDrawn, () -> failure == null && !outdated, ROOM_TIMEOUT_NANOS)) {
			failure = "no frame was shown for " + TimeUnit.NANOSECONDS.toMillis(ROOM_TIMEOUT_NANOS) + " ms";
		}
	}

	/** Ends the thread and gives the window back to the game. */
	final void stop() {
		stopping = true;
		try {
			thread.join();
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
		}
		free();
	}

	/** After {@link #stop()}. */
	final String counts() {
		return frames + " frames drawn, " + presents + " shown, " + handover.skipped() + " skipped, "
				+ framesWithoutCopy + " without a copy, longest gap " + longestGapNanos / 1000 + " us";
	}

	// Presenter thread

	private void run() {
		try (PreciseSleep sleeper = new PreciseSleep()) {
			attach();
			showFrames(sleeper);
		} catch (RuntimeException | LinkageError exception) {
			LOGGER.error(Foreshadow.LOG_PREFIX + "the presenter thread stopped", exception);
			failure = exception.toString();
		} finally {
			detach();
		}
	}

	private void showFrames(PreciseSleep sleeper) {
		SlotClock clock = new SlotClock(slotNanos);
		long last = 0;
		while (!stopping && !outdated && failure == null) {
			long slot = clock.next(System.nanoTime());
			sleeper.sleep(slot - System.nanoTime() - SPIN_NANOS);
			while (System.nanoTime() < slot) {
				Thread.onSpinWait();
			}
			FrameHandover.Copy copy = handover.takeNewest(this::isDrawn);
			try {
				if (copy != null && present(copy)) {
					long now = System.nanoTime();
					longestGapNanos = last == 0 ? 0 : Math.max(longestGapNanos, now - last);
					last = now;
					presents++;
				}
			} finally {
				handover.release();
			}
		}
	}
}
