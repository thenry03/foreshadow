package foreshadow.audit;

import java.util.HashSet;
import java.util.Set;

import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Decides from the transformed bytecode whether a hook's injection really happened.
 *
 * <p>With {@code require = 0} Mixin skips an injection whose target method or point it cannot find, without an
 * error. Mixin copies the handler into the target class under a decorated name that ends with the handler's own name
 * (for example {@code handler$zza000$foreshadow$shadowCacheBegin}) and calls it from the injection point. The hook
 * counts as applied only if some method of the target class calls that copy. Any method is accepted, not only the
 * target, because another mod may wrap the target and move its body.
 */
public final class HookScanner {
	private HookScanner() {
	}

	/**
	 * Returns {@link Hook.ApplyState#APPLIED} or {@link Hook.ApplyState#MISSING_INJECTION}.
	 */
	public static Hook.ApplyState scan(ClassNode targetClass, String handlerName) {
		Set<String> mergedHandlers = new HashSet<>();
		String suffix = "$" + handlerName;
		for (MethodNode method : targetClass.methods) {
			if (method.name.equals(handlerName) || method.name.endsWith(suffix)) {
				mergedHandlers.add(method.name);
			}
		}
		if (mergedHandlers.isEmpty()) {
			return Hook.ApplyState.MISSING_INJECTION;
		}
		for (MethodNode method : targetClass.methods) {
			if (method.instructions == null || mergedHandlers.contains(method.name)) {
				continue;
			}
			for (AbstractInsnNode instruction : method.instructions) {
				if (instruction instanceof MethodInsnNode call && call.owner.equals(targetClass.name)
						&& mergedHandlers.contains(call.name)) {
					return Hook.ApplyState.APPLIED;
				}
			}
		}
		return Hook.ApplyState.MISSING_INJECTION;
	}
}
