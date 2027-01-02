package foreshadow.mixin;

import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import foreshadow.DebugEntry;

/** F3: the game knows the mod's lines. */
@Mixin(DebugScreenEntries.class)
public abstract class DebugScreenEntriesMixin {
	@Inject(method = "bootstrap(Lnet/minecraft/core/WritableRegistry;)V", at = @At("TAIL"), require = 0)
	private static void foreshadow$debugEntry(WritableRegistry<DebugScreenEntry> registry, CallbackInfo callback) {
		Registry.register(registry, DebugEntry.KEY, new DebugEntry());
	}
}
