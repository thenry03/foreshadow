package foreshadow.module.shadowcache;

/**
 * What the shadow pass does with one frame.
 *
 * @param mode what happens.
 * @param reason why the saved map was not reused, or {@link Reason#REUSED}.
 */
record Decision(Mode mode, Reason reason) {
	enum Mode {
		/** Iris draws the map as always. */
		STOCK,
		/** The terrain is drawn with the wide frustum, and saved. */
		FRESH,
		/** The saved terrain is used again. */
		REUSE
	}

	enum Reason {
		REUSED,
		/** The saved map was used in {@code maxAge} frames already: the normal end of a map. */
		TOO_OLD,
		/** There is no saved map yet. */
		NOTHING_SAVED,
		/** The camera turned or moved out of the wide frustum. */
		VIEW_LEFT,
		/** The camera moved more than {@code pullBackBlocks}. */
		MOVED_FAR,
		LIGHT_MOVED,
		/** Another world, dimension or shader pipeline. */
		WORLD_CHANGED,
		WINDOW_RESIZED,
		/** A chunk section inside the lists of the saved map was unloaded. */
		SECTION_REMOVED,
		/** A block the player changed is now in the terrain. */
		PLAYER_EDIT,
		/** Iris asks for a full clear of its shadow targets. */
		FULL_CLEAR,
		/** This pack, dimension or shadow pass is not one the module knows. */
		UNSUPPORTED,
		/** The camera crossed a line of Iris's shadow grid: Iris's own map would have jumped. */
		GRID_LINE
	}
}
