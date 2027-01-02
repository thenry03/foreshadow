// The same as in nearest.glsl for a tile and those around it: a surface that comes up to REACH tiles closer to a pixel is
// known there, and the hand one tile away. What was drawn over the world stays in place. REACH comes from ReaimShaders
vec4 aroundTile(ivec2 here) {
	ivec2 start = max(here - REACH, ivec2(0));
	ivec2 end = min(here + REACH, textureSize(nearest, 0) - 1);
	vec4 found = vec4(0.0, 0.0, texelFetch(nearest, here, 0).z, 0.0);
	for (int y = start.y; y <= end.y; y++) {
		for (int x = start.x; x <= end.x; x++) {
			vec4 tile = texelFetch(nearest, ivec2(x, y), 0);
			found.x = max(found.x, tile.x);
			if (abs(x - here.x) <= 1 && abs(y - here.y) <= 1) {
				found.y = max(found.y, tile.y);
			}
		}
	}
	return found;
}
