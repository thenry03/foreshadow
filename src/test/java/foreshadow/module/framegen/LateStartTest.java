package foreshadow.module.framegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Locale;
import java.util.Random;

import org.junit.jupiter.api.Test;

/**
 * The delay against a model of the game and the GPU: the GPU can begin a frame once the thread has sent the first part
 * of it, and at the end of a frame the thread waits until the GPU is done with the one before.
 */
class LateStartTest {
	private static final double MARGIN = 1;
	private static final double CPU = 5;
	private static final double GPU = 9;
	/** What a constant load of these settles at. */
	private static final double SETTLED = GPU - CPU - MARGIN;
	/** The share of the thread's work after which the GPU has something to do. */
	private static final double FIRST_COMMANDS = 0.3;
	private static final double NANOS = 1e6;
	private static final double EXACT = 1e-3;

	/** @param inputToGpuEnd from the start of each frame, when it reads the input, until the GPU is done with it. */
	private record Result(double[] delays, double[] inputToGpuEnd, double end) {
		double meanInput() {
			return Arrays.stream(inputToGpuEnd).average().orElseThrow();
		}
	}

	/** @param syncBefore the thread also waits in the middle of a frame, until so long before the GPU is done; 0 = no. */
	private static Result run(double[] cpu, double[] gpu, boolean late, double syncBefore) {
		LateStart lateStart = new LateStart(Math.round(MARGIN * NANOS));
		double[] delays = new double[cpu.length];
		double[] input = new double[cpu.length];
		double now = 0;
		double previousDone = 0;
		for (int i = 0; i < cpu.length; i++) {
			double start = now;
			double middle = start + cpu[i] / 2;
			if (syncBefore > 0) {
				middle = Math.max(middle, previousDone - syncBefore);
			}
			double drawn = middle + cpu[i] / 2;
			double done = Math.max(Math.max(previousDone, start + FIRST_COMMANDS * cpu[i]) + gpu[i], drawn);
			double handedOver = Math.max(drawn, previousDone);
			lateStart.frameEnded(Math.round(handedOver * NANOS), Math.round((handedOver - drawn) * NANOS));
			if (late) {
				delays[i] = lateStart.delayNanos() / NANOS;
				lateStart.started(lateStart.delayNanos());
			}
			input[i] = done - start;
			now = handedOver + delays[i];
			previousDone = done;
		}
		return new Result(delays, input, previousDone);
	}

	private static double[] constant(int frames, double millis) {
		double[] load = new double[frames];
		Arrays.fill(load, millis);
		return load;
	}

	private static double[] noisy(Random random, int frames, double millis, double deviation) {
		return random.doubles(frames, 0, 1).map(any -> Math.max(1, millis + deviation * random.nextGaussian())).toArray();
	}

	@Test
	void aConstantLoadSettlesAtTheWaitLessTheMarginAndCostsNothing() {
		Result off = run(constant(200, CPU), constant(200, GPU), false, 0);
		Result late = run(constant(200, CPU), constant(200, GPU), true, 0);
		for (int i = 10; i < 200; i++) {
			assertEquals(SETTLED, late.delays[i], EXACT, "frame " + i);
			assertEquals(off.inputToGpuEnd[i] - SETTLED, late.inputToGpuEnd[i], EXACT, "frame " + i);
		}
		assertEquals(off.end, late.end, EXACT);
	}

	@Test
	void aNoisyLoadNeitherCollapsesNorSwings() {
		Random random = new Random(1);
		double[] cpu = noisy(random, 5000, CPU, 0.6);
		double[] gpu = noisy(random, 5000, GPU, 0.6);
		Result off = run(cpu, gpu, false, 0);
		Result late = run(cpu, gpu, true, 0);
		double mean = Arrays.stream(late.delays).average().orElseThrow();
		double deviation = Math.sqrt(Arrays.stream(late.delays).map(delay -> (delay - mean) * (delay - mean)).average()
				.orElseThrow());
		double cost = late.end / off.end - 1;
		String text = String.format(Locale.ROOT, "delay %.2f ms, deviation %.2f, input younger by %.2f, %.2f %% more time", mean,
				deviation, off.meanInput() - late.meanInput(), 100 * cost);
		assertTrue(mean > SETTLED / 2 && mean < SETTLED, text);
		assertTrue(deviation < 1, text);
		assertTrue(off.meanInput() - late.meanInput() > SETTLED / 2, text);
		assertTrue(cost < 0.01, text);
	}

	@Test
	void aLongFrameOnEitherSideNeverRaisesTheDelayAndIsForgottenSoon() {
		for (boolean gpuSide : new boolean[] {true, false}) {
			double[] cpu = constant(100, CPU);
			double[] gpu = constant(100, GPU);
			(gpuSide ? gpu : cpu)[50] = 60;
			Result off = run(cpu, gpu, false, 0);
			Result late = run(cpu, gpu, true, 0);
			for (int i = 10; i < 100; i++) {
				assertTrue(late.delays[i] < SETTLED + EXACT, "frame " + i + ": " + late.delays[i]);
			}
			for (int i = 50 + 2 * LateStart.FRAMES; i < 100; i++) {
				assertEquals(SETTLED, late.delays[i], EXACT, "frame " + i);
			}
			// a long CPU frame itself starts late, and the one behind it, by the margin less
			assertTrue(late.end - off.end < 2 * SETTLED - MARGIN + EXACT, "costs " + (late.end - off.end) + " ms once");
		}
	}

	@Test
	void aSuddenLightSceneEndsTheDelayAndAHeavyOneBringsItBack() {
		double[] gpu = constant(150, GPU);
		Arrays.fill(gpu, 50, 100, 3);
		Result off = run(constant(150, CPU), gpu, false, 0);
		Result late = run(constant(150, CPU), gpu, true, 0);
		for (int i = 55; i < 100; i++) {
			assertEquals(0, late.delays[i], EXACT, "frame " + i);
		}
		assertEquals(SETTLED, late.delays[149], EXACT);
		// the delay goes down by the margin per frame: 3 + 2 + 1
		assertTrue(late.end - off.end < 6 + EXACT, "costs " + (late.end - off.end) + " ms once");
	}

	@Test
	void aWaitInTheMiddleOfTheFrameMovesToItsStartToo() {
		Result late = run(constant(200, CPU), constant(200, GPU), true, 4);
		double before = 0;
		for (double delay : late.delays) {
			assertTrue(delay >= before - EXACT && delay < SETTLED + EXACT, Arrays.toString(late.delays));
			before = delay;
		}
		assertEquals(SETTLED, before, EXACT);
	}

	@Test
	void itNeedsFourFramesAndStaysBelowHalfAFrame() {
		LateStart lateStart = new LateStart(1);
		for (int i = 1; i <= LateStart.FRAMES; i++) {
			assertEquals(0, lateStart.delayNanos());
			lateStart.frameEnded(100 * i, 90);
		}
		assertEquals(50, lateStart.delayNanos());
		lateStart.started(55);
		lateStart.forget();
		assertEquals(0, lateStart.delayNanos());
	}
}
