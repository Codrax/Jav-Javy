package jav.javy.desktop

import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage

/**
 * Javy's icon (owner's pick, 2026-12-26): a microphone whose head is filled with layered colour waves, on a white
 * circle (tray, PC windows) or rounded square. Not listening: greyed, with a red slash. Drawn in code, no image files.
 */
object MicIcon {
    private val WAVES = intArrayOf(0x2F80ED, 0x14B8A6, 0xFF7A6B, 0x8E5CF7, 0xF06595)

    private fun c(rgb: Int, a: Int) = Color((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF, a)

    enum class Base { CIRCLE, SQUARE, NONE }

    /**
     * [size] px. [base]: the white shape behind the mic, or none (Android's adaptive foreground: the launcher draws
     * the shape). [mono]: a white silhouette (Android's themed icons).
     */
    fun image(active: Boolean, size: Int, base: Base = Base.CIRCLE, mono: Boolean = false): BufferedImage {
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        val f = size / 100f
        when (base) {
            Base.CIRCLE -> { g.paint = if (active) Color.WHITE else Color(0xEDEDF2); g.fill(Ellipse2D.Float(2 * f, 2 * f, 96 * f, 96 * f)) }
            Base.SQUARE -> { g.paint = if (active) Color.WHITE else Color(0xEDEDF2); g.fill(RoundRectangle2D.Float(2 * f, 2 * f, 96 * f, 96 * f, 44 * f, 44 * f)) }
            Base.NONE -> {}
        }
        mic(g, f, active, mono)
        if (!active) {
            val s = Line2D.Float(24 * f, 78 * f, 76 * f, 22 * f)
            g.paint = Color.WHITE; g.stroke = BasicStroke(12 * f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(s)
            g.paint = Color(0xF2414B); g.stroke = BasicStroke(7 * f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(s)
        }
        g.dispose()
        return img
    }

    private fun mic(g: Graphics2D, f: Float, active: Boolean, mono: Boolean) {
        // The head: a capsule filled with the waves (the first starts at the very top: no white shows).
        val head = RoundRectangle2D.Float(36 * f, 16 * f, 28 * f, 44 * f, 28 * f, 28 * f)
        if (mono) { g.paint = Color.WHITE; g.fill(head) } else {
            val clip = g.clip
            g.clip(head)
            g.paint = if (active) c(0xE8F0FF, 255) else c(0xDADAE0, 255); g.fill(head)
            val top = 16 * f; val h = 44 * f
            for (i in 0 until 4) {
                val y0 = top + h * (i * 0.22f) - (if (i == 0) 8 * f else 0f)
                val amp = (5.5f - i) * f
                val p = Path2D.Float()
                p.moveTo(0f, y0)
                for (k in 0..50) p.lineTo(k * 2 * f, y0 + (amp * Math.sin(k / 50.0 * 2.4 * Math.PI + i * 0.9)).toFloat())
                p.lineTo(100 * f, 100 * f); p.lineTo(0f, 100 * f); p.closePath()
                val a = if (active) WAVES[i] else 0x9A9AA6 + i * 0x0A0A0A
                val b = if (active) WAVES[(i + 2) % 5] else 0xB4B4BE
                g.paint = GradientPaint(30 * f, 0f, c(a, 200), 70 * f, 0f, c(b, 200))
                g.fill(p)
            }
            g.clip = clip
        }
        // The holder, stem and foot.
        g.paint = when {
            mono -> Color.WHITE
            active -> GradientPaint(26 * f, 0f, c(0x2F80ED, 255), 74 * f, 0f, c(0x8E5CF7, 255))
            else -> Color(0x9A9AA6)
        }
        g.stroke = BasicStroke(5.5f * f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        val u = Path2D.Float()
        u.moveTo(27 * f, 44 * f)
        u.curveTo(27 * f, 60 * f, 38 * f, 69 * f, 50 * f, 69 * f)
        u.curveTo(62 * f, 69 * f, 73 * f, 60 * f, 73 * f, 44 * f)
        g.draw(u)
        g.draw(Line2D.Float(50 * f, 69 * f, 50 * f, 80 * f))
        g.draw(Line2D.Float(39 * f, 81 * f, 61 * f, 81 * f))
    }
}
