package foreshadow;

import java.util.Map;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import foreshadow.audit.Hook;
import foreshadow.audit.HookAudit;
import foreshadow.audit.HookAuditPlugin;
import foreshadow.audit.HookCatalog;
import foreshadow.check.SupportedVersions;
import foreshadow.module.Module;
import foreshadow.module.ModuleRegistry;
import foreshadow.module.framegen.FrameGenModule;
import foreshadow.module.shadowcache.ShadowCacheModule;

/**
 * Client entry point. With unsupported versions it only says so, and touches no class of Iris or Sodium. Any failure
 * here is logged and leaves every feature off: never a crash.
 */
public final class ForeshadowClient implements ClientModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger(Foreshadow.MOD_ID);
	private static final String SHADOW_CACHE_KEY = "key.foreshadow.shadow_cache";

	private static final String FRAME_GENERATION_KEY = "key.foreshadow.frame_generation";

	private static KeyMapping shadowCacheKey;
	private static KeyMapping frameGenerationKey;

	@Override
	public void onInitializeClient() {
		ClientTickEvents.END_CLIENT_TICK.register(client -> ChatNotices.INSTANCE.flush());
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(ClientCommands
				.literal(Foreshadow.MOD_ID).executes(command -> status(command.getSource()))));
		String problem = SupportedVersions.problem();
		if (problem != null) {
			Foreshadow.setUnsupported(problem);
			ChatNotices.INSTANCE.warn("Foreshadow is off. " + problem);
			return;
		}
		try {
			start();
		} catch (RuntimeException | LinkageError failure) {
			LOGGER.error(Foreshadow.LOG_PREFIX + "start failed", failure);
			String reason = "It couldn't start (" + failure.getClass().getSimpleName() + "). The log has the details.";
			Foreshadow.setUnsupported(reason);
			ChatNotices.INSTANCE.warn("Foreshadow is off. " + reason);
		}
	}

	private static void start() {
		Settings settings = new Settings(FabricLoader.getInstance().getConfigDir().resolve(Settings.FILE_NAME),
				Map.of(ShadowCacheModule.ID, true, FrameGenModule.ID, false));
		if (settings.problem() != null) {
			ChatNotices.INSTANCE.warn(settings.problem());
		}
		ModuleRegistry registry = new ModuleRegistry(HookCatalog.AUDIT_CLOCK, ChatNotices.INSTANCE);
		registry.register(ShadowCacheModule.INSTANCE);
		registry.register(FrameGenModule.INSTANCE);
		registry.modules().forEach(module -> registry.setEnabled(module.id(), settings.enabled(module.id())));
		Foreshadow.install(registry, settings);
		Hook.setLateResultListener(registry::onLateApplyResult);
		HookAudit.install(registry);
		KeyMapping.Category keys = KeyMapping.Category
				.register(Identifier.fromNamespaceAndPath(Foreshadow.MOD_ID, "main"));
		shadowCacheKey = unboundKey(SHADOW_CACHE_KEY, keys);
		frameGenerationKey = unboundKey(FRAME_GENERATION_KEY, keys);
		ClientLifecycleEvents.CLIENT_STARTED.register(ForeshadowClient::onClientStarted);
		ClientTickEvents.END_CLIENT_TICK.register(ForeshadowClient::onClientTick);
		// the event may come from the network thread
		ClientPlayConnectionEvents.DISCONNECT
				.register((handler, client) -> client.execute(ShadowCacheModule.INSTANCE::reset));
	}

	private static KeyMapping unboundKey(String name, KeyMapping.Category category) {
		return KeyMappingHelper.registerKeyMapping(new KeyMapping(name, InputConstants.Type.KEYBOARD,
				InputConstants.UNKNOWN.getValue(), category));
	}

	private static void onClientStarted(Minecraft minecraft) {
		ModuleRegistry registry = Foreshadow.registry();
		ShadowCacheModule.INSTANCE.checkEnvironment();
		ClassLoader loader = HookAuditPlugin.class.getClassLoader();
		registry.runStartupAudit(className -> loader.getResource(className.replace('.', '/') + ".class") != null);
		registry.statusLines().forEach(line -> LOGGER.info(Foreshadow.LOG_PREFIX + line));
	}

	private static void onClientTick(Minecraft minecraft) {
		switchWith(shadowCacheKey, ShadowCacheModule.INSTANCE);
		switchWith(frameGenerationKey, FrameGenModule.INSTANCE);
	}

	private static void switchWith(KeyMapping key, Module module) {
		while (key.consumeClick()) {
			// after a failure that can be tried again, the first press does that
			boolean retry = module.failureReason() != null && !module.failurePermanent();
			Foreshadow.setWanted(module.id(), retry || !Foreshadow.wanted(module.id()));
		}
	}

	private static int status(FabricClientCommandSource source) {
		if (Foreshadow.unsupported() != null) {
			source.sendFeedback(Component.literal("Foreshadow is off. " + Foreshadow.unsupported()));
			return 0;
		}
		source.sendFeedback(Component.literal(ShadowCacheModule.INSTANCE.status()));
		ShadowCacheModule.INSTANCE.details().forEach(line -> source.sendFeedback(Component.literal(line)));
		source.sendFeedback(Component.literal(FrameGenModule.INSTANCE.status()));
		FrameGenModule.INSTANCE.details().forEach(line -> source.sendFeedback(Component.literal(line)));
		return 1;
	}
}
