package foreshadow.module;

/**
 * Where warnings for the player go: the log at once, and the chat once a world is joined.
 */
@FunctionalInterface
public interface NoticeSink {
	/**
	 * Reports a problem the player should see once.
	 */
	void warn(String message);
}
