package foreshadow;

import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import foreshadow.check.SupportedVersions;
import foreshadow.module.shadowcache.ShadowCacheModule;

/**
 * The mod's page in Sodium's video settings: one switch per feature, with its status in the tooltip. Sodium creates it
 * and calls it once, maybe before the mod itself has started.
 */
public final class SettingsPage implements ConfigEntryPoint {
	@Override
	public void registerConfigLate(ConfigBuilder builder) {
		builder.registerOwnModOptions().addPage(builder.createOptionPage()
				.setName(Component.translatable("foreshadow.settings.page"))
				.addOption(builder.createBooleanOption(Identifier.fromNamespaceAndPath(Foreshadow.MOD_ID, "shadow_cache"))
						.setName(Component.translatable("foreshadow.settings.shadow_cache"))
						.setTooltip(value -> tooltip("foreshadow.settings.shadow_cache.tooltip"))
						.setEnabled(SupportedVersions.problem() == null)
						.setDefaultValue(true)
						.setBinding(value -> Foreshadow.setWanted(ShadowCacheModule.ID, value),
								() -> Foreshadow.wanted(ShadowCacheModule.ID))
						// setWanted has already written the file
						.setStorageHandler(() -> {
						})));
	}

	private static Component tooltip(String key) {
		// with unsupported versions the module's class must not be loaded
		String status = Foreshadow.unsupported() != null
				? "Foreshadow is off. " + Foreshadow.unsupported()
				: ShadowCacheModule.INSTANCE.status();
		return Component.translatable(key).append(CommonComponents.NEW_LINE).append(CommonComponents.NEW_LINE)
				.append(Component.literal(status));
	}
}
