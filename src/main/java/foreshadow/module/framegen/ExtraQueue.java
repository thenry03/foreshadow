package foreshadow.module.framegen;

import java.nio.FloatBuffer;

import it.unimi.dsi.fastutil.ints.Int2IntArrayMap;
import it.unimi.dsi.fastutil.ints.Int2IntMap;

/**
 * One more Vulkan queue than the game asks for, for the presenter thread alone: a compute queue, which can work while
 * the graphics queue draws. Minecraft asks for the lowest priority for its own queues, so this one can be above them.
 */
record ExtraQueue(int family, int index) {
	private static final float HIGHEST_PRIORITY = 1;

	/**
	 * @param asked how many queues of each family the game asks for.
	 * @param available how many the graphics card has in this family.
	 * @return the queue behind the game's own, or null if there is none left.
	 */
	static ExtraQueue behind(Int2IntMap asked, int family, int available) {
		int used = asked.get(family);
		return used < available ? new ExtraQueue(family, used) : null;
	}

	Int2IntMap addedTo(Int2IntMap asked) {
		Int2IntMap more = new Int2IntArrayMap(asked);
		more.put(family, index + 1);
		return more;
	}

	/** Raises this queue among the priorities of a family, if it is in that one. */
	FloatBuffer raisedIn(int ofFamily, FloatBuffer priorities) {
		return ofFamily == family ? priorities.put(index, HIGHEST_PRIORITY) : priorities;
	}
}
