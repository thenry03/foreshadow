#version 330 core

// What is in every tile of a captured frame, so that the picture only looks for it where it is. TILE and HAND_DEPTH are
// put in by ReaimGl

uniform sampler2D frame;
uniform sampler2D world;
uniform sampler2D depth;
uniform vec2 depthToNearness;

// x: the nearest surface as 1 / distance, without the hand: how far a pixel around there can move at most when the camera
// shifts. y: 1 with a part of the hand. z: 1 if something was drawn over the world, such as the GUI
out vec4 tile;

void main() {
	ivec2 size = textureSize(depth, 0);
	ivec2 start = ivec2(gl_FragCoord.xy) * TILE;
	float closest = 0.0;
	tile = vec4(0.0);
	// Every second pixel: a surface so small that it slips through is far away and hardly moves
	for (int y = start.y; y < start.y + TILE; y += 2) {
		for (int x = start.x; x < start.x + TILE; x += 2) {
			ivec2 at = min(ivec2(x, y), size - 1);
			float value = texelFetch(depth, at, 0).r;
			if (value > HAND_DEPTH) {
				tile.y = 1.0;
			} else {
				closest = max(closest, value);
			}
			// but not one pixel of the GUI may be missed: between four pixels, the filter gives the mean of them
			vec2 corner = (vec2(at) + 1.0) / vec2(size);
			vec3 over = abs(textureLod(frame, corner, 0.0).rgb - textureLod(world, corner, 0.0).rgb);
			if (max(over.r, max(over.g, over.b)) > 0.1 / 255.0) {
				tile.z = 1.0;
			}
		}
	}
	// a little more, for the rounding of the smaller format
	tile.x = closest <= 0.0 ? 0.0 : (depthToNearness.x + closest * depthToNearness.y) * 1.002;
}
