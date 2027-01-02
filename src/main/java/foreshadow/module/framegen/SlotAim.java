package foreshadow.module.framegen;

/**
 * Where the picture of a slot must look: where the camera was one constant delay before that slot, and a little later.
 * New frames go through the same maths as repeated ones, so the picture moves evenly. Presenter thread.
 */
final class SlotAim {
	/** Every picture is aimed this much ahead, which takes as much off the delay of the mouse. */
	private static final long TRIM_NANOS = 6_000_000L;

	private final PresentDelay delay = new PresentDelay();
	private final CameraPath path;
	private final long slotNanos;
	private final long trimNanos;

	SlotAim(CameraPath path, long slotNanos) {
		this.path = path;
		this.slotNanos = slotNanos;
		trimNanos = Math.min(TRIM_NANOS, slotNanos);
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
		CameraPose wanted = path.at(slotStart - delay.at(slotStart) + trimNanos, slotNanos);
		if (wanted == null || wanted.segment() != captured.segment()) {
			return null;
		}
		return Reaim.of(captured, Reaim.withinReach(captured, wanted));
	}
}
