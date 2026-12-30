package foreshadow.audit;

/**
 * Counts the frames in which a hook should have run but did not.
 *
 * <p>Only eligible frames count (a world shown, no menu, not paused, HUD visible, module on). Ineligible frames neither
 * count nor reset, so opening a menu does not hide a broken hook and does not trip a working one. Any call resets.
 */
public final class SilenceCounter {
	private final int limitFrames;
	private long lastCalls;
	private int silentFrames;

	/**
	 * @param limitFrames eligible frames without a call after which the hook counts as silent.
	 */
	public SilenceCounter(int limitFrames) {
		if (limitFrames < 1) {
			throw new IllegalArgumentException("limitFrames must be at least 1");
		}
		this.limitFrames = limitFrames;
	}

	/**
	 * Observes one finished frame.
	 *
	 * @param eligible whether the hook's code path should have run in that frame.
	 * @param calls the hook's call counter after that frame.
	 * @return true once the hook has been silent for the limit.
	 */
	public boolean observe(boolean eligible, long calls) {
		if (calls != lastCalls) {
			lastCalls = calls;
			silentFrames = 0;
			return false;
		}
		if (eligible && silentFrames < limitFrames) {
			silentFrames++;
		}
		return silentFrames >= limitFrames;
	}

	/**
	 * Starts counting afresh from the current call count, for example when a module is switched back on.
	 */
	public void reset(long calls) {
		lastCalls = calls;
		silentFrames = 0;
	}

	public int silentFrames() {
		return silentFrames;
	}
}
