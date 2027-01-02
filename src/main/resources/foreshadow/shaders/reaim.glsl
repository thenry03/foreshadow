// A captured frame, seen from another pose: from the place of a pixel to its colour (Reaim.java has the maths). Hand and
// GUI stay where they are. Nothing here belongs to one kind of shader: the textures and uniforms come from the file in
// front (reaim.frag, reaim.comp), TILE, HAND_DEPTH and MOST_STEPS from ReaimShaders

const float HAND = -1.0;
// closer than this to the middle of its own pixel, a pixel has not moved: no filter may touch it
const float UNMOVED = 1.0 / 64.0;
// what rounding may do to a GUI pixel put together again
const float GUI_TOLERANCE = 4.5 / 255.0;
// so far from the hand worldAt() takes nothing from it, in pixels
const float FILTER_REACH = 2.0;
// how soft the mirrored picture beyond the screen's edge gets: pixels of blur per pixel beyond, and at most
const float SOFTENING = 0.15;
const float SOFTEST = 8.0;
// so deep into the picture the mirror reaches at most, in pixels: deeper, whole trees would show the wrong way round
const float MIRROR_DEPTH = 64.0;
const int SOFT_SAMPLES = 16;

// so far from the edge of something near, in pixels, the filter of worldAt() takes nothing from it
const float EDGE_REACH = 3.0;

ivec2 size;

// 1 / distance of the surface at a pixel, 0 for the sky, HAND for the hand
float surfaceAt(vec2 at) {
	float value = texelFetch(depth, clamp(ivec2(floor(at)), ivec2(0), size - 1), 0).r;
	if (value > HAND_DEPTH) {
		return HAND;
	}
	return value <= 0.0 ? 0.0 : max(0.0, depthToNearness.x + value * depthToNearness.y);
}

// What around.frag knows about the tile a place lies in
vec4 tileAt(vec2 at) {
	return texelFetch(around, ivec2(clamp(at, vec2(0.0), vec2(size - 1))) / TILE, 0);
}

vec3 projected(vec3 ray, float nearness) {
	return ray + nearness * translation;
}

vec2 pixelOf(vec3 projection) {
	return (projection.xy / projection.z * 0.5 + 0.5) * vec2(size);
}

// how near the point on the ray is that the captured camera sees at this 1 / distance
float alongRay(vec3 ray, float nearness) {
	return nearness * ray.z / max(1.0 - nearness * translation.z, 0.1);
}

// Follows the ray from the nearest surface around to infinity, over the captured frame, to the first surface it meets
vec2 find(vec3 ray) {
	vec2 atInfinity = pixelOf(projected(ray, 0.0));
	if (translation == vec3(0.0)) {
		return atInfinity;
	}
	float start = alongRay(ray, tileAt(atInfinity).x);
	float pixels = distance(pixelOf(projected(ray, start)), atInfinity);
	int steps = int(ceil(clamp(pixels, 1.0, float(MOST_STEPS))));
	float ahead = start / float(steps);
	float lastInFront = -1.0;
	for (int i = 0; i <= steps; i++) {
		vec3 projection = projected(ray, start - ahead * float(i));
		vec2 at = pixelOf(projection);
		float surface = surfaceAt(at);
		if (surface == HAND) {
			continue;
		}
		float reached = (start - ahead * float(i)) / projection.z;
		if (reached > surface) {
			lastInFront = float(i);
		} else if (surface - reached <= 2.0 * ahead / projection.z + 0.02 * surface) {
			vec2 met = pixelOf(projected(ray, alongRay(ray, surface)));
			// not the edge of something the ray passes behind: there the surface ends before the ray gets to it
			if (surface - reached <= 0.02 * surface || abs(surfaceAt(met) - surface) <= 0.1 * surface) {
				return met;
			}
		}
		// else the ray passes behind something nearer, and may come out again
	}
	if (lastInFront < 0.0) {
		return atInfinity;
	}
	// uncovered: the background next to what hid it, all of it from the same place beside the edge
	float before = start - ahead * lastInFront;
	float behind = max(before - ahead, 0.0);
	for (int i = 0; i < 4; i++) {
		float between = 0.5 * (before + behind);
		vec3 projection = projected(ray, between);
		if (between / projection.z > surfaceAt(pixelOf(projection))) {
			before = between;
		} else {
			behind = between;
		}
	}
	vec2 edge = pixelOf(projected(ray, before));
	vec2 back = pixelOf(projected(ray, start)) - edge;
	return edge + back * min(EDGE_REACH / max(length(back), 0.01), 1.0);
}

bool filterMeetsHand(vec2 at) {
	return surfaceAt(at + vec2(FILTER_REACH, 0.0)) == HAND || surfaceAt(at - vec2(FILTER_REACH, 0.0)) == HAND
			|| surfaceAt(at + vec2(0.0, FILTER_REACH)) == HAND || surfaceAt(at - vec2(0.0, FILTER_REACH)) == HAND;
}

// Between the pixels of the picture, with Catmull-Rom weights: bilinear ones would blur every frame that is moved, and
// the picture would flicker between sharp and soft. Five bilinear samples, the four corners left out
vec3 worldAt(vec2 at) {
	if (tileAt(at).y > 0.0 && filterMeetsHand(at)) {
		// one pixel as it is, or the hand's outline would be drawn here
		return texelFetch(world, clamp(ivec2(at), ivec2(0), size - 1), 0).rgb;
	}
	vec2 center = floor(at - 0.5) + 0.5;
	vec2 part = at - center;
	vec2 before = part * (-0.5 + part * (1.0 - 0.5 * part));
	vec2 second = part * (0.5 + part * (2.0 - 1.5 * part));
	vec2 middle = 1.0 + part * part * (1.5 * part - 2.5) + second;
	vec2 after = part * part * (0.5 * part - 0.5);
	vec2 between = center + second / middle;
	vec2 pixel = 1.0 / vec2(size);
	vec3 inside = textureLod(world, between * pixel, 0.0).rgb;
	vec3 below = textureLod(world, vec2(between.x, center.y - 1.0) * pixel, 0.0).rgb;
	vec3 above = textureLod(world, vec2(between.x, center.y + 2.0) * pixel, 0.0).rgb;
	vec3 left = textureLod(world, vec2(center.x - 1.0, between.y) * pixel, 0.0).rgb;
	vec3 right = textureLod(world, vec2(center.x + 2.0, between.y) * pixel, 0.0).rgb;
	vec4 sum = vec4(inside, 1.0) * middle.x * middle.y + vec4(below, 1.0) * middle.x * before.y
			+ vec4(above, 1.0) * middle.x * after.y + vec4(left, 1.0) * before.x * middle.y
			+ vec4(right, 1.0) * after.x * middle.y;
	// the weights below 0 draw halos at outlines: nothing brighter or darker than what was read
	return clamp(sum.rgb / sum.a, min(inside, min(min(below, above), min(left, right))),
			max(inside, max(max(below, above), max(left, right))));
}

// What the hand covers is unknown: the picture next to the hand instead, mirrored at the hand's edge
vec2 besideHand(vec2 middle, vec2 covered) {
	float shift = distance(covered, middle);
	vec2 way = (covered - middle) / shift;
	// the edge on the way there: coarse steps, then halves down to a small part of a pixel, or it would show as outlines
	float pace = max(1.0, shift / float(MOST_STEPS));
	float under = min(pace, shift);
	while (under < shift && surfaceAt(middle + way * under) != HAND) {
		under = min(under + pace, shift);
	}
	float beside = max(under - pace, 0.0);
	for (int i = 0; i < 6; i++) {
		float between = 0.5 * (beside + under);
		if (surfaceAt(middle + way * between) == HAND) {
			under = between;
		} else {
			beside = between;
		}
	}
	// never past this pixel to its other side: next to the hand the picture stays, and with it the brightest part of a glow
	return middle + way * max(2.0 * (beside - FILTER_REACH) - shift, 0.0);
}

// Back into the picture from beyond its edge
vec2 mirrored(vec2 at) {
	return vec2(size) - abs(vec2(size) - abs(at));
}

// Around a place that was mirrored at the screen's edge, softer the further beyond the edge it was. Without the hand
vec3 softWorldAt(vec2 at, float beyond) {
	float radius = min(beyond * SOFTENING, SOFTEST);
	vec4 sum = vec4(textureLod(world, at / vec2(size), 0.0).rgb, 1.0);
	for (int i = 0; i < SOFT_SAMPLES; i++) {
		// evenly over a disc: the golden angle
		float turn = float(i) * 2.3999632;
		vec2 place = mirrored(at + radius * sqrt((float(i) + 0.5) / float(SOFT_SAMPLES)) * vec2(cos(turn), sin(turn)));
		if (surfaceAt(place) != HAND) {
			sum += vec4(textureLod(world, place / vec2(size), 0.0).rgb, 1.0);
		}
	}
	return sum.rgb / sum.a;
}

// The colour of a pixel, and as 0 or 1 what became of it: hand, sky, moved, kept
vec4 reaimed(ivec2 here, out vec4 fate) {
	size = textureSize(depth, 0);
	fate = vec4(0.0);
	vec2 middle = vec2(here) + 0.5;
	vec4 shown = frameAt(here);
	float surface = surfaceAt(middle);
	fate.r = surface == HAND ? 1.0 : 0.0;
	fate.g = surface == 0.0 ? 1.0 : 0.0;
	if (surface == HAND) {
		return shown;
	}
	vec2 source = find(homography * vec3(middle / vec2(size) * 2.0 - 1.0, 1.0));
	// beyond the screen's edge the captured frame shows nothing: its mirror image
	vec2 outside = max(-source, source - vec2(size));
	float beyond = max(outside.x, outside.y);
	if (beyond > 0.0) {
		vec2 edge = clamp(source, vec2(0.0), vec2(size));
		source = mirrored(edge + (source - edge) * MIRROR_DEPTH * (1.0 - exp(-beyond / MIRROR_DEPTH)) / beyond);
	}
	if (surfaceAt(source) == HAND) {
		source = mirrored(besideHand(middle, source));
		if (surfaceAt(source) == HAND) {
			// the hand on both sides: this pixel itself is free
			source = middle;
		}
	}
	vec2 moved = abs(source - middle);
	if (max(moved.x, moved.y) < UNMOVED) {
		return shown;
	}
	fate.b = 1.0;
	vec3 picture = beyond > 0.0 ? softWorldAt(source, beyond) : worldAt(source);
	if (tileAt(middle).z == 0.0) {
		return vec4(picture, shown.a);
	}
	vec4 black = gui ? texelFetch(guiBlack, here, 0) : vec4(0.0);
	vec4 through = gui ? texelFetch(guiWhite, here, 0) - black : vec4(1.0);
	vec3 error = abs(black.rgb + through.rgb * texelFetch(world, here, 0).rgb - shown.rgb);
	// something drew here in another way: the pixel stays as it was shown
	if (max(error.r, max(error.g, error.b)) > GUI_TOLERANCE) {
		fate.b = 0.0;
		fate.a = 1.0;
		return shown;
	}
	return vec4(black.rgb + through.rgb * picture, shown.a);
}
