package foreshadow.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class HookAuditPluginTest {
	@Test
	void theHooksOfTheExperimentAreOnlyAppliedOnRequest() {
		for (Hook hook : HookCatalog.ALL) {
			assertEquals(!HookCatalog.FRAME_GEN.contains(hook), HookAuditPlugin.isWanted(hook.mixinClass(), false),
					hook.mixinClass());
			assertEquals(true, HookAuditPlugin.isWanted(hook.mixinClass(), true));
		}
	}
}
