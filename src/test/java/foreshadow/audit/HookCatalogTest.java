package foreshadow.audit;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.llamalad7.mixinextras.injector.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Checks that {@link HookCatalog}, {@code foreshadow.mixins.json} and the compiled mixins name the same hooks. The names
 * are plain strings, so without this a typo or a forgotten entry only shows in the game, as a module that is off. The
 * mixins are read as bytecode: a mixin class must never be loaded.
 */
class HookCatalogTest {
	private static final String MIXIN_CONFIG = "/foreshadow.mixins.json";
	private static final String CLASS_EXTENSION = ".class";
	private static final String MIXIN_DESCRIPTOR = Type.getDescriptor(Mixin.class);
	/** MixinExtras injects its wrap kinds only after {@link HookAuditPlugin} has scanned the class. */
	private static final Set<String> LATE_INJECTORS = Set.of("WrapOperation", "WrapMethod", "WrapWithCondition");

	/** One injected handler: the mixin and handler names, then the target as {@code Hook.describeTarget} writes it. */
	private record Handler(String mixinClass, String handlerName, String target) {
	}

	private static JsonObject mixinConfig() throws IOException {
		try (InputStream stream = HookCatalogTest.class.getResourceAsStream(MIXIN_CONFIG)) {
			assertNotNull(stream);
			return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
		}
	}

	/** The mixin classes the config lists, with their package. */
	private static List<String> configuredMixins() throws IOException {
		JsonObject config = mixinConfig();
		String prefix = config.get("package").getAsString() + ".";
		List<String> names = new ArrayList<>();
		for (JsonElement element : config.getAsJsonArray("client")) {
			names.add(prefix + element.getAsString());
		}
		return names;
	}

	private static ClassNode read(String className) throws IOException {
		return read(className, ClassReader.SKIP_CODE);
	}

	private static ClassNode read(String className, int options) throws IOException {
		String resource = "/" + className.replace('.', '/') + CLASS_EXTENSION;
		try (InputStream stream = HookCatalogTest.class.getResourceAsStream(resource)) {
			assertNotNull(stream, "no compiled class for " + className);
			ClassNode node = new ClassNode();
			new ClassReader(stream).accept(node, options);
			return node;
		}
	}

	private static Object valueOf(AnnotationNode annotation, String key) {
		List<Object> values = annotation.values == null ? List.of() : annotation.values;
		for (int i = 0; i < values.size(); i += 2) {
			if (values.get(i).equals(key)) {
				return values.get(i + 1);
			}
		}
		return null;
	}

	private static String targetClassOf(ClassNode mixin) {
		for (AnnotationNode annotation : mixin.invisibleAnnotations) {
			if (annotation.desc.equals(MIXIN_DESCRIPTOR)) {
				// a class that is not public is named, not referenced
				if (valueOf(annotation, "targets") instanceof List<?> names) {
					assertEquals(1, names.size(), mixin.name);
					return (String) names.get(0);
				}
				List<?> targets = (List<?>) valueOf(annotation, "value");
				assertEquals(1, targets.size(), mixin.name);
				return ((Type) targets.get(0)).getClassName();
			}
		}
		throw new AssertionError(mixin.name + " has no @Mixin");
	}

	/** By the simple name: MixinExtras has them in several packages. */
	private static boolean isLateInjector(String descriptor) {
		return LATE_INJECTORS.contains(descriptor.substring(descriptor.lastIndexOf('/') + 1, descriptor.length() - 1));
	}

	/** Every method of the configured mixins with an injector annotation (one that names target methods). */
	private static List<Handler> compiledHandlers() throws IOException {
		List<Handler> handlers = new ArrayList<>();
		for (String mixinName : configuredMixins()) {
			ClassNode mixin = read(mixinName);
			String targetClass = targetClassOf(mixin);
			for (MethodNode method : mixin.methods) {
				if (method.visibleAnnotations == null) {
					continue;
				}
				for (AnnotationNode annotation : method.visibleAnnotations) {
					if (!(valueOf(annotation, "method") instanceof List<?> targetMethods)) {
						continue;
					}
					assertEquals(1, targetMethods.size(), method.name);
					assertEquals(0, valueOf(annotation, "require"), method.name + " must not stop the game");
					assertFalse(isLateInjector(annotation.desc), method.name + " would be audited before it is injected");
					handlers.add(new Handler(mixinName, method.name, targetClass + "." + targetMethods.get(0)));
				}
			}
		}
		return handlers;
	}

	@Test
	void theCatalogHoldsExactlyTheHandlersOfTheConfiguredMixins() throws IOException {
		Set<String> compiled = new TreeSet<>();
		List<Handler> handlers = compiledHandlers();
		handlers.forEach(handler -> compiled.add(handler.toString()));
		Set<String> catalogued = new TreeSet<>();
		for (Hook hook : HookCatalog.ALL) {
			catalogued.add(new Handler(hook.mixinClass(), hook.handlerName(), hook.describeTarget()).toString());
		}
		assertTrue(handlers.size() > HookCatalog.SHADOW_CACHE.size(), "the mixins were read: " + handlers.size());
		assertEquals(compiled, catalogued);
		assertEquals(handlers.size(), HookCatalog.ALL.size(), "no hook twice");
	}

	/** The member an instruction calls or reads, as a mixin writes it, or null. */
	private static String memberOf(AbstractInsnNode instruction) {
		if (instruction instanceof MethodInsnNode call) {
			return "L" + call.owner + ";" + call.name + call.desc;
		}
		return instruction instanceof FieldInsnNode field ? "L" + field.owner + ";" + field.name + ":" + field.desc
				: null;
	}

	/**
	 * An injection that finds nothing is no error for Mixin, so a method that another version of Iris moved would only
	 * show in the game.
	 */
	@Test
	void everyInjectionPointIsInItsTargetMethod() throws IOException {
		int points = 0;
		for (String mixinName : configuredMixins()) {
			ClassNode mixin = read(mixinName);
			ClassNode target = read(targetClassOf(mixin), 0);
			for (MethodNode handler : mixin.methods) {
				for (AnnotationNode annotation : handler.visibleAnnotations == null ? List.<AnnotationNode>of()
						: handler.visibleAnnotations) {
					if (!(valueOf(annotation, "method") instanceof List<?> targetMethods)) {
						continue;
					}
					MethodNode method = target.methods.stream()
							.filter(candidate -> targetMethods.contains(candidate.name + candidate.desc)).findFirst()
							.orElseThrow(() -> new AssertionError(handler.name + " has no target method"));
					Object at = valueOf(annotation, "at");
					AnnotationNode point = (AnnotationNode) (at instanceof List<?> list ? list.get(0) : at);
					points++;
					if (valueOf(point, "target") instanceof String member) {
						long found = StreamSupport.stream(method.instructions.spliterator(), false)
								.filter(instruction -> member.equals(memberOf(instruction))
										&& (valueOf(point, "opcode") == null
												|| valueOf(point, "opcode").equals(instruction.getOpcode())))
								.count();
						int ordinal = valueOf(point, "ordinal") instanceof Integer number ? number : 0;
						assertTrue(found > ordinal, handler.name + " finds " + found + " times " + member);
					}
				}
			}
		}
		assertEquals(HookCatalog.ALL.size(), points);
	}

	@Test
	void everyLateInjectorIsCaughtAndNoOther() {
		for (Class<?> late : List.of(WrapOperation.class, WrapMethod.class, WrapWithCondition.class,
				com.llamalad7.mixinextras.injector.v2.WrapWithCondition.class)) {
			assertTrue(isLateInjector(Type.getDescriptor(late)), late.getName());
		}
		for (Class<?> usable : List.of(Inject.class, Redirect.class)) {
			assertFalse(isLateInjector(Type.getDescriptor(usable)), usable.getName());
		}
	}

	@Test
	void everyCompiledMixinIsInTheConfig() throws IOException, URISyntaxException {
		String first = "/" + configuredMixins().get(0).replace('.', '/') + CLASS_EXTENSION;
		Path directory = Path.of(HookCatalogTest.class.getResource(first).toURI()).getParent();
		Set<String> compiled = new TreeSet<>();
		try (Stream<Path> files = Files.list(directory)) {
			files.map(file -> file.getFileName().toString()).filter(name -> name.endsWith(CLASS_EXTENSION))
					.forEach(name -> compiled.add("foreshadow.mixin." + name.replace(CLASS_EXTENSION, "")));
		}
		assertEquals(compiled, new TreeSet<>(configuredMixins()));
	}

	@Test
	void everyHookConstantIsAuditedAndHasItsOwnNames() throws IllegalAccessException {
		Set<String> ids = new HashSet<>();
		Set<String> handlers = new HashSet<>();
		int constants = 0;
		for (Field field : HookCatalog.class.getFields()) {
			if (field.getType() != Hook.class) {
				continue;
			}
			constants++;
			Hook hook = (Hook) field.get(null);
			assertTrue(HookCatalog.ALL.contains(hook), field.getName() + " is in no module's list");
			assertTrue(ids.add(hook.id()), "id used twice: " + hook.id());
			// the scanner finds a handler by its name alone
			assertTrue(handlers.add(hook.handlerName()), "handler used twice: " + hook.handlerName());
		}
		assertEquals(HookCatalog.ALL.size(), constants);
	}
}
