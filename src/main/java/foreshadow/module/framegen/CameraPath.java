package foreshadow.module.framegen;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * The last poses of the game's camera and the line through them. The render thread adds a pose as soon as it knows
 * where its next frame is seen from, long before that frame is finished; the presenter thread asks where the camera was
 * at a moment between two of them. Plain maths.
 *
 * <p>A jump that no movement explains starts a new segment, and the poses before it are forgotten.
 */
final class CameraPath {
	/** Over 100 ms of frames at 160 fps. */
	private static final int KEPT = 18;
	/** Faster than an elytra with rockets (about 67 blocks/s), so only a teleport gets there. */
	private static final double MOST_BLOCKS_PER_SECOND = 80;
	/** On top of that, for the steps the game makes at once, such as stepping up a block. */
	private static final double MOST_BLOCKS_AT_ONCE = 0.75;
	/** No mouse turns further between two frames that anyone could follow. */
	private static final double MOST_DEGREES = 60;
	private static final long LONGEST_GAP_NANOS = 250_000_000L;
	private static final long LATELY_NANOS = 20_000_000L;
	private static final double NANOS_PER_SECOND = 1e9;

	private final Deque<CameraPose> poses = new ArrayDeque<>();
	private Object world;
	private int segment;

	/**
	 * Adds the newest pose.
	 *
	 * @param poseWorld the world it lies in, compared by identity.
	 * @return the pose with its segment.
	 */
	synchronized CameraPose add(Object poseWorld, CameraPose newest) {
		CameraPose last = poses.peekLast();
		if (last != null && (poseWorld != world || isCut(last, newest))) {
			clear();
		}
		CameraPose pose = new CameraPose(newest.nanos(), segment, newest.position(), newest.rotation(),
				newest.projection());
		world = poseWorld;
		poses.addLast(pose);
		if (poses.size() > KEPT) {
			poses.removeFirst();
		}
		return pose;
	}

	/** Forgets every pose; the next one lies behind a cut. */
	synchronized void clear() {
		segment++;
		poses.clear();
		world = null;
	}

	private static boolean isCut(CameraPose last, CameraPose pose) {
		long gap = pose.nanos() - last.nanos();
		return gap <= 0 || gap > LONGEST_GAP_NANOS
				|| last.blocksTo(pose) > MOST_BLOCKS_AT_ONCE + MOST_BLOCKS_PER_SECOND * gap / NANOS_PER_SECOND
				|| last.degreesTo(pose) > MOST_DEGREES;
	}

	/** How fast the camera has turned lately: one frame alone would follow every jerk of the mouse. */
	synchronized double degreesPerSecond() {
		CameraPose newest = poses.peekLast();
		for (var newestFirst = poses.descendingIterator(); newestFirst.hasNext();) {
			CameraPose pose = newestFirst.next();
			long nanos = newest.nanos() - pose.nanos();
			if (nanos >= LATELY_NANOS || nanos > 0 && pose == poses.peekFirst()) {
				return pose.degreesTo(newest) * NANOS_PER_SECOND / nanos;
			}
		}
		return 0;
	}

	/**
	 * Where the camera was at a moment.
	 *
	 * @param mostAheadNanos how far behind the newest pose the camera may be thought to go on as before; later moments
	 *     get the pose at that point.
	 * @return the pose, the oldest kept one for a moment before it, or null without any.
	 */
	synchronized CameraPose at(long nanos, long mostAheadNanos) {
		CameraPose later = null;
		CameraPose latest = null;
		for (var newestFirst = poses.descendingIterator(); newestFirst.hasNext();) {
			CameraPose pose = newestFirst.next();
			if (later == null) {
				later = pose;
				continue;
			}
			latest = latest == null ? later : latest;
			if (nanos >= pose.nanos()) {
				long moment = Math.min(nanos, latest.nanos() + mostAheadNanos);
				return pose.towards(later, (double) (moment - pose.nanos()) / (later.nanos() - pose.nanos()), moment);
			}
			later = pose;
		}
		return later;
	}
}
