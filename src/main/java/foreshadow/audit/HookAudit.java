package foreshadow.audit;

import net.minecraft.client.Minecraft;

import foreshadow.module.ModuleRegistry;

/**
 * Minecraft side of the hook audit: decides per frame whether a world was shown and feeds the registry.
 */
public final class HookAudit {
	private static volatile ModuleRegistry registry;
	private static boolean previousWorldFrame;

	private HookAudit() {
	}

	public static void install(ModuleRegistry moduleRegistry) {
		registry = moduleRegistry;
	}

	/**
	 * Called by the audit clock at the start of every frame while a module is active. Judges the frame that just
	 * ended with the state seen at its start.
	 */
	public static void onFrame(Minecraft minecraft) {
		ModuleRegistry current = registry;
		if (current == null) {
			return;
		}
		HookCatalog.AUDIT_CLOCK.hit();
		current.observeFrame(previousWorldFrame);
		previousWorldFrame = isWorldFrame(minecraft);
	}

	/**
	 * A frame in which every per-frame hook should run: a world with a player, no screen open, not paused, the HUD
	 * visible and the window not minimised.
	 */
	private static boolean isWorldFrame(Minecraft minecraft) {
		return minecraft.level != null && minecraft.player != null && minecraft.gui.screen() == null
				&& !minecraft.isPaused() && !minecraft.gui.hud.isHidden() && !minecraft.getWindow().isIconified();
	}
}
