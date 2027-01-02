#version 330 core

// The nearest surface in and around every tile: a surface that comes up to REACH tiles closer to a pixel is known there.
// REACH is put in by ReaimGl

uniform sampler2D nearest;   // nearest.frag

out float around;

void main() {
	ivec2 here = ivec2(gl_FragCoord.xy);
	ivec2 start = max(here - REACH, ivec2(0));
	ivec2 end = min(here + REACH, textureSize(nearest, 0) - 1);
	around = 0.0;
	for (int y = start.y; y <= end.y; y++) {
		for (int x = start.x; x <= end.x; x++) {
			around = max(around, texelFetch(nearest, ivec2(x, y), 0).r);
		}
	}
}
