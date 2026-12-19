// SPDX-License-Identifier: AGPL-3.0-only
// Colour behaviour adapted from AMLL-into-SPW at commit 54d99f40347d6d519e26168152a972a0985b9f2b.
// See LICENSES/AGPL-3.0-only.txt and THIRD_PARTY_NOTICES.md.
package com.lonx.lyrico.domain.ttmlstudio

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Cover artwork colour behaviour aligned with AMLL-into-SPW
 * commit 54d99f40347d6d519e26168152a972a0985b9f2b (`CoverLyricColor` / `OklabColor`).
 *
 * This is a Kotlin/JVM reimplementation for Lyrico without Android graphics dependencies.
 * The Oklab conversion uses Björn Ottosson's MIT-licensed matrices. Only the cover-derived
 * foreground/glow mode is provided; no player backdrop pixels are read.
 */
object AmllCoverColor {
    data class Accent(val foregroundArgb: Int, val glowArgb: Int)

    private data class Oklab(val lightness: Double, val a: Double, val b: Double) {
        val chroma: Double get() = hypot(a, b)
        val hue: Double get() = atan2(b, a)
    }

    private data class LinearRgb(val red: Double, val green: Double, val blue: Double) {
        val inGamut: Boolean get() = red in -1e-7..1.0000001 &&
            green in -1e-7..1.0000001 && blue in -1e-7..1.0000001
    }

    /** Weighted 24-family hue mode followed by the two readable accent roles. */
    fun extract(image: CoverImage): Accent = accent(dominant(image))

    fun dominant(image: CoverImage): Int? {
        val families = Array(24) { Accumulator() }
        val neutral = Accumulator()
        val all = Accumulator()
        val step = ((max(image.width, image.height) + 95) / 96).coerceAtLeast(1)
        var y = 0
        while (y < image.height) {
            var x = 0
            while (x < image.width) {
                val argb = image.pixels[y * image.width + x]
                if ((argb ushr 24) < 128) {
                    x += step
                    continue
                }
                val lab = fromArgb(argb)
                all.add(lab)
                val usable = lab.lightness in 0.12..0.95
                if (usable) neutral.add(lab)
                if (usable && lab.chroma >= 0.035) {
                    val hue = ((lab.hue / (2 * PI) + 1.0) % 1.0)
                    val weight = 0.5 + minOf(lab.chroma, 0.25) * 2.0
                    families[(hue * families.size + 0.5).toInt() % families.size].add(lab, weight)
                }
                x += step
            }
            y += step
        }
        return (families.maxByOrNull { it.count }?.takeIf { it.count > 0 }
            ?: neutral.takeIf { it.count > 0 }
            ?: all.takeIf { it.count > 0 })?.argb()
    }

    fun accent(coverArgb: Int?): Accent {
        val white = 0xFFFFFFFF.toInt()
        val cover = coverArgb?.let(::fromArgb) ?: return Accent(white, white)
        val chroma = cover.chroma.takeIf { it >= 0.025 } ?: return Accent(white, white)
        return Accent(
            foregroundArgb = toArgb(cover, lightness = 0.88, chroma = minOf(chroma, 0.12)),
            glowArgb = toArgb(cover, lightness = 0.76, chroma = (chroma * 1.15).coerceIn(0.08, 0.24)),
        )
    }

    fun paletteFor(image: CoverImage, previewBackgroundHex: String): LyricColorPalette {
        val dominant = dominant(image)
        val accent = accent(dominant)
        val foreground = hex(accent.foregroundArgb)
        val glow = hex(accent.glowArgb)
        val background = normalizeHex(previewBackgroundHex) ?: LyricColorPalette.DEFAULT_PREVIEW_BACKGROUND
        return LyricColorPalette(
            foregroundHex = foreground,
            glowHex = glow,
            source = TtmlColorSource.AMLL_COVER,
            dominantHex = dominant?.let(::hex),
            previewBackgroundHex = background,
            foregroundContrast = contrast(foreground, background),
            glowContrast = contrast(glow, background),
        )
    }

    private class Accumulator {
        var count: Double = 0.0
        private var lightness = 0.0
        private var a = 0.0
        private var b = 0.0

        fun add(color: Oklab, weight: Double = 1.0) {
            count += weight
            lightness += color.lightness * weight
            a += color.a * weight
            b += color.b * weight
        }

        fun argb(): Int = toArgb(Oklab(lightness / count, a / count, b / count))
    }

    private fun fromArgb(argb: Int): Oklab {
        fun channel(shift: Int): Double {
            val encoded = ((argb ushr shift) and 255) / 255.0
            return if (encoded <= 0.04045) encoded / 12.92 else ((encoded + 0.055) / 1.055).pow(2.4)
        }
        val red = channel(16)
        val green = channel(8)
        val blue = channel(0)
        val l = cbrt(0.4122214708 * red + 0.5363325363 * green + 0.0514459929 * blue)
        val m = cbrt(0.2119034982 * red + 0.6806995451 * green + 0.1073969566 * blue)
        val s = cbrt(0.0883024619 * red + 0.2817188376 * green + 0.6299787005 * blue)
        return Oklab(
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        )
    }

    private fun toArgb(color: Oklab, lightness: Double = color.lightness, chroma: Double = color.chroma): Int {
        val level = lightness.coerceIn(0.0, 1.0)
        val amount = chroma.coerceAtLeast(0.0)
        val original = color.chroma
        val directionA = if (original > 1e-7) color.a / original else 0.0
        val directionB = if (original > 1e-7) color.b / original else 0.0
        fun linear(value: Double) = linearRgb(level, directionA * value, directionB * value)
        var result = linear(amount)
        if (!result.inGamut) {
            var low = 0.0
            var high = amount
            repeat(18) {
                val middle = (low + high) / 2
                if (linear(middle).inGamut) low = middle else high = middle
            }
            result = linear(low)
        }
        fun channel(value: Double): Int {
            val linear = value.coerceIn(0.0, 1.0)
            val encoded = if (linear <= 0.0031308) linear * 12.92 else 1.055 * linear.pow(1 / 2.4) - 0.055
            return (encoded * 255).roundToInt().coerceIn(0, 255)
        }
        return (255 shl 24) or (channel(result.red) shl 16) or (channel(result.green) shl 8) or channel(result.blue)
    }

    private fun linearRgb(lightness: Double, a: Double, b: Double): LinearRgb {
        fun cube(value: Double) = value * value * value
        val l = cube(lightness + 0.3963377774 * a + 0.2158037573 * b)
        val m = cube(lightness - 0.1055613458 * a - 0.0638541728 * b)
        val s = cube(lightness - 0.0894841775 * a - 1.2914855480 * b)
        return LinearRgb(
            4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
            -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
            -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
        )
    }
}

private val HEX_COLOR = Regex("#[0-9A-Fa-f]{6}")

fun normalizeHex(value: String?): String? =
    value?.trim()?.takeIf(HEX_COLOR::matches)?.uppercase()

fun parseRgbArgb(hex: String): Int {
    val rgb = normalizeHex(hex) ?: error("Invalid #RRGGBB colour: $hex")
    return (0xFF shl 24) or rgb.substring(1).toInt(16)
}

fun hex(argb: Int): String = "#%02X%02X%02X".format(
    (argb ushr 16) and 255,
    (argb ushr 8) and 255,
    argb and 255,
)

/** WCAG 2.x contrast, used only for the explicitly labelled static preview background. */
fun contrast(foregroundHex: String, backgroundHex: String): Double? {
    val foreground = normalizeHex(foregroundHex) ?: return null
    val background = normalizeHex(backgroundHex) ?: return null
    val a = relativeLuminance(foreground)
    val b = relativeLuminance(background)
    return (max(a, b) + 0.05) / (minOf(a, b) + 0.05)
}

private fun relativeLuminance(hex: String): Double {
    fun channel(start: Int): Double {
        val value = hex.substring(start, start + 2).toInt(16) / 255.0
        return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(1) + 0.7152 * channel(3) + 0.0722 * channel(5)
}
