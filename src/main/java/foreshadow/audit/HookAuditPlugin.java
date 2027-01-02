package foreshadow.audit;

import java.util.List;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import foreshadow.check.SupportedVersions;
import foreshadow.module.framegen.FrameGenSwitch;

/**
 * Mixin config plugin of {@code foreshadow.mixins.json}: after each of our mixins is applied, checks in the transformed
 * class which of its hooks really got injected. With versions the mod was not made for, no mixin is applied; those of the
 * frame generation experiment only for players who asked for it.
 */
public final class HookAuditPlugin implements IMixinConfigPlugin {
	private final boolean supported = SupportedVersions.problem() == null;

	@Override
	public void onLoad(String mixinPackage) {
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		return supported && isWanted(mixinClassName, FrameGenSwitch.REQUESTED);
	}

	static boolean isWanted(String mixinClassName, boolean frameGenRequested) {
		return frameGenRequested || !mixinClassName.startsWith(HookCatalog.FRAME_GEN_MIXINS);
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName,
			IMixinInfo mixinInfo) {
		String target = targetClassName.replace('/', '.');
		for (Hook hook : HookCatalog.ALL) {
			if (hook.mixinClass().equals(mixinClassName) && hook.targetClass().equals(target)) {
				hook.recordApplyState(HookScanner.scan(targetClass, hook.handlerName()));
			}
		}
	}
}
