package foreshadow.module.framegen;

/**
 * Where the picture of a slot must look: where the camera was one constant delay before that slot, and a little later.
 * New frames go through the same maths as repeated ones, so the picture moves evenly. Presenter thread.
 */
final class SlotAim {
	/** Every picture is aimed this much ahead, which takes as much off the delay of the mouse. */
	private static final long TRIM_NANOS = 6_000_000L;
	/**
	 * But what comes into view at the screen's edge is in no frame yet, and the further ahead, the wider that is. So a
	 * turn faster than the first is aimed less far ahead, and one as fast as the second not at all.
	 */
	private static final double FAST_DEGREES_PER_SECOND = 180;
	private static final double FASTEST_DEGREES_PER_SECOND = 360;
	/** Of the time that passes: by so much the camera seems slower or faster meanwhile. */
	private static final double MOST_CHANGE = 0.12;

	private final PresentDelay delay = new PresentDelay();
	private final CameraPath path;
	private final long slotNanos;
	private final long trimNanos;
	private long aheadNanos;
	private long lastSlotNanos;

	SlotAim(CameraPath path, long slotNanos) {
		this.path = path;
		this.slotNanos = slotNanos;
		trimNanos = Math.min(TRIM_NANOS, slotNanos);
		aheadNanos = trimNanos;
	}

	/** How far ahead to aim in a slot, later than the one asked for before. */
	long ahead(long slotStart) {
		double tooFast = (path.degreesPerSecond() - FAST_DEGREES_PER_SECOND)
				/ (FASTEST_DEGREES_PER_SECOND - FAST_DEGREES_PER_SECOND);
		long wanted = Math.round(trimNanos * (1 - Math.clamp(tooFast, 0, 1)));
		long most = Math.round((slotStart - lastSlotNanos) * MOST_CHANGE);
		aheadNanos += Math.clamp(wanted - aheadNanos, -most, most);
		lastSlotNanos = slotStart;
		return aheadNanos;
	}

	/**
	 * @param captured the pose of the frame that will be shown.
	 * @param slotStart when the slot starts, {@code System.nanoTime}.
	 * @param first whether this is the first showing of that frame.
	 * @return null if the frame must be shown as it is: it lies behind a cut, or the delay or the camera is not known.
	 */
	Reaim aim(CameraPose captured, long slotStart, boolean first) {
		if (first) {
			delay.shown(captured.nanos(), slotStart);
		}
		if (!delay.isKnown()) {
			return null;
		}
		CameraPose wanted = path.at(slotStart - delay.at(slotStart) + ahead(slotStart), slotNanos);
		if (wanted == null || wanted.segment() != captured.segment()) {
			return null;
		}
		return Reaim.of(captured, Reaim.withinReach(captured, wanted));
	}
}
