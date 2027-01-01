package foreshadow.module.framegen;

import java.nio.FloatBuffer;
import java.util.Map;

import it.unimi.dsi.fastutil.ints.Int2IntArrayMap;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.Int2IntMaps;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import org.junit.jupiter.api.Test;

class ExtraQueueTest {
	private static final int GRAPHICS = 0;
	private static final int COMPUTE = 2;
	private final Int2IntMap asked = Int2IntMaps.unmodifiable(new Int2IntArrayMap(Map.of(GRAPHICS, 1, COMPUTE, 1)));

	@Test
	void oneMoreGraphicsQueueIsAskedForBehindTheGamesOwn() {
		ExtraQueue queue = ExtraQueue.behind(asked, GRAPHICS, 16);
		assertEquals(new ExtraQueue(GRAPHICS, 1), queue);
		assertEquals(Map.of(GRAPHICS, 2, COMPUTE, 1), queue.addedTo(asked));
	}

	@Test
	void aGraphicsCardWithoutASpareQueueGetsNone() {
		assertNull(ExtraQueue.behind(asked, GRAPHICS, 1));
	}

	@Test
	void onlyTheExtraQueueIsRaised() {
		ExtraQueue queue = new ExtraQueue(GRAPHICS, 1);
		FloatBuffer two = FloatBuffer.allocate(2);
		assertSame(two, queue.raisedIn(GRAPHICS, two));
		assertEquals(0, two.get(0));
		assertEquals(1, two.get(1));
		assertEquals(0, two.position());
		assertEquals(0, queue.raisedIn(COMPUTE, FloatBuffer.allocate(1)).get(0));
	}
}
