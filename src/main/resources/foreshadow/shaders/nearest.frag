#version 330 core

// The nearest surface of every tile of a captured frame, as 1 / distance and without the hand: how far a pixel around
// there can move at most when the camera shifts. TILE and HAND_DEPTH are put in by ReaimGl

uniform sampler2D depth;
uniform vec2 depthToNearness;

out float nearest;

void main() {
	ivec2 start = ivec2(gl_FragCoord.xy) * TILE;
	ivec2 end = min(start + TILE, textureSize(depth, 0));
	float closest = 0.0;
	for (int y = start.y; y < end.y; y++) {
		for (int x = start.x; x < end.x; x++) {
			float value = texelFetch(depth, ivec2(x, y), 0).r;
			closest = value > HAND_DEPTH ? closest : max(closest, value);
		}
	}
	nearest = closest <= 0.0 ? 0.0 : depthToNearness.x + closest * depthToNearness.y;
}
