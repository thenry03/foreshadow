#version 330 core

// With OpenGL. ReaimGl puts around.glsl behind this file

uniform sampler2D nearest;   // nearest.frag

out vec4 around;

vec4 aroundTile(ivec2 here);

void main() {
	around = aroundTile(ivec2(gl_FragCoord.xy));
}
