package com.stevenarai.launcher.ui.glass

object LiquidGlassShaders {

    const val FULLSCREEN_QUAD_VERT = """
        attribute vec2 aPosition;
        attribute vec2 aTexCoord;
        varying vec2 vTexCoord;
        void main() {
            vTexCoord = aTexCoord;
            gl_Position = vec4(aPosition, 0.0, 1.0);
        }
    """

    const val REGION_QUAD_VERT = """
        attribute vec2 aPosition;
        void main() {
            gl_Position = vec4(aPosition, 0.0, 1.0);
        }
    """

    const val TEXTURED_QUAD_VERT = """
        attribute vec2 aPosition;
        attribute vec2 aTexCoord;
        uniform vec2 uResolution;
        uniform vec2 uCardCenter;
        uniform float uRotY;
        uniform float uRotZ;
        varying vec2 vTexCoord;
        varying vec2 vLocalPx;
        void main() {
            vTexCoord = aTexCoord;
            vec2 px = (aPosition * 0.5 + 0.5) * uResolution;
            vec2 local = px - uCardCenter;
            vLocalPx = local;
            if (abs(uRotY) < 0.0001 && abs(uRotZ) < 0.0001) {
                gl_Position = vec4(aPosition, 0.0, 1.0);
                return;
            }
            float cz = cos(uRotZ);
            float sz = sin(uRotZ);
            vec2 rot2 = vec2(local.x * cz - local.y * sz, local.x * sz + local.y * cz);

            float cy = cos(uRotY);
            float sy = sin(uRotY);
            float x3 = rot2.x * cy;
            float y3 = rot2.y;
            float z3 = -rot2.x * sy;

            float focalDist = max(uResolution.x, uResolution.y) * 1.15;
            float wPersp = max(0.30, 1.0 - z3 / focalDist);

            vec2 screenPx = uCardCenter + vec2(x3, y3) / wPersp;
            vec2 ndc = (screenPx / uResolution) * 2.0 - 1.0;
            gl_Position = vec4(ndc * wPersp, 0.0, wPersp);
        }
    """

    const val WALLPAPER_CROSSFADE_FRAG = """
        precision mediump float;
        uniform sampler2D uPrevTex;
        uniform sampler2D uCurrTex;
        uniform float uHasPrev;
        uniform float uHasCurr;
        uniform float uMix;
        uniform float uScale;
        uniform vec2 uViewportSize;
        uniform vec2 uPrevImageSize;
        uniform vec2 uCurrImageSize;
        varying vec2 vTexCoord;

        vec2 computeCropUv(vec2 uv, vec2 imgSize, vec2 viewSize, float scale) {
            vec2 centered = (uv - 0.5) / max(scale, 0.01) + 0.5;
            float imgAspect = imgSize.x / max(imgSize.y, 1.0);
            float viewAspect = viewSize.x / max(viewSize.y, 1.0);
            vec2 ratio = vec2(1.0);
            if (imgAspect > viewAspect) {
                ratio.x = viewAspect / imgAspect;
            } else {
                ratio.y = imgAspect / viewAspect;
            }
            return (centered - 0.5) * ratio + 0.5;
        }

        void main() {
            vec2 flippedUv = vec2(vTexCoord.x, 1.0 - vTexCoord.y);

            vec3 fallbackBg = mix(
                vec3(0.028, 0.043, 0.078),
                vec3(0.062, 0.110, 0.210),
                clamp(vTexCoord.y * 0.7 + vTexCoord.x * 0.3, 0.0, 1.0)
            );

            vec3 prevColor = fallbackBg;
            if (uHasPrev > 0.5) {
                vec2 pUv = clamp(computeCropUv(flippedUv, uPrevImageSize, uViewportSize, uScale), 0.001, 0.999);
                prevColor = texture2D(uPrevTex, pUv).rgb;
            }

            vec3 currColor = fallbackBg;
            if (uHasCurr > 0.5) {
                vec2 cUv = clamp(computeCropUv(flippedUv, uCurrImageSize, uViewportSize, uScale), 0.001, 0.999);
                currColor = texture2D(uCurrTex, cUv).rgb;
            }

            vec3 blended = mix(prevColor, currColor, clamp(uMix, 0.0, 1.0));

            // Subtle cinema edge scrims for TV legibility
            float topScrim = smoothstep(0.75, 1.0, vTexCoord.y) * 0.24;
            float bottomScrim = smoothstep(0.32, 0.0, vTexCoord.y) * 0.36;
            blended *= (1.0 - max(topScrim, bottomScrim));

            gl_FragColor = vec4(blended, 1.0);
        }
    """

    const val BOX_BLUR_FRAG = """
        precision mediump float;
        uniform sampler2D uTexture;
        uniform vec2 uTexelSize;
        uniform vec2 uDirection;
        uniform float uBlurRadius;
        varying vec2 vTexCoord;

        void main() {
            if (uBlurRadius <= 0.1) {
                gl_FragColor = texture2D(uTexture, vTexCoord);
                return;
            }
            float stepScale = (uBlurRadius * 0.5) / 6.0;
            vec2 stepVec = uDirection * uTexelSize * stepScale;
            vec4 acc = vec4(0.0);
            for (int i = -6; i <= 6; i++) {
                vec2 sampleUv = clamp(vTexCoord + stepVec * float(i), 0.002, 0.998);
                acc += texture2D(uTexture, sampleUv);
            }
            gl_FragColor = acc / 13.0;
        }
    """

    const val BLIT_FRAG = """
        precision mediump float;
        uniform sampler2D uTexture;
        uniform sampler2D uBlurredTex;
        uniform float uBgBlurMix;
        uniform float uBgDim;
        varying vec2 vTexCoord;
        void main() {
            vec3 sharp = texture2D(uTexture, vTexCoord).rgb;
            vec3 blurred = texture2D(uBlurredTex, vTexCoord).rgb;
            vec3 col = mix(sharp, blurred, clamp(uBgBlurMix, 0.0, 1.0));
            col *= (1.0 - clamp(uBgDim, 0.0, 0.85));
            gl_FragColor = vec4(col, 1.0);
        }
    """

    const val DIM_OVERLAY_FRAG = """
        precision mediump float;
        uniform vec4 uColor;
        void main() {
            gl_FragColor = uColor;
        }
    """

    /**
     * Wallpaper bottom scrim: black gradient anchored to the bottom edge, fading out over the
     * bottom [uBandFraction] of the screen. vTexCoord.y is 0 at the bottom of the GL quad.
     */
    const val WALLPAPER_BOTTOM_SCRIM_FRAG = """
        precision mediump float;
        uniform float uAlpha;
        uniform float uBandFraction;
        varying vec2 vTexCoord;
        void main() {
            float t = clamp(vTexCoord.y / max(uBandFraction, 0.001), 0.0, 1.0);
            gl_FragColor = vec4(0.0, 0.0, 0.0, uAlpha * (1.0 - t));
        }
    """

    /**
     * Intro reveal composite: the intro scene renders into an offscreen FBO and is sampled here.
     * Outside the (motion-streaked) silhouette the output is pure black, matching the previous
     * DstOut veil. Inside, the silhouette alpha works as a pseudo height field: its gradient gives
     * a wide-band normal for lens refraction with RGB dispersion, plus a radial zoom-blur fan driven
     * by the per-frame scale growth (motion blur of the reveal).
     */
    const val INTRO_MASK_COMPOSITE_FRAG = """
        precision highp float;
        uniform highp sampler2D uScene;
        uniform highp sampler2D uMask;
        uniform vec2 uViewport;
        uniform vec2 uCompSize;
        uniform vec2 uViewCenterTop;
        uniform vec2 uMaskTexel;
        uniform float uCompScale;
        uniform float uZoomStep;
        uniform float uIorDelta;
        uniform float uDispersion;
        uniform float uSpherical;
        uniform float uZoomBlurPx;
        uniform float uQuality;
        varying vec2 vTexCoord;

        // uViewCenterTop is the screen-space center in top-down px; comp space is centered on the
        // composition itself, so screen offsets divide around the comp center, not around (0,0).
        vec2 compPos(vec2 screenTop, float mul) {
            return uCompSize * 0.5 + (screenTop - uViewCenterTop) / max(uCompScale * mul, 1e-3);
        }

        float hole(vec2 maskUv) {
            return texture2D(uMask, clamp(maskUv, 0.002, 0.998)).a;
        }

        vec3 scene(vec2 uv) {
            return texture2D(uScene, clamp(uv, 0.002, 0.998)).rgb;
        }

        void main() {
            vec2 screenTop = vec2(vTexCoord.x, 1.0 - vTexCoord.y) * uViewport;
            float zoomStep = max(uZoomStep, 1.0);

            vec2 maskUv = compPos(screenTop, 1.0) / uCompSize;
            float cover = hole(maskUv);
            if (uQuality > 0.5 && zoomStep > 1.002) {
                float h1 = hole(compPos(screenTop, 1.0 / zoomStep) / uCompSize);
                float h2 = hole(compPos(screenTop, 1.0 / (zoomStep * zoomStep)) / uCompSize);
                cover = cover * 0.55 + h1 * 0.29 + h2 * 0.16;
            }
            if (cover < 0.004) {
                gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                return;
            }

            // Wide-band pseudo normal; the larger of 6 mask texels and ~14 screen px keeps the
            // lens edge stable as the silhouette scales.
            vec2 uvStep = max(uMaskTexel * 6.0, (14.0 / max(uCompScale, 1.0)) / uCompSize);
            float gx = hole(maskUv + vec2(uvStep.x, 0.0)) - hole(maskUv - vec2(uvStep.x, 0.0));
            float gy = hole(maskUv + vec2(0.0, uvStep.y)) - hole(maskUv - vec2(0.0, uvStep.y));
            float edge = clamp(length(vec2(gx, gy)) * 1.6, 0.0, 1.0);
            vec2 lensNormal = vec2(gx, -gy) / max(length(vec2(gx, gy)), 1e-4);

            float refractAmt = uIorDelta * (0.020 + 0.030 * uSpherical) * edge;
            float dispAmt = uIorDelta * (0.003 + 0.007 * uDispersion) * edge;
            vec2 baseUv = vTexCoord + lensNormal * refractAmt;
            vec2 radialStep = (vTexCoord - 0.5) * (uZoomBlurPx / max(uViewport, vec2(1.0)));

            vec3 color;
            if (uQuality > 0.5 && uZoomBlurPx > 0.4) {
                vec3 center = vec3(
                    scene(baseUv - lensNormal * dispAmt - radialStep * 0.6).r,
                    scene(baseUv).g,
                    scene(baseUv + lensNormal * dispAmt - radialStep * 0.3).b
                );
                color = center * 0.62 +
                    scene(baseUv - radialStep * 1.4) * 0.24 +
                    scene(baseUv - radialStep * 2.2) * 0.14;
            } else if (uQuality > 0.5) {
                color = vec3(
                    scene(baseUv - lensNormal * dispAmt).r,
                    scene(baseUv).g,
                    scene(baseUv + lensNormal * dispAmt).b
                );
            } else {
                color = scene(baseUv);
            }

            gl_FragColor = vec4(color * clamp(cover, 0.0, 1.0), 1.0);
        }
    """

    /**
     * Liquid Glass Surface Shader:
     * - Surface profile smoothly blending flat interior and spherical dome curvature
     * - Adjustable Refractive Index (uRefractiveIndex 1.0..2.0) & split RGB channel dispersion
     * - Adjustable Brightness Bias (darken < 0, brighten > 0) and opacity tint
     * - Zero top/interior specular glare; ONLY a razor-thin (~1px) perimeter edge light
     *   interpolated uniformly from surrounding background pixels
     */
    const val LIQUID_GLASS_FRAG = """
        precision highp float;
        uniform sampler2D uSharpTex;
        uniform sampler2D uBlurredTex;
        uniform vec2 uResolution;
        uniform vec2 uCardCenter;
        uniform vec2 uHalfSize;
        uniform float uCornerRadius;
        uniform float uTintOpacity;
        uniform float uBlurMix;
        uniform float uSphericalStrength;
        uniform float uRefractiveIndex;
        uniform float uDispersionStrength;
        uniform float uBrightnessBias;
        uniform float uFocusBoost;
        uniform vec4 uTintColor;
        uniform vec2 uMotionDir;
        uniform float uStretchAlong;
        uniform float uStretchOrtho;
        uniform float uMotionBlurPx;
        uniform float uNoiseStrength;
        uniform float uRadialBlurStrength;

        float glassHash(vec2 p) {
            vec3 p3 = fract(vec3(p.x, p.y, p.x) * 0.1031);
            p3 += dot(p3, p3.yzx + 33.33);
            return fract((p3.x + p3.y) * p3.z);
        }

        float sdRoundedBox(vec2 p, vec2 b, float r) {
            vec2 q = abs(p) - b + vec2(r);
            return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
        }

        vec2 sdRoundedBoxGrad(vec2 p, vec2 b, float r) {
            vec2 s = vec2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
            vec2 q = abs(p) - b + vec2(r);
            if (q.x > 0.0 && q.y > 0.0) {
                return s * normalize(max(q, vec2(0.0001)));
            } else if (q.x > q.y) {
                return vec2(s.x, 0.0);
            } else {
                return vec2(0.0, s.y);
            }
        }

        // 5-tap fan along the refraction axis. R/B-biased UVs keep the RGB dispersion:
        // the -step side follows the red offset (outward), the +step side the blue offset.
        vec3 radialFan(sampler2D src, vec2 uvR, vec2 uvG, vec2 uvB, vec2 stepUv) {
            vec3 c0 = texture2D(src, clamp(uvG, 0.002, 0.998)).rgb;
            vec3 cLo = texture2D(src, clamp(uvR - stepUv * 0.60, 0.002, 0.998)).rgb;
            vec3 cHi = texture2D(src, clamp(uvB + stepUv * 0.60, 0.002, 0.998)).rgb;
            vec3 cLo2 = texture2D(src, clamp(uvR - stepUv * 1.25, 0.002, 0.998)).rgb;
            vec3 cHi2 = texture2D(src, clamp(uvB + stepUv * 1.25, 0.002, 0.998)).rgb;
            return c0 * 0.32 + cLo * 0.24 + cHi * 0.24 + cLo2 * 0.10 + cHi2 * 0.10;
        }

        void main() {
            vec2 p = gl_FragCoord.xy - uCardCenter;
            vec2 motionDir = normalize(uMotionDir + vec2(1e-5, 0.0));
            vec2 motionOrtho = vec2(-motionDir.y, motionDir.x);

            float sAlong = max(uStretchAlong, 0.5);
            float sOrtho = max(uStretchOrtho, 0.35);

            float projAlong = dot(p, motionDir);
            float projOrtho = dot(p, motionOrtho);
            vec2 pDeformed = motionDir * (projAlong / sAlong) + motionOrtho * (projOrtho / sOrtho);

            float rCorner = min(uCornerRadius, min(uHalfSize.x, uHalfSize.y));
            float sdf = sdRoundedBox(pDeformed, uHalfSize, rCorner);

            vec2 localGrad = sdRoundedBoxGrad(pDeformed, uHalfSize, rCorner);
            float gD = dot(localGrad, motionDir) / sAlong;
            float gN = dot(localGrad, motionOrtho) / sOrtho;
            vec2 worldGradRaw = motionDir * gD + motionOrtho * gN;
            float gradLen = max(length(worldGradRaw), 0.25);
            vec2 sdfGrad = worldGradRaw / gradLen;
            float edgeMotionFactor = abs(dot(sdfGrad, motionDir));
            float edgeFeather = 0.6 + edgeMotionFactor * uMotionBlurPx * 0.32;

            float worldSdf = sdf / gradLen;
            if (worldSdf > edgeFeather + 0.5) {
                discard;
            }

            float minHalf = max(1.0, min(uHalfSize.x, uHalfSize.y));

            // 1. Flat-to-spherical surface function (stretches & compresses with the rectangle)
            float domeWidth = max(12.0, minHalf * mix(0.24, 0.96, uSphericalStrength));
            float t = clamp(-worldSdf / domeWidth, 0.0, 1.0);
            float u = 1.0 - t;
            float sphereProfileSlope = u / sqrt(max(0.08, 1.0 - u * u));

            vec2 normBox = pDeformed / max(uHalfSize, vec2(1.0));
            float radialDist = clamp(length(normBox), 0.0, 1.0);
            float centerSphereSlope = radialDist * uSphericalStrength * 0.65;

            float slopeMagnitude = mix(u * 0.22, sphereProfileSlope * 0.88 + centerSphereSlope, uSphericalStrength);
            slopeMagnitude *= (1.0 + 0.22 * uFocusBoost);

            vec2 radialDir = length(p) > 0.001 ? normalize(p) : vec2(0.0);
            vec2 surfaceNormalXY = normalize(mix(sdfGrad, radialDir, 0.35 * uSphericalStrength) + vec2(1e-5)) * slopeMagnitude;

            // 2. Adjustable Refractive Index & RGB Channel Splitting + Directional Motion Blur
            vec2 bgUV = gl_FragCoord.xy / uResolution;
            float iorDelta = max(0.0, uRefractiveIndex - 1.0);
            float baseRefract = iorDelta * (0.055 + 0.045 * uSphericalStrength) * (1.0 + 0.16 * uFocusBoost);
            float dispDelta = iorDelta * (0.012 + 0.034 * uDispersionStrength) * (1.0 + 0.25 * uFocusBoost);

            vec2 uvR = clamp(bgUV - surfaceNormalXY * (baseRefract - dispDelta), 0.002, 0.998);
            vec2 uvG = clamp(bgUV - surfaceNormalXY * baseRefract, 0.002, 0.998);
            vec2 uvB = clamp(bgUV - surfaceNormalXY * (baseRefract + dispDelta), 0.002, 0.998);

            vec3 glassColor;
            if (uMotionBlurPx > 0.15) {
                vec2 mbStep = (motionDir * (uMotionBlurPx * 0.45)) / uResolution;
                vec2 o2n = mbStep * -2.0;
                vec2 o1n = mbStep * -1.0;
                vec2 o1p = mbStep * 1.0;
                vec2 o2p = mbStep * 2.0;

                vec3 tapM2 = vec3(
                    mix(texture2D(uSharpTex, clamp(uvR + o2n, 0.002, 0.998)).r, texture2D(uBlurredTex, clamp(uvR + o2n, 0.002, 0.998)).r, uBlurMix),
                    mix(texture2D(uSharpTex, clamp(uvG + o2n, 0.002, 0.998)).g, texture2D(uBlurredTex, clamp(uvG + o2n, 0.002, 0.998)).g, uBlurMix),
                    mix(texture2D(uSharpTex, clamp(uvB + o2n, 0.002, 0.998)).b, texture2D(uBlurredTex, clamp(uvB + o2n, 0.002, 0.998)).b, uBlurMix)
                );
                vec3 tapM1 = vec3(
                    mix(texture2D(uSharpTex, clamp(uvR + o1n, 0.002, 0.998)).r, texture2D(uBlurredTex, clamp(uvR + o1n, 0.002, 0.998)).r, uBlurMix),
                    mix(texture2D(uSharpTex, clamp(uvG + o1n, 0.002, 0.998)).g, texture2D(uBlurredTex, clamp(uvG + o1n, 0.002, 0.998)).g, uBlurMix),
                    mix(texture2D(uSharpTex, clamp(uvB + o1n, 0.002, 0.998)).b, texture2D(uBlurredTex, clamp(uvB + o1n, 0.002, 0.998)).b, uBlurMix)
                );
                vec3 tap0 = vec3(
                    mix(texture2D(uSharpTex, uvR).r, texture2D(uBlurredTex, uvR).r, uBlurMix),
                    mix(texture2D(uSharpTex, uvG).g, texture2D(uBlurredTex, uvG).g, uBlurMix),
                    mix(texture2D(uSharpTex, uvB).b, texture2D(uBlurredTex, uvB).b, uBlurMix)
                );
                vec3 tapP1 = vec3(
                    mix(texture2D(uSharpTex, clamp(uvR + o1p, 0.002, 0.998)).r, texture2D(uBlurredTex, clamp(uvR + o1p, 0.002, 0.998)).r, uBlurMix),
                    mix(texture2D(uSharpTex, clamp(uvG + o1p, 0.002, 0.998)).g, texture2D(uBlurredTex, clamp(uvG + o1p, 0.002, 0.998)).g, uBlurMix),
                    mix(texture2D(uSharpTex, clamp(uvB + o1p, 0.002, 0.998)).b, texture2D(uBlurredTex, clamp(uvB + o1p, 0.002, 0.998)).b, uBlurMix)
                );
                vec3 tapP2 = vec3(
                    mix(texture2D(uSharpTex, clamp(uvR + o2p, 0.002, 0.998)).r, texture2D(uBlurredTex, clamp(uvR + o2p, 0.002, 0.998)).r, uBlurMix),
                    mix(texture2D(uSharpTex, clamp(uvG + o2p, 0.002, 0.998)).g, texture2D(uBlurredTex, clamp(uvG + o2p, 0.002, 0.998)).g, uBlurMix),
                    mix(texture2D(uSharpTex, clamp(uvB + o2p, 0.002, 0.998)).b, texture2D(uBlurredTex, clamp(uvB + o2p, 0.002, 0.998)).b, uBlurMix)
                );
                glassColor = tapM2 * 0.12 + tapM1 * 0.22 + tap0 * 0.32 + tapP1 * 0.22 + tapP2 * 0.12;
            } else {
                float chR = mix(texture2D(uSharpTex, uvR).r, texture2D(uBlurredTex, uvR).r, uBlurMix);
                float chG = mix(texture2D(uSharpTex, uvG).g, texture2D(uBlurredTex, uvG).g, uBlurMix);
                float chB = mix(texture2D(uSharpTex, uvB).b, texture2D(uBlurredTex, uvB).b, uBlurMix);
                glassColor = vec3(chR, chG, chB);
            }

            // 2.5 Refraction-coupled edge smear: weight & width follow the actual background
            // displacement (surfaceNormalXY * baseRefract), so the smear grows with IOR,
            // spherical strength and focus boost, and vanishes exactly at IOR = 1.0.
            vec2 refractPxVec = surfaceNormalXY * baseRefract * uResolution;
            float refractPx = length(refractPxVec);
            float refractAmt = clamp(refractPx / (0.060 * length(uResolution)), 0.0, 1.0);
            float edgeBand = clamp(domeWidth * 0.85, 10.0, 44.0);
            float rimMask = 1.0 - smoothstep(0.0, edgeBand, -worldSdf);
            float radialWeight = clamp(uRadialBlurStrength, 0.0, 1.0) * rimMask * refractAmt;

            if (radialWeight > 0.004) {
                vec2 blurDirPx = refractPxVec / max(refractPx, 1e-4);
                float blurPx = min(3.0 + 26.0 * radialWeight, minHalf * 0.55);
                vec2 stepUv = (blurDirPx * blurPx) / uResolution;
                vec3 acc;
                // Reverse-weight the source: once the box blur saturates the blurred texture
                // carries no detail, so fan out the sharp one instead.
                if (uBlurMix > 0.5) {
                    acc = radialFan(uSharpTex, uvR, uvG, uvB, stepUv);
                } else {
                    acc = radialFan(uBlurredTex, uvR, uvG, uvB, stepUv);
                }
                float motionAtten = 1.0 - 0.40 * smoothstep(0.15, 10.0, uMotionBlurPx);
                glassColor = mix(glassColor, acc, clamp(radialWeight * 0.9 * motionAtten, 0.0, 0.85));
            }

            // 3. Brightness Bias (darken < 0, brighten > 0); pure optical glass without tint blend by default
            if (uBrightnessBias < 0.0) {
                glassColor *= clamp(1.0 + uBrightnessBias, 0.25, 1.0);
            } else if (uBrightnessBias > 0.0) {
                glassColor = mix(glassColor, vec3(1.0), clamp(uBrightnessBias, 0.0, 0.75));
            }
            if (uTintOpacity > 0.001) {
                glassColor = mix(glassColor, uTintColor.rgb, clamp(uTintOpacity, 0.0, 0.90));
            }

            // 3.5 Fine adjustable micro-grain for a tactile frosted-glass feel
            if (uNoiseStrength > 0.001) {
                float grainA = glassHash(gl_FragCoord.xy + vec2(17.3, 91.7));
                float grainB = glassHash(gl_FragCoord.xy * 1.73 + vec2(53.1, 7.7));
                float grain = (grainA - 0.5) * 0.7 + (grainB - 0.5) * 0.3;
                glassColor += grain * (uNoiseStrength * 0.10);
            }

            // 4. Razor-thin perimeter-only edge light interpolated from surrounding background pixels
            float rimSigma = 0.55 + edgeMotionFactor * uMotionBlurPx * 0.22;
            float rimOffset = (worldSdf + 0.5) / rimSigma;
            float thinRimMask = exp(-rimOffset * rimOffset);
            vec2 pxStep = vec2(8.0) / uResolution;
            vec3 bgL = texture2D(uBlurredTex, clamp(bgUV - vec2(pxStep.x, 0.0), 0.002, 0.998)).rgb;
            vec3 bgR = texture2D(uBlurredTex, clamp(bgUV + vec2(pxStep.x, 0.0), 0.002, 0.998)).rgb;
            vec3 bgD = texture2D(uBlurredTex, clamp(bgUV - vec2(0.0, pxStep.y), 0.002, 0.998)).rgb;
            vec3 bgU = texture2D(uBlurredTex, clamp(bgUV + vec2(0.0, pxStep.y), 0.002, 0.998)).rgb;

            vec3 interpH = mix(bgL, bgR, sdfGrad.x * 0.5 + 0.5);
            vec3 interpV = mix(bgD, bgU, sdfGrad.y * 0.5 + 0.5);
            vec3 surroundingBg = mix(interpH, interpV, abs(sdfGrad.y));

            float bgLuma = dot(surroundingBg, vec3(0.299, 0.587, 0.114));
            vec3 thinEdgeColor = mix(
                surroundingBg * 1.45 + vec3(0.14),
                vec3(0.92, 0.96, 1.0),
                0.22 + 0.18 * bgLuma
            );
            thinEdgeColor = mix(thinEdgeColor, vec3(0.45, 0.92, 0.98), 0.36 * uFocusBoost);

            float rimMix = clamp(thinRimMask * (0.58 + 0.34 * uFocusBoost) / (1.0 + edgeMotionFactor * uMotionBlurPx * 0.08), 0.0, 0.92);
            glassColor = mix(glassColor, thinEdgeColor, rimMix);

            float alpha = 1.0 - smoothstep(-edgeFeather, edgeFeather, worldSdf);
            gl_FragColor = vec4(glassColor, alpha);
        }
    """

    /**
     * Renders Android Bitmap textures (app icons, manifest wide banners, clock/date, labels)
     * inside the unified GLES 2.0 pipeline with optional anti-aliased rounded corners and
     * background-interpolated thin perimeter edge light.
     */
    const val TEXTURED_ROUNDED_FRAG = """
        precision highp float;
        uniform sampler2D uTexture;
        uniform sampler2D uBlurredTex;
        uniform vec2 uResolution;
        uniform vec2 uCardCenter;
        uniform vec2 uHalfSize;
        uniform float uCornerRadius;
        uniform float uAlpha;
        uniform float uUseRoundedClip;
        uniform float uShowThinRim;
        uniform float uFocusBoost;
        uniform vec2 uMotionStepUv;
        uniform float uDepthShade;
        varying vec2 vTexCoord;
        varying vec2 vLocalPx;

        float sdRoundedBox(vec2 p, vec2 b, float r) {
            vec2 q = abs(p) - b + vec2(r);
            return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
        }

        vec2 sdRoundedBoxGrad(vec2 p, vec2 b, float r) {
            vec2 s = vec2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
            vec2 q = abs(p) - b + vec2(r);
            if (q.x > 0.0 && q.y > 0.0) {
                return s * normalize(max(q, vec2(0.0001)));
            } else if (q.x > q.y) {
                return vec2(s.x, 0.0);
            } else {
                return vec2(0.0, s.y);
            }
        }

        void main() {
            vec4 texColor;
            if (length(uMotionStepUv) > 0.0002) {
                vec4 acc = vec4(0.0);
                acc += texture2D(uTexture, clamp(vTexCoord - uMotionStepUv * 2.0, 0.002, 0.998)) * 0.12;
                acc += texture2D(uTexture, clamp(vTexCoord - uMotionStepUv, 0.002, 0.998)) * 0.22;
                acc += texture2D(uTexture, vTexCoord) * 0.32;
                acc += texture2D(uTexture, clamp(vTexCoord + uMotionStepUv, 0.002, 0.998)) * 0.22;
                acc += texture2D(uTexture, clamp(vTexCoord + uMotionStepUv * 2.0, 0.002, 0.998)) * 0.12;
                texColor = acc;
            } else {
                texColor = texture2D(uTexture, vTexCoord);
            }
            if (uUseRoundedClip < 0.5) {
                gl_FragColor = vec4(texColor.rgb * uDepthShade, texColor.a * uAlpha);
                return;
            }

            vec2 p = vLocalPx;
            float rCorner = min(uCornerRadius, min(uHalfSize.x, uHalfSize.y));
            float sdf = sdRoundedBox(p, uHalfSize, rCorner);
            if (sdf > 1.0) {
                discard;
            }

            vec3 outRgb = texColor.rgb * uDepthShade;
            if (uShowThinRim > 0.5) {
                vec2 sdfGrad = sdRoundedBoxGrad(p, uHalfSize, rCorner);
                vec2 bgUV = gl_FragCoord.xy / uResolution;
                float rimOffset = (sdf + 0.5) / 0.55;
                float thinRimMask = exp(-rimOffset * rimOffset);
                vec2 pxStep = vec2(8.0) / uResolution;
                vec3 bgL = texture2D(uBlurredTex, clamp(bgUV - vec2(pxStep.x, 0.0), 0.002, 0.998)).rgb;
                vec3 bgR = texture2D(uBlurredTex, clamp(bgUV + vec2(pxStep.x, 0.0), 0.002, 0.998)).rgb;
                vec3 bgD = texture2D(uBlurredTex, clamp(bgUV - vec2(0.0, pxStep.y), 0.002, 0.998)).rgb;
                vec3 bgU = texture2D(uBlurredTex, clamp(bgUV + vec2(0.0, pxStep.y), 0.002, 0.998)).rgb;

                vec3 interpH = mix(bgL, bgR, sdfGrad.x * 0.5 + 0.5);
                vec3 interpV = mix(bgD, bgU, sdfGrad.y * 0.5 + 0.5);
                vec3 surroundingBg = mix(interpH, interpV, abs(sdfGrad.y));
                vec3 thinEdgeColor = mix(surroundingBg * 1.4 + vec3(0.14), vec3(0.92, 0.96, 1.0), 0.25);
                thinEdgeColor = mix(thinEdgeColor, vec3(0.45, 0.92, 0.98), 0.36 * uFocusBoost);

                outRgb = mix(outRgb, thinEdgeColor, clamp(thinRimMask * (0.55 + 0.35 * uFocusBoost), 0.0, 0.92));
            }

            float clipAlpha = 1.0 - smoothstep(-0.6, 0.6, sdf);
            gl_FragColor = vec4(outRgb, texColor.a * uAlpha * clipAlpha);
        }
    """
}
