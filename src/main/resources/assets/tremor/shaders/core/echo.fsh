#version 150

// The world as a noise shows it (tremor.client.echo.EchoView): dark, but where the wave of a noise goes over it, texel by texel.

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform sampler2D SeenSampler;
uniform mat4 InverseMat;
uniform vec3 Cam;
uniform vec4 Ring[32]; // its middle, how far its front has come
uniform vec4 Look[32]; // how far it carries, 1: the creature's
uniform float Count;
uniform float Open;  // nearer than this all is seen as it is
uniform float Trail; // it is seen so far behind the front (blocks)

out vec4 fragColor;

float hash(vec3 p) {
    p = fract(p * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yxz + 33.33);
    return fract((p.x + p.y) * p.z);
}

// From 0 to 1, wandering from block to block.
float wander(vec3 p) {
    vec3 c = floor(p), f = smoothstep(0.0, 1.0, p - c);
    vec2 o = vec2(0.0, 1.0);
    return mix(mix(mix(hash(c), hash(c + o.yxx), f.x), mix(hash(c + o.xyx), hash(c + o.yyx), f.x), f.y),
            mix(mix(hash(c + o.xxy), hash(c + o.yxy), f.x), mix(hash(c + o.xyy), hash(c + o.yyy), f.x), f.y), f.z);
}

vec3 place(ivec2 pixel, out float depth) {
    ivec2 size = textureSize(DepthSampler, 0);
    pixel = clamp(pixel, ivec2(0), size - 1);
    depth = texelFetch(DepthSampler, pixel, 0).r;
    vec4 v = InverseMat * vec4((vec2(pixel) + 0.5) / vec2(size) * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return v.xyz / v.w;
}

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec3 scene = texelFetch(SceneSampler, pixel, 0).rgb;
    float depth, d;
    vec3 here = place(pixel, depth);
    vec3 r = place(pixel + ivec2(1, 0), d) - here, l = here - place(pixel - ivec2(1, 0), d);
    vec3 u = place(pixel + ivec2(0, 1), d) - here, b = here - place(pixel - ivec2(0, 1), d);
    vec3 n = normalize(cross(dot(r, r) < dot(l, l) ? r : l, dot(u, u) < dot(b, b) ? u : b));
    n = dot(n, here) > 0.0 ? -n : n;
    vec3 texel = floor((here + Cam - n * 0.03) * 16.0), at = (texel + 0.5) / 16.0;
    float grain = hash(texel), grit = hash(texel + 71.0);
    bool sky = depth >= 1.0;

    float open = Open - (sky ? 90.0 : distance(at, Cam)) - 1.5 * grain;
    if (open > 0.0) {
        fragColor = vec4(open < 0.5 && !sky ? min(scene * 1.6, 1.0) : scene, 1.0);
        return;
    }
    // Two waves alike in strength would part along a dead straight line midway between them: red weighs more here, less there.
    float rags = 0.8 + 0.24 * wander(at) + 0.16 * hash(texel + 37.0);
    float light = 0.0, most = 0.0, red = 0.0;
    for (int i = 0; i < int(Count) && !sky; i++) {
        float off = distance(at, Ring[i].xyz), behind = Ring[i].w - off + 0.7 * (grain - 0.5), left = 1.0 - behind / Trail;
        if (behind < 0.0 || left < grit || off > Look[i].x * (0.7 + 0.3 * grain)) {
            continue;
        }
        float lit = (behind < 0.3 ? 3.4 : behind < 1.0 ? 2.1 : 0.4 + 0.35 * ceil(3.0 * left)) * (1.0 - 0.5 * off / Look[i].x);
        light = max(light, lit);
        lit *= mix(1.0, rags, Look[i].y);
        if (lit > most) {
            most = lit;
            red = Look[i].y;
        }
    }
    float grey = dot(scene, vec3(0.299, 0.587, 0.114));
    vec3 colour = light * mix(mix(vec3(grey), scene, 0.35) * vec3(1.0, 0.96, 0.88), grey * vec3(2.4, 0.3, 0.22), red);
    vec4 seen = texelFetch(SeenSampler, pixel, 0);
    if (seen.a > 0.15) {
        colour = mix(colour, (0.22 + dot(seen.rgb, vec3(0.299, 0.587, 0.114))) * vec3(1.15, 0.2, 0.16), ceil(seen.a * 4.0) / 4.0);
    }
    fragColor = vec4(min(colour, 1.0), 1.0);
}
