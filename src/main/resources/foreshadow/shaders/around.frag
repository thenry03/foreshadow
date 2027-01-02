#version 330 core

// The same for a tile and those around it: a surface that comes up to REACH tiles closer to a pixel is known there, and
// the hand one tile away. What was drawn over the world stays in place. REACH is put in by ReaimGl

uniform sampler2D nearest;   // nearest.frag

out vec4 around;

void main() {
	ivec2 here = ivec2(gl_FragCoord.xy);
	ivec2 start = max(here - REACH, ivec2(0));
	ivec2 end = min(here + REACH, textureSize(nearest, 0) - 1);
	around = vec4(0.0, 0.0, texelFetch(nearest, here, 0).z, 0.0);
	for (int y = start.y; y <= end.y; y++) {
		for (int x = start.x; x <= end.x; x++) {
			vec4 tile = texelFetch(nearest, ivec2(x, y), 0);
			around.x = max(around.x, tile.x);
			if (abs(x - here.x) <= 1 && abs(y - here.y) <= 1) {
				around.y = max(around.y, tile.y);
			}
		}
	}
}
