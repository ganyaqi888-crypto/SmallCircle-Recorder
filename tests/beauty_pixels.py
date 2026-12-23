"""Optional offline smoke test for the exact AGSL source using Skia's CPU renderer.

Uses synthetic pixel arrays only. Requires numpy and skia-python (tested with 144.1).
This checks the filter math, not Android composition, camera input or device speed.
"""
from pathlib import Path
import numpy as np
import skia

source = Path(__file__).resolve().parents[1] / "app/src/main/java/cn/smallcircle/recorder/BeautyFilter.java"
shader_source = source.read_text(encoding="utf-8").split('"""')[1]
effect = skia.RuntimeEffect.MakeForShader(shader_source)
rgba = skia.ColorType.kRGBA_8888_ColorType


def render(frame, strength, radius, shape=(0., 0.), pose=None):
    image = skia.Image.fromarray(frame, colorType=rgba)
    child = image.makeShader(skia.TileMode.kDecal, skia.TileMode.kDecal,
                             skia.SamplingOptions(skia.FilterMode.kLinear))
    builder = skia.RuntimeShaderBuilder(effect)
    builder.setChild("camera", child)
    if not isinstance(strength, tuple):
        strength = (strength, strength)
    builder.setUniform("controls", [float(x) for x in (*strength, *shape)])
    coords = pose if pose is not None else (0., 0., 0., 0., 0., 0.)
    builder.setUniform("eyeLine", [float(x) for x in coords[:4]])
    builder.setUniform("mouth", [float(x) for x in coords[4:]])
    builder.setUniform("side", float(frame.shape[1]))
    builder.setUniform("radius", float(radius))
    surface = skia.Surface.MakeRasterN32Premul(image.width(), image.height())
    surface.getCanvas().clear(skia.ColorTRANSPARENT)
    surface.getCanvas().drawPaint(skia.Paint(Shader=builder.makeShader()))
    return surface.makeImageSnapshot().toarray(colorType=rgba)


def check():
    # Three warm patches, each with identical noise in all color channels.
    # A single dark line separates two rows to test preservation of fine details.
    tones = np.array([[93, 61, 49], [184, 132, 107], [228, 190, 166]])
    frame = np.full((96, 192, 4), 255, dtype=np.uint8)
    noise = np.random.default_rng(413).integers(-9, 10, (96, 192, 1))
    frame[:, :, :3] = np.repeat(tones, 64, axis=0) + noise
    frame[52, :, :3] = 20
    frame[72:80, :, :3] = [28, 86, 166]
    frame[80:88, :, :3] = 255
    frame[88:] = 0

    for radius in (1, 1.25, 2, 3):
        assert np.array_equal(render(frame, 0, radius), frame), "off changed pixels"
        for level in (0.01, 0.4, 0.7, 1):
            output = render(frame, level, radius)
            assert np.array_equal(output[:, :, 3], frame[:, :, 3]), "alpha mismatch"
            assert (output[81:87] == 255).all(), "white highlights tinted"
            assert not output[88:].any(), "transparent region contaminated"
            assert np.max(np.abs(output[52, :, :3].astype(int) - 20)) <= 2, "1px edge blurred"
            assert np.max(np.abs(output[74:78].astype(int) - frame[74:78])) <= 4, "cool colors shifted"
            for x in (0, 64, 128):
                region = np.s_[8:42, x+8:x+56, 1]
                original, actual = frame[region], output[region]
                ratio = actual.std() / original.std()
                lift = actual.mean() - original.mean()
                if level >= 0.4:
                    assert ratio < 0.83, (radius, level, ratio)
                    assert 2 < lift <= 22, (radius, level, lift)
                if radius == 1.25 and level == 0.4:
                    print(f"Warm patch {x//64+1}: noise SD ratio {ratio:.3f}, green lift {lift:.2f}/255")
    # Check the slider mapping on a neutral-lit warm patch with no texture.
    patch = np.full((8, 8, 4), [170, 125, 97, 255], dtype=np.uint8)
    ramp = [int(render(patch, n / 100, 1.5)[4, 4, 1]) for n in range(101)]
    assert all(a <= b for a, b in zip(ramp, ramp[1:])), "non-monotone brightness"
    assert ramp[-1] > ramp[0] + 10
    print("PASS: shader compilation, 20 synthetic renders and 101 slider levels")


def independently():
    # The red and green values encode the exact source position in pixels.
    coordinates = np.full((256, 256, 4), 255, dtype=np.uint8)
    y, x = np.mgrid[0:256, 0:256]
    coordinates[:, :, 0] = x
    coordinates[:, :, 1] = y
    face = (94.5, 98.5, 162.5, 98.5, 128.5, 163.5)
    assert np.array_equal(render(coordinates, 0, 1, (1, 1)), coordinates)
    eye = render(coordinates, 0, 1, (0, 1), face)
    slim = render(coordinates, 0, 1, (1, 0), face)
    # Source sampled towards each eye means its features appear larger.
    assert 78 < eye[98, 78, 0] < 83 and 173 < eye[98, 178, 0] < 178
    assert np.array_equal(eye[130:], coordinates[130:])
    assert np.array_equal(slim[:105], coordinates[:105])
    # Cheeks sample outward symmetrically, leaving the mouth alone.
    assert 61 <= slim[150, 68, 0] < 68 and 188 < slim[150, 188, 0] <= 195
    assert np.array_equal(slim[:, 111:145], coordinates[:, 111:145])
    assert np.array_equal(slim[:, :, 1], coordinates[:, :, 1])
    assert np.array_equal(slim[0], coordinates[0])
    assert np.array_equal(eye[:, 0], coordinates[:, 0])
    # Move both eyes down by 50px. Old anchors must not be active.
    shifted = tuple(n + (50 if i % 2 else 0) for i, n in enumerate(face))
    moved = render(coordinates, 0, 1, (0, 1), shifted)
    assert moved[98, 78, 0] == 78 and moved[148, 78, 0] > 78
    # Full range, both geometry controls up together. Displacements remain
    # bounded and the image stays continuous across the circular boundary.
    for n in range(101):
        warped = render(coordinates, 0, 1.25, (n / 100, n / 100), face)
        diff = np.abs(warped.astype(int) - coordinates)
        assert diff.max() <= 6 and not diff[(x-128)**2 + (y-128)**2 > 129**2].any()
        assert np.diff(warped[:, :, 0].astype(int), axis=1).min() >= 0
    # Smoothing alone must leave the tone of a flat patch alone.
    patch = np.full((16, 16, 4), [191, 140, 103, 255], dtype=np.uint8)
    assert np.array_equal(render(patch, (1, 0), 1.25), patch)
    assert render(patch, (0, 1), 1.25)[8, 8, 1] > 140
    print("PASS: directional cheek and eye mappings, loss, motion, isolation and 101 warp levels")


if __name__ == "__main__":
    check()
    independently()
