package foreshadow;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DebugEntryTest {
	@Test
	void aStatusBecomesOnOrOff() {
		assertEquals("ON", DebugEntry.onOrOff("Shadow cache: on"));
		assertEquals("ON, 66 % of the shadow maps reused",
				DebugEntry.onOrOff("Shadow cache: on, 66 % of the shadow maps reused"));
		assertEquals("OFF", DebugEntry.onOrOff("Frame generation: off"));
		assertEquals("OFF, waiting for a shader pack", DebugEntry.onOrOff("Frame generation: waiting for a shader pack"));
		// the reason may be long: F3 only says where it is
		assertEquals("OFF, /foreshadow says why",
				DebugEntry.onOrOff("Shadow cache: off. The shader pack has no shadow map in this dimension."));
	}
}
