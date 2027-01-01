package foreshadow.module.shadowcache;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

/** The calls that reach Minecraft's graphics interface; whether the GPU does them right only shows in the game. */
class SavedGpuMapTest {
	private static final MapRegion MIDDLE = new MapRegion(100, 300);

	private final List<String> calls = new ArrayList<>();
	private final GpuTexture depth = texture("depth", GpuFormat.D32_FLOAT);
	private final GpuTexture color = texture("color", GpuFormat.RGBA8_UNORM);
	private int created;
	private final SavedGpuMap map = new SavedGpuMap(device());

	@Test
	void savesTheRegionAndPutsItBackInTheSamePlace() {
		map.save(List.of(depth, color), MIDDLE);
		assertEquals(List.of("create copy0 D32_FLOAT 300 x 300, usage 3", "create copy1 RGBA8_UNORM 300 x 300, usage 3",
				"copy depth 100,100 to copy0 0,0, 300 x 300", "copy color 100,100 to copy1 0,0, 300 x 300"), calls);
		calls.clear();
		map.restore();
		assertEquals(List.of("copy copy0 0,0 to depth 100,100, 300 x 300",
				"copy copy1 0,0 to color 100,100, 300 x 300"), calls);
	}

	@Test
	void usesItsTexturesAgain() {
		map.save(List.of(depth), MIDDLE);
		calls.clear();
		map.save(List.of(depth), MIDDLE);
		assertEquals(List.of("copy depth 100,100 to copy0 0,0, 300 x 300"), calls);
	}

	@Test
	void newTargetsOrAnotherRegionGetNewTextures() {
		map.save(List.of(depth), MIDDLE);
		calls.clear();
		map.save(List.of(depth), MapRegion.whole(512));
		assertEquals(List.of("close copy0", "create copy1 D32_FLOAT 512 x 512, usage 3",
				"copy depth 0,0 to copy1 0,0, 512 x 512"), calls);
		calls.clear();
		map.save(List.of(texture("other", GpuFormat.D32_FLOAT)), MapRegion.whole(512));
		assertEquals(List.of("close copy1", "create copy2 D32_FLOAT 512 x 512, usage 3",
				"copy other 0,0 to copy2 0,0, 512 x 512"), calls);
	}

	@Test
	void freesItsTexturesOnce() {
		map.save(List.of(depth), MIDDLE);
		assertEquals("1 textures of 300 x 300", map.describe());
		calls.clear();
		map.free();
		map.free();
		assertEquals(List.of("close copy0"), calls);
		assertEquals("no copy", map.describe());
	}

	private GpuDevice device() {
		CommandEncoder encoder = fake(CommandEncoder.class, (proxy, method, a) -> {
			assertEquals("copyTextureToTexture", method.getName());
			assertEquals(0, a[2], "mip level");
			// Minecraft's order: where to, then where from
			calls.add("copy " + a[0] + " " + a[5] + "," + a[6] + " to " + a[1] + " " + a[3] + "," + a[4] + ", " + a[7]
					+ " x " + a[8]);
			return null;
		});
		return fake(GpuDevice.class, (proxy, method, a) -> {
			if (method.getName().equals("createCommandEncoder")) {
				return encoder;
			}
			assertEquals("createTexture", method.getName());
			String name = "copy" + created++;
			calls.add("create " + name + " " + a[2] + " " + a[3] + " x " + a[4] + ", usage " + a[1]);
			return texture(name, (GpuFormat) a[2]);
		});
	}

	private GpuTexture texture(String name, GpuFormat format) {
		return fake(GpuTexture.class, (proxy, method, a) -> switch (method.getName()) {
			case "getFormat" -> format;
			case "toString" -> name;
			case "equals" -> proxy == a[0];
			case "hashCode" -> name.hashCode();
			case "close" -> {
				calls.add("close " + name);
				yield null;
			}
			default -> throw new AssertionError(method);
		});
	}

	private static <T> T fake(Class<T> type, InvocationHandler handler) {
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
	}
}
