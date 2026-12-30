package foreshadow.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import foreshadow.audit.HookAudit;
import foreshadow.module.ModuleRegistry;

/**
 * Per-frame clock of the hook audit at {@code Minecraft.runTick(Z)V} HEAD. Does nothing while every module is off.
 */
@Mixin(Minecraft.class)
public abstract class AuditClockMixin {
	@Inject(method = "runTick(Z)V", at = @At("HEAD"), require = 0)
	private void foreshadow$auditClock(boolean renderLevel, CallbackInfo callback) {
		if (!ModuleRegistry.clockNeeded) {
			return;
		}
		HookAudit.onFrame((Minecraft) (Object) this);
	}
}
