package foreshadow;

import foreshadow.module.ModuleRegistry;

/**
 * Shared state of the mod. The registry and the settings stay null in an unsupported setup and before initialisation.
 */
public final class Foreshadow {
	public static final String MOD_ID = "foreshadow";
	public static final String NAME = "Foreshadow";
	public static final String LOG_PREFIX = "[" + MOD_ID + "] ";

	private static volatile ModuleRegistry registry;
	private static volatile Settings settings;
	private static volatile String unsupported;

	private Foreshadow() {
	}

	public static ModuleRegistry registry() {
		return registry;
	}

	/** Why nothing of the mod runs in this setup, or null. */
	public static String unsupported() {
		return unsupported;
	}

	static void install(ModuleRegistry newRegistry, Settings newSettings) {
		registry = newRegistry;
		settings = newSettings;
	}

	static void setUnsupported(String reason) {
		unsupported = reason;
	}

	/** Whether the player wants a feature, whatever keeps it from running. */
	public static boolean wanted(String moduleId) {
		Settings current = settings;
		return current != null && current.enabled(moduleId);
	}

	/**
	 * Switches a feature at once, tells the player and saves the choice.
	 */
	public static void setWanted(String moduleId, boolean value) {
		Settings current = settings;
		ModuleRegistry modules = registry;
		if (current == null || modules == null) {
			return;
		}
		modules.setEnabled(moduleId, value);
		modules.find(moduleId).ifPresent(module -> module.onSwitched(value));
		String problem = current.set(moduleId, value);
		if (problem != null) {
			ChatNotices.INSTANCE.warn(problem);
		}
	}
}
