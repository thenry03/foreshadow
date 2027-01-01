package foreshadow.module.shadowcache;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class ShadowProgramsTest {
	@Test
	void aProgramThatOnlyDrawsStoresNothing() {
		assertFalse(ShadowPrograms.storesData("""
				uniform sampler2D tex;
				vec4 imageColor(vec2 buffer) { return texture(tex, buffer); }
				void main() { gl_FragData[0] = imageColor(vec2(0)); }
				"""));
	}

	@Test
	void writingToAnImageIsFound() {
		assertTrue(ShadowPrograms.storesData("void main() { imageStore(voxels, ivec3(0), uvec4(1)); }"));
		assertTrue(ShadowPrograms.storesData("void main() { imageAtomicMax (voxels, ivec3(0), 1u); }"));
	}

	@Test
	void aBufferIsFound() {
		assertTrue(ShadowPrograms.storesData("layout(std430, binding = 0) buffer Data {\n\tuint count;\n} data;"));
		assertTrue(ShadowPrograms.storesData("layout(std430) restrict buffer Data\n{ uint count; };"));
	}

	/** Iris keeps the comments of the shader. */
	@Test
	void commentsDoNotCount() {
		assertFalse(ShadowPrograms.storesData("// imageStore(voxels, a, b);\n/* buffer Data {\n imageStore( */ void main() {}"));
		assertTrue(ShadowPrograms.storesData("/* a */ imageStore(voxels, a, b); /* b */"));
	}
}
