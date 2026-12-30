package foreshadow.audit;

import java.util.function.Consumer;

/**
 * One mixin injection of the mod, as the hook audit sees it.
 *
 * <p>The mixin config plugin records whether Mixin really put the handler into the target ({@link #applyState()});
 * the handler counts its calls ({@link #hit()}) after its module's single on/off check, so a module that is off costs
 * nothing here. This class has no Minecraft types: the mixin plugin uses it while classes are still being loaded.
 */
public final class Hook {
	/**
	 * Whether Mixin applied the hook.
	 */
	public enum ApplyState {
		/** The target class has not been loaded yet, so Mixin has not run on it. */
		NOT_LOADED,
		/** The handler is merged into the target class and called from it. */
		APPLIED,
		/** The target class does not exist in this game. */
		MISSING_CLASS,
		/** The target class was transformed, but the handler is not called from it (method or point not found). */
		MISSING_INJECTION
	}

	/**
	 * When the hook's code path should run, for the silence check.
	 */
	public enum Expectation {
		/** Runs in every frame in which a world is shown (no menu, not paused, HUD visible). */
		EVERY_FRAME,
		/** Runs only when there is work, for example chunk uploads: silence is normal. */
		SOMETIMES
	}

	private static volatile Consumer<Hook> lateResultListener;

	private final String id;
	private final String mixinClass;
	private final String targetClass;
	private final String targetMethod;
	private final String targetDescriptor;
	private final String handlerName;
	private final Expectation expectation;

	private volatile ApplyState applyState = ApplyState.NOT_LOADED;
	private long calls;

	/**
	 * Declares a hook.
	 *
	 * @param id short name used in logs, for example {@code shadowCache.begin}.
	 * @param mixinClass fully qualified name of the mixin class holding the handler.
	 * @param targetClass fully qualified (dotted) name of the target class.
	 * @param targetMethod name of the target method.
	 * @param targetDescriptor JVM descriptor of the target method.
	 * @param handlerName name of the handler method in the mixin class.
	 * @param expectation whether silence means the hook is broken.
	 */
	public Hook(String id, String mixinClass, String targetClass, String targetMethod, String targetDescriptor,
			String handlerName, Expectation expectation) {
		this.id = id;
		this.mixinClass = mixinClass;
		this.targetClass = targetClass;
		this.targetMethod = targetMethod;
		this.targetDescriptor = targetDescriptor;
		this.handlerName = handlerName;
		this.expectation = expectation;
	}

	/**
	 * Sets the listener told about apply results that arrive after start-up (classes loaded late).
	 */
	public static void setLateResultListener(Consumer<Hook> listener) {
		lateResultListener = listener;
	}

	/**
	 * Counts one call of the handler. Render thread only.
	 */
	public void hit() {
		calls++;
	}

	public long calls() {
		return calls;
	}

	/**
	 * Records what the mixin plugin found after Mixin transformed the target class.
	 */
	public void recordApplyState(ApplyState state) {
		applyState = state;
		Consumer<Hook> listener = lateResultListener;
		if (listener != null) {
			listener.accept(this);
		}
	}

	/**
	 * Marks the target class as missing, if Mixin never saw it.
	 */
	public void markClassMissing() {
		if (applyState == ApplyState.NOT_LOADED) {
			applyState = ApplyState.MISSING_CLASS;
		}
	}

	public ApplyState applyState() {
		return applyState;
	}

	public boolean isMissing() {
		ApplyState state = applyState;
		return state == ApplyState.MISSING_CLASS || state == ApplyState.MISSING_INJECTION;
	}

	public String id() {
		return id;
	}

	public String mixinClass() {
		return mixinClass;
	}

	public String targetClass() {
		return targetClass;
	}

	public String targetMethod() {
		return targetMethod;
	}

	public String targetDescriptor() {
		return targetDescriptor;
	}

	public String handlerName() {
		return handlerName;
	}

	public Expectation expectation() {
		return expectation;
	}

	/**
	 * Returns the target as {@code Class.method(descriptor)}, for messages.
	 */
	public String describeTarget() {
		return targetClass + "." + targetMethod + targetDescriptor;
	}
}
