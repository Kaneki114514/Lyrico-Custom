package com.lonx.lyrico.domain.ttmlstudio

internal object StudioPalette {
    fun resolvePalette(request: TtmlStudioRequest): Pair<LyricColorPalette, List<TtmlQualityCheck>> {
        val checks = mutableListOf<TtmlQualityCheck>()
        val background = normalizeHex(request.previewBackgroundHex) ?: LyricColorPalette.DEFAULT_PREVIEW_BACKGROUND
        val manualRawForeground = request.manualForegroundHex
        val manualRawGlow = request.manualGlowHex
        if (manualRawForeground != null || manualRawGlow != null) {
            val foreground = normalizeHex(manualRawForeground)
            val glow = normalizeHex(manualRawGlow)
            if (foreground == null || glow == null) {
                checks += TtmlQualityCheck(
                    TtmlQaCategory.COLOR, TtmlQaStatus.FAIL, "COLOR_MANUAL_INVALID",
                    "手动颜色无效", "前景色和辉光色都必须填写 #RRGGBB（两位十六进制 RGB）",
                )
                return fallbackPalette(background) to checks
            }
            checks += TtmlQualityCheck(
                TtmlQaCategory.COLOR, TtmlQaStatus.PASS, "COLOR_MANUAL",
                "已使用人工指定颜色", "前景 $foreground，辉光/注音 $glow",
            )
            return LyricColorPalette(
                foregroundHex = foreground,
                glowHex = glow,
                source = TtmlColorSource.MANUAL,
                previewBackgroundHex = background,
                foregroundContrast = contrast(foreground, background),
                glowContrast = contrast(glow, background),
            ) to checks
        }
        val cover = request.cover ?: run {
            checks += TtmlQualityCheck(
                TtmlQaCategory.COLOR, TtmlQaStatus.REVIEW, "COLOR_NO_COVER",
                "封面不可用，未完成主题取色",
                "使用安全的临时白色占位；请为歌曲提供封面并重新计算，或手动输入 #RRGGBB",
            )
            return fallbackPalette(background) to checks
        }
        val palette = AmllCoverColor.paletteFor(cover, background)
        val sampleCount = sampledPixelCount(cover)
        checks += TtmlQualityCheck(
            TtmlQaCategory.COLOR, TtmlQaStatus.PASS, "COLOR_AMLL_OKLAB",
            "AMLL Oklab 封面取色",
            "加权 24 色相族（采样 $sampleCount 像素）→ 主色 ${palette.dominantHex}；前景 ${palette.foregroundHex}，辉光/注音 ${palette.glowHex}",
        )
        return palette to checks
    }

    private fun sampledPixelCount(image: CoverImage): Int {
        val step = ((maxOf(image.width, image.height) + 95) / 96).coerceAtLeast(1)
        var count = 0
        var y = 0
        while (y < image.height) {
            var x = 0
            while (x < image.width) {
                count++
                x += step
            }
            y += step
        }
        return count
    }

    private fun fallbackPalette(background: String): LyricColorPalette {
        val white = "#FFFFFF"
        return LyricColorPalette(
            foregroundHex = white,
            glowHex = white,
            source = TtmlColorSource.FALLBACK_NO_COVER,
            previewBackgroundHex = background,
            foregroundContrast = contrast(white, background),
            glowContrast = contrast(white, background),
        )
    }

    fun contrastCheck(palette: LyricColorPalette): TtmlQualityCheck {
        val fg = palette.foregroundContrast
        val glow = palette.glowContrast
        val readable = fg != null && glow != null && fg >= 4.5 && glow >= 4.5
        val detail = "仅按静态示意背景 ${palette.previewBackgroundHex} 估算：前景 ${formatContrast(fg)}，注音/辉光 ${formatContrast(glow)}；真实播放器背景未采样"
        return if (readable) {
            TtmlQualityCheck(TtmlQaCategory.COLOR, TtmlQaStatus.PASS, "COLOR_PREVIEW_CONTRAST", "静态背景对比度足够", detail)
        } else {
            TtmlQualityCheck(TtmlQaCategory.COLOR, TtmlQaStatus.REVIEW, "COLOR_PREVIEW_CONTRAST_LOW", "静态背景对比度需复核", detail)
        }
    }

    private fun formatContrast(value: Double?): String = value?.let { String.format(java.util.Locale.ROOT, "%.2f:1", it) } ?: "未知"

}
