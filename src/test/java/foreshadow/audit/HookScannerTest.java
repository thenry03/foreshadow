package foreshadow.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

class HookScannerTest {
	private static final String OWNER = "net/example/Target";
	private static final String HANDLER = "foreshadow$shadowCacheBegin";
	private static final String MERGED_HANDLER = "handler$zza000$foreshadow$shadowCacheBegin";

	private static ClassNode targetWith(String handlerName, boolean called) {
		ClassNode node = new ClassNode();
		node.name = OWNER;
		MethodNode target = new MethodNode(Opcodes.ACC_PRIVATE, "runTick", "(Z)V", null, null);
		if (called) {
			target.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, OWNER, handlerName,
					"(ZLorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", false));
		}
		target.instructions.add(new InsnNode(Opcodes.RETURN));
		node.methods.add(target);
		if (handlerName != null) {
			MethodNode handler = new MethodNode(Opcodes.ACC_PRIVATE, handlerName,
					"(ZLorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", null, null);
			handler.instructions.add(new InsnNode(Opcodes.RETURN));
			node.methods.add(handler);
		}
		return node;
	}

	@Test
	void aCalledMergedHandlerIsApplied() {
		assertEquals(Hook.ApplyState.APPLIED, HookScanner.scan(targetWith(MERGED_HANDLER, true), HANDLER));
		assertEquals(Hook.ApplyState.APPLIED, HookScanner.scan(targetWith(HANDLER, true), HANDLER));
	}

	@Test
	void aMergedHandlerNobodyCallsIsMissing() {
		assertEquals(Hook.ApplyState.MISSING_INJECTION, HookScanner.scan(targetWith(MERGED_HANDLER, false), HANDLER));
	}

	@Test
	void noHandlerIsMissing() {
		assertEquals(Hook.ApplyState.MISSING_INJECTION, HookScanner.scan(targetWith(null, false), HANDLER));
	}

	@Test
	void anotherHandlerWithASimilarNameDoesNotCount() {
		ClassNode node = targetWith("handler$zza000$foreshadow$shadowCacheBeginOther", true);
		assertEquals(Hook.ApplyState.MISSING_INJECTION, HookScanner.scan(node, HANDLER));
	}
}
