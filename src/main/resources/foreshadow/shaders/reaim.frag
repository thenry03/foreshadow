#version 330 core

// Draws a captured frame as seen from another pose. ReaimGl puts reaim.glsl behind this file: that does the work

uniform sampler2D frame;     // as the game shows it, hand and GUI included
uniform sampler2D world;     // the same before the GUI was drawn
uniform sampler2D depth;     // of the world and the hand, reversed as the game keeps it: 1 near, 0 the sky
uniform sampler2D guiBlack;  // the GUI alone, over black and over white
uniform sampler2D guiWhite;
uniform sampler2D around;    // around.frag
uniform bool gui;
uniform mat3 homography;
uniform vec3 translation;
uniform vec2 depthToNearness;
// 1 to draw the picture. Above that every pixel stands for a square of this side and says what became of it: hand, sky,
// moved, kept as it was because something drew there in a way the GUI capture does not know
uniform int stride;

out vec4 color;

vec4 frameAt(ivec2 at) {
	return texelFetch(frame, at, 0);
}

vec4 reaimed(ivec2 here, out vec4 fate);

void main() {
	vec4 fate;
	color = reaimed(ivec2(gl_FragCoord.xy) * stride + stride / 2, fate);
	if (stride > 1) {
		color = fate;
	}
}
