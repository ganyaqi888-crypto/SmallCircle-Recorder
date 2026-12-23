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


def render(frame, strength, radius):
    image = skia.Image.fromarray(frame, colorType=rgba)
    child = image.makeShader(skia.TileMode.kDecal, skia.TileMode.kDecal,
                             skia.SamplingOptions(skia.FilterMode.kLinear))
    builder = skia.RuntimeShaderBuilder(effect)
    builder.setChild("camera", child)
    builder.setUniform("strength", float(strength))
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


if __name__ == "__main__":
    check()
