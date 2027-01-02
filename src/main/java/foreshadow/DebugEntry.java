package foreshadow;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.gui.components.debug.DebugGroup;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;

import foreshadow.module.framegen.FrameGenModule;
import foreshadow.module.shadowcache.ShadowCacheModule;

/** What the F3 screen says about the mod. The game makes it before the mod itself has started. */
public final class DebugEntry implements DebugScreenEntry {
	public static final ResourceKey<DebugScreenEntry> KEY = ResourceKey.create(ClientRegistries.DEBUG_SCREEN_ENTRY,
			Identifier.fromNamespaceAndPath(Foreshadow.MOD_ID, Foreshadow.MOD_ID));
	private static final DebugGroup GROUP = DebugGroup.Builder.titled(Foreshadow.NAME).build();

	@Override
	public void display(DebugScreenDisplayer displayer, Level level, LevelChunk clientChunk, LevelChunk serverChunk) {
		add(displayer, "Version", FabricLoader.getInstance().getModContainer(Foreshadow.MOD_ID).orElseThrow()
				.getMetadata().getVersion().getFriendlyString());
		if (Foreshadow.unsupported() != null || Foreshadow.registry() == null) {
			add(displayer, "Features", "OFF, /foreshadow says why");
			return;
		}
		add(displayer, "Shadow cache", onOrOff(ShadowCacheModule.INSTANCE.status()));
		add(displayer, "Frame generation", onOrOff(FrameGenModule.INSTANCE.status()));
		String frames = FrameGenModule.INSTANCE.framesPerSecond();
		if (frames != null) {
			add(displayer, "Frames per second", frames);
		}
	}

	private static void add(DebugScreenDisplayer displayer, String name, String value) {
		displayer.addFactToGroup(GROUP, name, fact -> fact.value(value));
	}

	/** @param status the line that the settings page shows: the name, then what is going on. */
	static String onOrOff(String status) {
		String state = status.substring(status.indexOf(": ") + 2);
		if (state.startsWith("on")) {
			return "ON" + state.substring(2);
		}
		if (state.startsWith("off")) {
			return state.equals("off") ? "OFF" : "OFF, /foreshadow says why";
		}
		return "OFF, " + state;
	}
}
