package foreshadow.mixin;

import java.util.Map;

import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.client.gui.components.debug.DebugScreenEntryList;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.resources.ResourceKey;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import foreshadow.DebugEntry;

/** F3: and shows them, until the player decides otherwise in the game's options for that screen. */
@Mixin(DebugScreenEntryList.class)
public abstract class DebugScreenEntryListMixin {
	@Shadow
	@Final
	private Map<ResourceKey<DebugScreenEntry>, DebugScreenEntryStatus> allStatuses;

	@Inject(method = "rebuildCurrentList()V", at = @At("HEAD"), require = 0)
	private void foreshadow$debugEntryShown(CallbackInfo callback) {
		allStatuses.putIfAbsent(DebugEntry.KEY, DebugScreenEntryStatus.IN_OVERLAY);
	}
}
