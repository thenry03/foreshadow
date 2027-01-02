package foreshadow.module.framegen;

import java.util.function.Consumer;

import com.mojang.blaze3d.pipeline.RenderTarget;

/** Where {@link FrameCapture} puts the parts of a frame, by the presenter's copy it will go into. Render thread. */
interface CaptureParts {
	void keepDepth(int copy, RenderTarget main);

	/** The picture before the GUI. */
	void keepWorld(int copy, RenderTarget main);

	/** @param redraw draws the GUI into a target of the size and the colour format of the main one. */
	void keepGui(int copy, RenderTarget main, Consumer<RenderTarget> redraw);

	/** What that costs the GPU on average. */
	String costs();

	void free();
}
