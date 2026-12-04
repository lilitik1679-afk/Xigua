package com.example.ruichekong

import com.example.ruichekong.data.CarModelPreset
import com.example.ruichekong.data.CarPaintStyle
import com.example.ruichekong.ui.components.RuiCarPaintMath
import com.example.ruichekong.ui.components.formatCarAppearanceTrailing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CarPaintEngineTest {

    @Test
    fun all45ModelsSupportCustomPaintAndHavePrecomputedMaskAssets() {
        assertEquals(45, CarModelPreset.entries.size)
        val maskDir = listOf(
            File("src/main/assets/car_masks"),
            File("app/src/main/assets/car_masks"),
        ).firstOrNull { it.isDirectory }
        assertTrue("car_masks asset directory missing", maskDir != null)

        for (model in CarModelPreset.entries) {
            assertTrue("${model.id} should support custom paint", model.supportsCustomPaint)
            val maskFile = File(maskDir, "${model.id}.png")
            assertTrue("Missing mask asset for ${model.id}", maskFile.isFile && maskFile.length() > 1000L)
            assertEquals(
                "${model.label} · 宝石蓝",
                formatCarAppearanceTrailing(model, CarPaintStyle.SapphireBlue),
            )
            val stats = RuiCarPaintMath.statsFor(model)
            assertTrue("${model.id} p08<=p50<=p92", stats.p08 <= stats.p50 && stats.p50 <= stats.p92)
        }
    }

    @Test
    fun nativeDrawableFastPathMatchesOfficialSourcePaints() {
        // 风云 A9L 保留 6 张官方原厂分色图，珠光白与宝石蓝走蒙版实时换漆
        assertTrue(CarModelPreset.FulwinA9L.usesNativeDrawable(CarPaintStyle.ObsidianBlack))
        assertTrue(CarModelPreset.FulwinA9L.usesNativeDrawable(CarPaintStyle.BasaltGrey))
        assertTrue(CarModelPreset.FulwinA9L.usesNativeDrawable(CarPaintStyle.StarSilver))
        assertTrue(CarModelPreset.FulwinA9L.usesNativeDrawable(CarPaintStyle.AuroraGreen))
        assertTrue(CarModelPreset.FulwinA9L.usesNativeDrawable(CarPaintStyle.CherryRed))
        assertTrue(CarModelPreset.FulwinA9L.usesNativeDrawable(CarPaintStyle.CouturePurple))
        assertFalse(CarModelPreset.FulwinA9L.usesNativeDrawable(CarPaintStyle.PearlWhite))
        assertFalse(CarModelPreset.FulwinA9L.usesNativeDrawable(CarPaintStyle.SapphireBlue))

        // 黑/灰/白原厂车型命中原色直出，其余 7 色走换漆引擎
        assertTrue(CarModelPreset.FulwinT9.usesNativeDrawable(CarPaintStyle.ObsidianBlack))
        assertFalse(CarModelPreset.FulwinT9.usesNativeDrawable(CarPaintStyle.PearlWhite))
        assertTrue(CarModelPreset.Tiggo5x.usesNativeDrawable(CarPaintStyle.BasaltGrey))
        assertFalse(CarModelPreset.Tiggo5x.usesNativeDrawable(CarPaintStyle.ObsidianBlack))
        assertTrue(CarModelPreset.Qq3.usesNativeDrawable(CarPaintStyle.PearlWhite))
        assertFalse(CarModelPreset.Qq3.usesNativeDrawable(CarPaintStyle.ObsidianBlack))

        // 彩色原图车型（QQ 冰淇淋 / 小蚂蚁 / 捷途自由者 / 捷途 X70L）选全部 8 色均准确换漆，不混留原彩底色
        for (paint in CarPaintStyle.entries) {
            assertFalse(CarModelPreset.QqBingQiLin.usesNativeDrawable(paint))
            assertFalse(CarModelPreset.QqXiaoMaYi.usesNativeDrawable(paint))
            assertFalse(CarModelPreset.JetourFreedom.usesNativeDrawable(paint))
            assertFalse(CarModelPreset.JetourX70L.usesNativeDrawable(paint))
        }

        // 新增星途 / 捷途原色直出校验
        assertTrue(CarModelPreset.XingjiyuanET.usesNativeDrawable(CarPaintStyle.ObsidianBlack))
        assertTrue(CarModelPreset.JetourTraveler.usesNativeDrawable(CarPaintStyle.BasaltGrey))
        assertTrue(CarModelPreset.JetourShanhaiT1.usesNativeDrawable(CarPaintStyle.PearlWhite))
        assertTrue(CarModelPreset.JetourShanhaiL7Plus.usesNativeDrawable(CarPaintStyle.SapphireBlue))
    }

    @Test
    fun studioPaintCurvesAreMonotonicAndChromaticHuesAreDistinct() {
        fun lum(rgb: Int): Double {
            val r = (rgb ushr 16) and 0xFF
            val g = (rgb ushr 8) and 0xFF
            val b = rgb and 0xFF
            return 0.299 * r + 0.587 * g + 0.114 * b
        }

        for (paint in CarPaintStyle.entries) {
            var prev = -1.0
            for (step in 0..20) {
                val rgb = RuiCarPaintMath.evaluateCurveRgb(paint, step / 20f)
                val l = lum(rgb)
                assertTrue("$paint curve must stay monotonic at step $step", l >= prev - 0.5)
                prev = l
            }
        }

        val midRed = RuiCarPaintMath.evaluateCurveRgb(CarPaintStyle.CherryRed, 0.45f)
        assertTrue(((midRed ushr 16) and 0xFF) > ((midRed ushr 8) and 0xFF) + 50)

        val midBlue = RuiCarPaintMath.evaluateCurveRgb(CarPaintStyle.SapphireBlue, 0.45f)
        assertTrue((midBlue and 0xFF) > ((midBlue ushr 16) and 0xFF) + 50)

        val midGreen = RuiCarPaintMath.evaluateCurveRgb(CarPaintStyle.AuroraGreen, 0.45f)
        assertTrue(((midGreen ushr 8) and 0xFF) > ((midGreen ushr 16) and 0xFF) + 25)

        val midWhite = RuiCarPaintMath.evaluateCurveRgb(CarPaintStyle.PearlWhite, 0.45f)
        val midBlack = RuiCarPaintMath.evaluateCurveRgb(CarPaintStyle.ObsidianBlack, 0.45f)
        assertTrue(lum(midWhite) > 220.0)
        assertTrue(lum(midBlack) < 70.0)
    }

    @Test
    fun recolorPreservesUnmaskedAndTransparentPixelsInBothDirectAndScaledPaths() {
        val lut = RuiCarPaintMath.luminanceLut(CarModelPreset.Arrizo8, CarPaintStyle.CherryRed)

        // 1. 1:1 路径（小组件 480×240 同构测试）
        val transparent = 0x00112233
        val wheelGray = 0xFF303438.toInt()
        val bodyDark = 0xFF202226.toInt()
        val edgeGray = 0xFF404448.toInt()
        val directPixels = intArrayOf(transparent, wheelGray, bodyDark, edgeGray)
        val directMask = byteArrayOf(255.toByte(), 0, 255.toByte(), 128.toByte())

        RuiCarPaintMath.recolorPixelsInPlace(
            pixels = directPixels,
            width = 2,
            height = 2,
            maskAlpha = directMask,
            maskWidth = 2,
            maskHeight = 2,
            lut = lut,
        )

        assertEquals("Transparent pixel must remain unchanged", transparent, directPixels[0])
        assertEquals("Unmasked wheel/grille pixel must stay bit-exact", wheelGray, directPixels[1])
        val bodyR = (directPixels[2] ushr 16) and 0xFF
        val bodyG = (directPixels[2] ushr 8) and 0xFF
        assertTrue("Full-mask body pixel should shift strongly to cherry red", bodyR > bodyG + 45)
        assertEquals("Alpha must stay 255 on body", 0xFF, directPixels[2] ushr 24)
        val edgeR = (directPixels[3] ushr 16) and 0xFF
        assertTrue("Half-mask edge should blend smoothly between original and target", edgeR in 70..145)

        // 2. 2.5× 缩放双线性路径（主展厅 1200×600 对 480×240 蒙版同构测试）
        val scaledPixels = IntArray(5 * 5) { 0xFF222428.toInt() }
        // 2×2 蒙版：仅右下象限为 255，其余为 0
        val smallMask = byteArrayOf(0, 0, 0, 255.toByte())
        RuiCarPaintMath.recolorPixelsInPlace(
            pixels = scaledPixels,
            width = 5,
            height = 5,
            maskAlpha = smallMask,
            maskWidth = 2,
            maskHeight = 2,
            lut = lut,
        )
        assertEquals("Top-left unmasked corner stays bit-exact", 0xFF222428.toInt(), scaledPixels[0])
        val brPixel = scaledPixels[5 * 5 - 1]
        assertTrue("Bottom-right masked corner turns cherry red", ((brPixel ushr 16) and 0xFF) > ((brPixel ushr 8) and 0xFF) + 45)
    }
}
