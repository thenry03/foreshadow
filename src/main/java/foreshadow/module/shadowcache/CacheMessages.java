package foreshadow.module.shadowcache;

import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * What the player is told about the shadow cache, and when. No Minecraft or Iris types: plain logic. Render thread.
 *
 * <p>The same problem is told once, also after joining another world. The player's own switch always gets an answer.
 */
final class CacheMessages {
	static final String NO_SHADOW_MAP = "The shader pack has no shadow map in this dimension.";
	static final String OTHER_CULLING = "The shader pack chooses in its own way what casts shadows.";
	static final String SHADOW_COMPUTE = "The shader pack runs more programs on its shadow map.";
	static final String SHADOW_DATA = "The shader pack stores other data while it draws its shadow map.";
	/** Usually the result of a changed option, whose name helps the player more. */
	private static final Set<String> OPTION_EFFECTS = Set.of(OTHER_CULLING, SHADOW_COMPUTE, SHADOW_DATA);

	private final String name;
	private final Consumer<String> tell;
	private final Consumer<String> warn;
	private final Consumer<String> log;

	/** Why the cache does not work now, as a sentence for the player, or null. */
	private String problem;
	/** The problem the chat told the player last, or null if the cache works as far as they know. */
	private String toldProblem;
	/** The player switched the cache on, and the next frame shows whether it works. */
	private boolean answerDue;
	/** The last text of {@link #warnOnce}, or null. */
	private String lastWarning;

	/**
	 * @param log gets the problem, or null for none, when it changed and the chat stays silent.
	 */
	CacheMessages(String name, Consumer<String> tell, Consumer<String> warn, Consumer<String> log) {
		this.name = name;
		this.tell = tell;
		this.warn = warn;
		this.log = log;
	}

	/**
	 * The one reason to show.
	 *
	 * @param pipelineProblem what is wrong with the shader pipeline, or null.
	 * @param problemNow what is wrong with the options or other mods, or null.
	 */
	static String reason(String pipelineProblem, String problemNow) {
		if (pipelineProblem == null || problemNow != null && OPTION_EFFECTS.contains(pipelineProblem)) {
			return problemNow;
		}
		return pipelineProblem;
	}

	String problem() {
		return problem;
	}

	void forgetProblem() {
		problem = null;
	}

	/**
	 * After {@link #onFrame}: something the player should know while the cache works.
	 *
	 * @param warning or null for nothing.
	 */
	void warnOnce(String warning) {
		if (warning != null && problem == null && !warning.equals(lastWarning)) {
			lastWarning = warning;
			warn.accept(warning);
		}
	}

	/**
	 * The player used the switch.
	 *
	 * @param failure why the cache is off until the game restarts, or null.
	 */
	void onSwitched(boolean on, String failure) {
		toldProblem = null;
		answerDue = on && failure == null;
		if (!on) {
			tell.accept(name + " is off.");
		} else if (failure != null) {
			tell.accept(name + " is off until you restart the game. " + failure);
		}
	}

	/**
	 * The answer to the switch while no frame can give it.
	 *
	 * @return null if the player has an answer already or the next frame gives it.
	 */
	String waiting(boolean shaderPackInUse) {
		if (!answerDue || shaderPackInUse) {
			return null;
		}
		answerDue = false;
		return name + " is on and waits for a shader pack.";
	}

	/**
	 * A frame with a shader pack, while the cache is switched on.
	 *
	 * @param problemNow why this frame cannot use the cache, or null.
	 */
	void onFrame(String problemNow) {
		if (answerDue) {
			answerDue = false;
			problem = problemNow;
			toldProblem = problemNow;
			tell.accept(name + (problemNow == null ? " is on." : " is off. " + problemNow));
			return;
		}
		if (Objects.equals(problemNow, problem)) {
			return;
		}
		problem = problemNow;
		if (problemNow == null && toldProblem != null) {
			tell.accept(name + " is on again.");
			toldProblem = null;
		} else if (problemNow == null || problemNow.equals(NO_SHADOW_MAP) || problemNow.equals(toldProblem)) {
			log.accept(problemNow);
		} else {
			warn.accept(name + " is off. " + problemNow);
			toldProblem = problemNow;
		}
	}
}
