#version 330 core

// With OpenGL. ReaimGl puts nearest.glsl behind this file

uniform sampler2D frame;
uniform sampler2D world;
uniform sampler2D depth;
uniform vec2 depthToNearness;

out vec4 tile;

vec3 frameBetween(vec2 corner) {
	return textureLod(frame, corner, 0.0).rgb;
}

vec4 tileOf(ivec2 place);

void main() {
	tile = tileOf(ivec2(gl_FragCoord.xy));
}
