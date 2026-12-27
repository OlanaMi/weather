package com.weatherstation.render

import kotlin.math.roundToInt

/**
 * Crisp bitmap fonts for 640px-wide pixel-art UI.
 * Readable floor is 5x7 (zero 3x5 text at desk distance), plus beveled 7-segment hero numerals.
 */
object BitmapFonts {

    private val GLYPHS_5X7: Map<Char, Array<String>> = mapOf(
        '0' to arrayOf("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
        '1' to arrayOf("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
        '2' to arrayOf("01110", "10001", "00001", "00110", "01000", "10000", "11111"),
        '3' to arrayOf("11110", "00001", "00001", "01110", "00001", "00001", "11110"),
        '4' to arrayOf("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
        '5' to arrayOf("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
        '6' to arrayOf("01110", "10000", "11110", "10001", "10001", "10001", "01110"),
        '7' to arrayOf("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
        '8' to arrayOf("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
        '9' to arrayOf("01110", "10001", "10001", "01111", "00001", "00001", "01110"),
        'A' to arrayOf("01110", "10001", "10001", "11111", "10001", "10001", "10001"),
        'B' to arrayOf("11110", "10001", "10001", "11110", "10001", "10001", "11110"),
        'C' to arrayOf("01110", "10001", "10000", "10000", "10000", "10001", "01110"),
        'D' to arrayOf("11100", "10010", "10001", "10001", "10001", "10010", "11100"),
        'E' to arrayOf("11111", "10000", "10000", "11110", "10000", "10000", "11111"),
        'F' to arrayOf("11111", "10000", "10000", "11110", "10000", "10000", "10000"),
        'G' to arrayOf("01110", "10001", "10000", "10111", "10001", "10001", "01110"),
        'H' to arrayOf("10001", "10001", "10001", "11111", "10001", "10001", "10001"),
        'I' to arrayOf("01110", "00100", "00100", "00100", "00100", "00100", "01110"),
        'J' to arrayOf("00111", "00010", "00010", "00010", "10010", "10010", "01100"),
        'K' to arrayOf("10001", "10010", "10100", "11000", "10100", "10010", "10001"),
        'L' to arrayOf("10000", "10000", "10000", "10000", "10000", "10000", "11111"),
        'M' to arrayOf("10001", "11011", "10101", "10101", "10001", "10001", "10001"),
        'N' to arrayOf("10001", "11001", "10101", "10011", "10001", "10001", "10001"),
        'O' to arrayOf("01110", "10001", "10001", "10001", "10001", "10001", "01110"),
        'P' to arrayOf("11110", "10001", "10001", "11110", "10000", "10000", "10000"),
        'Q' to arrayOf("01110", "10001", "10001", "10001", "10101", "10010", "01101"),
        'R' to arrayOf("11110", "10001", "10001", "11110", "10100", "10010", "10001"),
        'S' to arrayOf("01111", "10000", "10000", "01110", "00001", "00001", "11110"),
        'T' to arrayOf("11111", "00100", "00100", "00100", "00100", "00100", "00100"),
        'U' to arrayOf("10001", "10001", "10001", "10001", "10001", "10001", "01110"),
        'V' to arrayOf("10001", "10001", "10001", "10001", "10001", "01010", "00100"),
        'W' to arrayOf("10001", "10001", "10001", "10101", "10101", "11011", "10001"),
        'X' to arrayOf("10001", "10001", "01010", "00100", "01010", "10001", "10001"),
        'Y' to arrayOf("10001", "10001", "01010", "00100", "00100", "00100", "00100"),
        'Z' to arrayOf("11111", "00001", "00010", "00100", "01000", "10000", "11111"),
        '-' to arrayOf("00000", "00000", "00000", "11111", "00000", "00000", "00000"),
        '+' to arrayOf("00000", "00100", "00100", "11111", "00100", "00100", "00000"),
        '.' to arrayOf("00", "00", "00", "00", "00", "11", "11"),
        ',' to arrayOf("00", "00", "00", "00", "01", "01", "10"),
        ':' to arrayOf("00", "11", "11", "00", "11", "11", "00"),
        '/' to arrayOf("00001", "00010", "00010", "00100", "01000", "01000", "10000"),
        '%' to arrayOf("11001", "11010", "00010", "00100", "01000", "01011", "10011"),
        '°' to arrayOf("011", "101", "011", "000", "000", "000", "000"),
        ' ' to arrayOf("000", "000", "000", "000", "000", "000", "000"),
        '(' to arrayOf("010", "100", "100", "100", "100", "100", "010"),
        ')' to arrayOf("010", "001", "001", "001", "001", "001", "010"),
        '↑' to arrayOf("00100", "01110", "10101", "00100", "00100", "00100", "00100"),
        '↓' to arrayOf("00100", "00100", "00100", "00100", "10101", "01110", "00100"),
        '→' to arrayOf("00000", "00100", "00010", "11111", "00010", "00100", "00000"),
        '←' to arrayOf("00000", "00100", "01000", "11111", "01000", "00100", "00000"),
        '↗' to arrayOf("00111", "00011", "00101", "01000", "10000", "00000", "00000"),
        '↘' to arrayOf("00000", "00000", "10000", "01000", "00101", "00011", "00111"),
        'Δ' to arrayOf("00100", "00100", "01010", "01010", "10001", "10001", "11111"),
        '·' to arrayOf("00", "00", "00", "11", "11", "00", "00"),
        '×' to arrayOf("00000", "10001", "01010", "00100", "01010", "10001", "00000"),
        '±' to arrayOf("00100", "00100", "11111", "00100", "00100", "00000", "11111"),
        'Σ' to arrayOf("00000", "01111", "10010", "10010", "10010", "01100", "00000"),
        '−' to arrayOf("00000", "00000", "00000", "11111", "00000", "00000", "00000"),
        '&' to arrayOf("01100", "10010", "10100", "01000", "10101", "10010", "01101")
    )

    // 7-segment bit order: A, B, C, D, E, F, G
    private val SEG_MASKS = mapOf(
        '0' to 0b0111111, '1' to 0b0000110, '2' to 0b1011011, '3' to 0b1001111,
        '4' to 0b1100110, '5' to 0b1101101, '6' to 0b1111101, '7' to 0b0000111,
        '8' to 0b1111111, '9' to 0b1101111, '-' to 0b1000000
    )

    enum class Align { LEFT, CENTER, RIGHT }

    fun measure(text: String, scale: Int = 1): Int {
        val s = text.uppercase()
        var w = 0
        for (i in s.indices) {
            val g = GLYPHS_5X7[s[i]] ?: GLYPHS_5X7[' ']!!
            w += g[0].length * scale
            if (i < s.lastIndex) w += scale
        }
        return w
    }

    fun drawText(
        buf: PixelBuffer,
        text: String,
        x: Int,
        y: Int,
        color: Int,
        scale: Int = 1,
        align: Align = Align.LEFT,
        outlineColor: Int = 0
    ) {
        val s = text.uppercase()
        var cx = when (align) {
            Align.LEFT -> x
            Align.CENTER -> x - measure(s, scale) / 2
            Align.RIGHT -> x - measure(s, scale)
        }
        val hasOutline = (outlineColor ushr 24) != 0
        for (ch in s) {
            val g = GLYPHS_5X7[ch] ?: GLYPHS_5X7[' ']!!
            val gw = g[0].length
            if (hasOutline) {
                for (r in g.indices) {
                    val row = g[r]
                    for (c in 0 until gw) {
                        if (row[c] == '1') {
                            buf.fillRect(cx + c * scale - 1, y + r * scale, scale + 2, scale, outlineColor)
                            buf.fillRect(cx + c * scale, y + r * scale - 1, scale, scale + 2, outlineColor)
                        }
                    }
                }
            }
            for (r in g.indices) {
                val row = g[r]
                for (c in 0 until gw) {
                    if (row[c] == '1') {
                        buf.fillRect(cx + c * scale, y + r * scale, scale, scale, color)
                    }
                }
            }
            cx += (gw + 1) * scale
        }
    }

    fun drawPill(
        buf: PixelBuffer,
        text: String,
        x: Int,
        y: Int,
        bg: Int,
        border: Int,
        fg: Int,
        scale: Int = 1
    ): Int {
        val tw = measure(text, scale)
        val pw = tw + 8
        val ph = 7 * scale + 6
        buf.fillRect(x, y, pw, ph, border)
        buf.fillRect(x + 1, y + 1, pw - 2, ph - 2, bg)
        drawText(buf, text, x + 4, y + 3, fg, scale)
        return pw
    }

    data class SegColors(
        val outline: Int,
        val edge: Int,
        val core: Int,
        val hi: Int
    )

    /** Warm Worker-Clock amber segments (used for the HH:MM clock). */
    fun amberSegColors(palette: WeatherPalette): SegColors = SegColors(
        outline = palette.colorAt(WeatherPalettes.OUTLINE),
        edge = palette.colorAt(WeatherPalettes.GLOW_EDGE),
        core = palette.colorAt(WeatherPalettes.GLOW_CORE),
        hi = palette.colorAt(WeatherPalettes.GLOW_HI)
    )

    /** Cool steel-cyan segments (used for the hero temperature readout). */
    fun coolSegColors(palette: WeatherPalette): SegColors = SegColors(
        outline = palette.colorAt(WeatherPalettes.OUTLINE),
        edge = palette.colorAt(WeatherPalettes.PRECIP_DIM),
        core = palette.colorAt(WeatherPalettes.WATER),
        hi = palette.colorAt(WeatherPalettes.WATER_HI)
    )

    private fun rgb(hex: Int): Int = (0xFF shl 24) or (hex and 0xFFFFFF)

    /**
     * Temperature-dependent segment colors for hero readout.
     * Uses 6 curated thermal bands on Workshop Day (blue/teal cold -> green comfortable -> orange/red hot)
     * and stays strictly palette-indexed on Night Amber, Night Red, and Phosphor themes.
     */
    fun tempSegColors(palette: WeatherPalette, tempC: Double): SegColors {
        val outline = palette.colorAt(WeatherPalettes.OUTLINE)
        if (palette.id != WeatherPalettes.WORKSHOP_DAY.id) {
            return when {
                tempC < 15.0 -> SegColors(
                    outline = outline,
                    edge = palette.colorAt(WeatherPalettes.PRECIP_DIM),
                    core = palette.colorAt(WeatherPalettes.WATER),
                    hi = palette.colorAt(WeatherPalettes.WATER_HI)
                )
                tempC <= 23.0 -> SegColors(
                    outline = outline,
                    edge = palette.colorAt(WeatherPalettes.NATURE_DARK),
                    core = palette.colorAt(WeatherPalettes.NATURE_LIGHT),
                    hi = palette.colorAt(WeatherPalettes.SNOW)
                )
                else -> SegColors(
                    outline = outline,
                    edge = palette.colorAt(WeatherPalettes.GLOW_EDGE),
                    core = palette.colorAt(WeatherPalettes.GLOW_CORE),
                    hi = palette.colorAt(WeatherPalettes.GLOW_HI)
                )
            }
        }
        return when {
            tempC <= 0.0 -> SegColors(outline, rgb(0x1B4270), rgb(0x4D96E6), rgb(0xC2E0FF))   // Freezing: icy blue
            tempC <= 8.0 -> SegColors(outline, rgb(0x1B4C66), rgb(0x4FA8C8), rgb(0xA6DFF0))   // Cold: steel blue-teal
            tempC <= 15.0 -> SegColors(outline, rgb(0x1A524C), rgb(0x4AB5A8), rgb(0xA8EBE2))  // Cool: sea teal
            tempC <= 23.0 -> SegColors(outline, rgb(0x224E32), rgb(0x68B878), rgb(0xB8ECC2))  // Comfortable: sage green
            tempC <= 29.0 -> SegColors(outline, rgb(0xB85A14), rgb(0xF2992E), rgb(0xFFE4A3))  // Warm: amber orange
            else -> SegColors(outline, rgb(0x8F2620), rgb(0xE35646), rgb(0xFFB5AB))           // Hot: coral red
        }
    }

    /**
     * Draw crisp chamfered 7-segment pixel temperature (e.g. "5.8°C").
     * Uses disjoint 45-degree mitered bars and 2-pass silhouette outlining so
     * adjacent segments never notch or overwrite each other.
     */
    fun drawHeroTemp(
        buf: PixelBuffer,
        tempC: Double,
        x: Int,
        y: Int,
        palette: WeatherPalette,
        digitW: Int = 22,
        digitH: Int = 39,
        thick: Int = 5,
        showUnit: Boolean = true,
        segColors: SegColors = coolSegColors(palette)
    ): Int {
        val edge = segColors.edge
        val core = segColors.core
        val hi = segColors.hi
        val outline = segColors.outline

        val rounded = (tempC * 10.0).roundToInt() / 10.0
        val str = formatOneDecimal(rounded)
        val gap = 6
        val midY = (digitH - thick) / 2
        val endPad = (thick + 1) / 2
        val hLen = digitW - endPad * 2
        val vTopLen = midY + thick / 2 - endPad
        val vBotY = midY + thick / 2 + 1
        val vBotLen = digitH - endPad - vBotY
        var cx = x

        for (ch in str) {
            if (ch == '.') {
                val dotX = cx
                val dotY = y + digitH - thick
                // Pass 1: 1px outline around chamfered dot
                drawChamferedDot(buf, dotX - 1, dotY - 1, thick + 2, outline, outline, outline)
                // Pass 2: lit chamfered dot
                drawChamferedDot(buf, dotX, dotY, thick, edge, core, hi)
                cx += thick + gap
                continue
            }
            if (ch == '-') {
                val mw = maxOf(thick * 2 + 2, digitW - 10)
                val bar = SegBar(cx, y + midY, mw, thick, horizontal = true)
                drawBarOutline(buf, bar, outline)
                drawChamferedBar(buf, bar, edge, core, hi)
                cx += mw + gap
                continue
            }
            val mask = SEG_MASKS[ch] ?: continue
            val bars = ArrayList<SegBar>(7)
            if ((mask and (1 shl 0)) != 0) bars.add(SegBar(cx + endPad, y, hLen, thick, true))                          // A
            if ((mask and (1 shl 1)) != 0) bars.add(SegBar(cx + digitW - thick, y + endPad, thick, vTopLen, false))   // B
            if ((mask and (1 shl 2)) != 0) bars.add(SegBar(cx + digitW - thick, y + vBotY, thick, vBotLen, false))    // C
            if ((mask and (1 shl 3)) != 0) bars.add(SegBar(cx + endPad, y + digitH - thick, hLen, thick, true))       // D
            if ((mask and (1 shl 4)) != 0) bars.add(SegBar(cx, y + vBotY, thick, vBotLen, false))                     // E
            if ((mask and (1 shl 5)) != 0) bars.add(SegBar(cx, y + endPad, thick, vTopLen, false))                    // F
            if ((mask and (1 shl 6)) != 0) bars.add(SegBar(cx + endPad, y + midY, hLen, thick, true))                 // G

            // Pass 1: unified silhouette outline behind all active bars
            for (b in bars) drawBarOutline(buf, b, outline)
            // Pass 2: crisp chamfered glowing bars
            for (b in bars) drawChamferedBar(buf, b, edge, core, hi)
            cx += digitW + gap
        }

        // Matching 7x7 chamfered degree ring (open center shows sky outline cleanly)
        val dr = 7
        drawChamferedRing(buf, cx, y, dr, outline, edge, core, hi)
        cx += dr + 4

        if (showUnit) {
            // Matching bevelled chamfered 'C' unit (10x15, thick=3)
            val cBars = listOf(
                SegBar(cx + 2, y, 7, 3, true),
                SegBar(cx, y + 2, 3, 11, false),
                SegBar(cx + 2, y + 12, 7, 3, true)
            )
            for (b in cBars) drawBarOutline(buf, b, outline)
            for (b in cBars) drawChamferedBar(buf, b, edge, core, hi)
            cx += 10
        }
        return cx
    }

    /**
     * Draw right-aligned HH:MM time using crisp disjoint 7-segment bars and 2-pass outlining.
     * At compact sizes (thick <= 2), uses solid-core 2px bars with clean 1px corner gaps so
     * segments stay razor-sharp without dark border mud.
     */
    fun drawSegTime(
        buf: PixelBuffer,
        timeStr: String,
        rightX: Int,
        y: Int,
        palette: WeatherPalette,
        digitW: Int = 10,
        digitH: Int = 16,
        thick: Int = 2,
        segColors: SegColors = amberSegColors(palette)
    ): Int {
        val gap = if (digitW <= 12) 3 else 4
        val colonW = thick
        var totalW = 0
        for (i in timeStr.indices) {
            val ch = timeStr[i]
            totalW += if (ch == ':') colonW else digitW
            if (i < timeStr.lastIndex) totalW += gap
        }
        val startX = rightX - totalW
        val solidMode = thick <= 2
        val midY = (digitH - thick) / 2
        val endPad = if (solidMode) thick else (thick + 1) / 2
        val hLen = digitW - endPad * 2
        val vTopLen = if (solidMode) midY - endPad else midY + thick / 2 - endPad
        val vBotY = if (solidMode) midY + thick else midY + thick / 2 + 1
        val vBotLen = digitH - endPad - vBotY
        var cx = startX

        for (ch in timeStr) {
            if (ch == ':') {
                val topDotY = y + if (solidMode) 4 else digitH / 3 - thick / 2
                val botDotY = y + if (solidMode) digitH - 4 - thick else (digitH * 2) / 3 - thick / 2
                if (solidMode) {
                    buf.fillRect(cx - 1, topDotY - 1, thick + 2, thick + 2, segColors.outline)
                    buf.fillRect(cx - 1, botDotY - 1, thick + 2, thick + 2, segColors.outline)
                    buf.fillRect(cx, topDotY, thick, thick, segColors.core)
                    buf.fillRect(cx, botDotY, thick, thick, segColors.core)
                } else {
                    drawChamferedDot(buf, cx - 1, topDotY - 1, thick + 2, segColors.outline, segColors.outline, segColors.outline)
                    drawChamferedDot(buf, cx - 1, botDotY - 1, thick + 2, segColors.outline, segColors.outline, segColors.outline)
                    drawChamferedDot(buf, cx, topDotY, thick, segColors.edge, segColors.core, segColors.hi)
                    drawChamferedDot(buf, cx, botDotY, thick, segColors.edge, segColors.core, segColors.hi)
                }
                cx += colonW + gap
                continue
            }
            val mask = SEG_MASKS[ch] ?: continue
            val bars = ArrayList<SegBar>(7)
            if ((mask and (1 shl 0)) != 0) bars.add(SegBar(cx + endPad, y, hLen, thick, true))
            if ((mask and (1 shl 1)) != 0) bars.add(SegBar(cx + digitW - thick, y + endPad, thick, vTopLen, false))
            if ((mask and (1 shl 2)) != 0) bars.add(SegBar(cx + digitW - thick, y + vBotY, thick, vBotLen, false))
            if ((mask and (1 shl 3)) != 0) bars.add(SegBar(cx + endPad, y + digitH - thick, hLen, thick, true))
            if ((mask and (1 shl 4)) != 0) bars.add(SegBar(cx, y + vBotY, thick, vBotLen, false))
            if ((mask and (1 shl 5)) != 0) bars.add(SegBar(cx, y + endPad, thick, vTopLen, false))
            if ((mask and (1 shl 6)) != 0) bars.add(SegBar(cx + endPad, y + midY, hLen, thick, true))

            if (solidMode) {
                for (b in bars) buf.fillRect(b.x - 1, b.y - 1, b.w + 2, b.h + 2, segColors.outline)
                for (b in bars) buf.fillRect(b.x, b.y, b.w, b.h, segColors.core)
            } else {
                for (b in bars) drawBarOutline(buf, b, segColors.outline)
                for (b in bars) drawChamferedBar(buf, b, segColors.edge, segColors.core, segColors.hi)
            }
            cx += digitW + gap
        }
        return startX
    }

    /** Measure pixel width of a compact solid-core 7-segment string. */
    fun measureSegString(str: String, digitW: Int = 8, thick: Int = 2, gap: Int = 3): Int {
        var totalW = 0
        for (i in str.indices) {
            val ch = str[i]
            val cw = segCharWidth(ch, digitW, thick)
            if (cw <= 0) continue
            totalW += cw
            if (i < str.lastIndex) {
                totalW += if (ch == '.' && str[i + 1] == '.') 1 else gap
            }
        }
        return totalW
    }

    /**
     * Draw compact numeric/symbol strings using crisp disjoint solid-core 2px 7-segment bars.
     * Supports 0-9, '-', '+', '.', ':', '°', '%', and ' '.
     * Passes outlineColor = 0 inside dark deck cells for clean unoutlined bars.
     */
    fun drawSegString(
        buf: PixelBuffer,
        str: String,
        x: Int,
        y: Int,
        color: Int,
        digitW: Int = 8,
        digitH: Int = 14,
        thick: Int = 2,
        gap: Int = 3,
        align: Align = Align.LEFT,
        outlineColor: Int = 0
    ): Int {
        val totalW = measureSegString(str, digitW, thick, gap)
        var cx = when (align) {
            Align.LEFT -> x
            Align.CENTER -> x - totalW / 2
            Align.RIGHT -> x - totalW
        }
        val hasOutline = (outlineColor ushr 24) != 0
        val midY = (digitH - thick) / 2
        val endPad = thick
        val hLen = (digitW - endPad * 2).coerceAtLeast(2)
        val vTopLen = (midY - endPad).coerceAtLeast(2)
        val vBotY = midY + thick
        val vBotLen = (digitH - endPad - vBotY).coerceAtLeast(2)

        for (i in str.indices) {
            val ch = str[i]
            val cw = segCharWidth(ch, digitW, thick)
            if (cw <= 0) continue
            when (ch) {
                ' ' -> Unit
                '.' -> {
                    val dy = y + digitH - thick
                    if (hasOutline) buf.fillRect(cx - 1, dy - 1, thick + 2, thick + 2, outlineColor)
                    buf.fillRect(cx, dy, thick, thick, color)
                }
                ':' -> {
                    val topY = y + 3
                    val botY = y + digitH - 3 - thick
                    if (hasOutline) {
                        buf.fillRect(cx - 1, topY - 1, thick + 2, thick + 2, outlineColor)
                        buf.fillRect(cx - 1, botY - 1, thick + 2, thick + 2, outlineColor)
                    }
                    buf.fillRect(cx, topY, thick, thick, color)
                    buf.fillRect(cx, botY, thick, thick, color)
                }
                '-' -> {
                    if (hasOutline) buf.fillRect(cx - 1, y + midY - 1, cw + 2, thick + 2, outlineColor)
                    buf.fillRect(cx, y + midY, cw, thick, color)
                }
                '+' -> {
                    val crossMid = cx + (cw - thick) / 2
                    val armY = y + midY - (cw - thick) / 2
                    if (hasOutline) {
                        buf.fillRect(cx - 1, y + midY - 1, cw + 2, thick + 2, outlineColor)
                        buf.fillRect(crossMid - 1, armY - 1, thick + 2, cw + 2, outlineColor)
                    }
                    buf.fillRect(cx, y + midY, cw, thick, color)
                    buf.fillRect(crossMid, armY, thick, cw, color)
                }
                '°' -> {
                    if (hasOutline) buf.fillRect(cx - 1, y - 1, 6, 6, outlineColor)
                    buf.fillRect(cx, y, 4, 1, color)
                    buf.fillRect(cx, y + 3, 4, 1, color)
                    buf.fillRect(cx, y + 1, 1, 2, color)
                    buf.fillRect(cx + 3, y + 1, 1, 2, color)
                }
                '%' -> {
                    val x0 = cx
                    val y0 = y + 1
                    val x1 = cx + 5
                    val y1 = y + digitH - 4
                    if (hasOutline) {
                        buf.fillRect(x0 - 1, y0 - 1, 5, 5, outlineColor)
                        buf.fillRect(x1 - 1, y1 - 1, 5, 5, outlineColor)
                        buf.drawLine(cx + 6, y + 1, cx + 1, y + digitH - 2, outlineColor)
                        buf.drawLine(cx + 7, y + 1, cx + 2, y + digitH - 2, outlineColor)
                    }
                    buf.drawLine(cx + 6, y + 1, cx + 1, y + digitH - 2, color)
                    buf.drawLine(cx + 7, y + 1, cx + 2, y + digitH - 2, color)
                    buf.fillRect(x0, y0, 3, 1, color)
                    buf.fillRect(x0, y0 + 2, 3, 1, color)
                    buf.fillRect(x0, y0 + 1, 1, 1, color)
                    buf.fillRect(x0 + 2, y0 + 1, 1, 1, color)
                    buf.fillRect(x1, y1, 3, 1, color)
                    buf.fillRect(x1, y1 + 2, 3, 1, color)
                    buf.fillRect(x1, y1 + 1, 1, 1, color)
                    buf.fillRect(x1 + 2, y1 + 1, 1, 1, color)
                }
                else -> {
                    val mask = SEG_MASKS[ch]
                    if (mask != null) {
                        val bars = ArrayList<SegBar>(7)
                        if ((mask and (1 shl 0)) != 0) bars.add(SegBar(cx + endPad, y, hLen, thick, true))
                        if ((mask and (1 shl 1)) != 0) bars.add(SegBar(cx + digitW - thick, y + endPad, thick, vTopLen, false))
                        if ((mask and (1 shl 2)) != 0) bars.add(SegBar(cx + digitW - thick, y + vBotY, thick, vBotLen, false))
                        if ((mask and (1 shl 3)) != 0) bars.add(SegBar(cx + endPad, y + digitH - thick, hLen, thick, true))
                        if ((mask and (1 shl 4)) != 0) bars.add(SegBar(cx, y + vBotY, thick, vBotLen, false))
                        if ((mask and (1 shl 5)) != 0) bars.add(SegBar(cx, y + endPad, thick, vTopLen, false))
                        if ((mask and (1 shl 6)) != 0) bars.add(SegBar(cx + endPad, y + midY, hLen, thick, true))
                        if (hasOutline) {
                            for (b in bars) buf.fillRect(b.x - 1, b.y - 1, b.w + 2, b.h + 2, outlineColor)
                        }
                        for (b in bars) buf.fillRect(b.x, b.y, b.w, b.h, color)
                    }
                }
            }
            cx += cw + if (i < str.lastIndex && ch == '.' && str[i + 1] == '.') 1 else gap
        }
        return cx
    }

    private fun segCharWidth(ch: Char, digitW: Int, thick: Int): Int = when (ch) {
        in '0'..'9' -> digitW
        '-' -> (digitW - 2).coerceAtLeast(4)
        '+' -> (digitW - 1).coerceAtLeast(5)
        '.', ':' -> thick
        '°' -> 4
        '%' -> 8
        ' ' -> (digitW / 2).coerceAtLeast(3)
        else -> 0
    }

    /**
     * Native 1px-resolution 11x19 chamfered industrial pixel font (2px strokes, clipped outer corners,
     * subtle top highlight, 2-pass 1px outline). Matches the precision look of the 7-segment display
     * without upscaled 5x7 blockiness.
     */
    fun drawDisplayText(
        buf: PixelBuffer,
        text: String,
        rightX: Int,
        y: Int,
        color: Int,
        hiColor: Int,
        outlineColor: Int
    ): Int {
        val s = text.uppercase()
        val gap = 3
        val spaceW = 6
        val glyphW = 11
        var totalW = 0
        for (i in s.indices) {
            totalW += if (s[i] == ' ') spaceW else glyphW
            if (i < s.lastIndex) totalW += gap
        }
        val startX = rightX - totalW
        var cx = startX
        for (ch in s) {
            if (ch == ' ') {
                cx += spaceW + gap
                continue
            }
            val rects = displayGlyphRects(ch)
            // Pass 1: unified 1px outline silhouette
            for (r in rects) {
                buf.fillRect(cx + r[0] - 1, y + r[1] - 1, r[2] + 2, r[3] + 2, outlineColor)
            }
            // Pass 2: crisp 2px industrial stroke fill + subtle 1px highlight on top edges
            for (r in rects) {
                buf.fillRect(cx + r[0], y + r[1], r[2], r[3], color)
                if (r[1] == 0 && r[2] >= 4 && r[3] == 2) {
                    buf.fillRect(cx + r[0], y, r[2], 1, hiColor)
                }
            }
            cx += glyphW + gap
        }
        return startX
    }

    // Each rect is [x, y, w, h] inside an 11x19 native pixel cell (2px strokes, clipped 45° corners).
    private fun displayGlyphRects(ch: Char): List<IntArray> = when (ch) {
        '0' -> listOf(intArrayOf(2, 0, 7, 2), intArrayOf(2, 17, 7, 2), intArrayOf(0, 2, 2, 15), intArrayOf(9, 2, 2, 15))
        '1' -> listOf(intArrayOf(5, 0, 2, 19), intArrayOf(3, 2, 2, 2), intArrayOf(2, 17, 8, 2))
        '2' -> listOf(intArrayOf(2, 0, 7, 2), intArrayOf(9, 2, 2, 6), intArrayOf(2, 8, 7, 2), intArrayOf(0, 10, 2, 7), intArrayOf(0, 17, 11, 2))
        '3' -> listOf(intArrayOf(0, 0, 9, 2), intArrayOf(9, 2, 2, 6), intArrayOf(2, 8, 7, 2), intArrayOf(9, 10, 2, 7), intArrayOf(0, 17, 9, 2))
        '4' -> listOf(intArrayOf(0, 0, 2, 9), intArrayOf(0, 8, 11, 2), intArrayOf(9, 0, 2, 19))
        '5' -> listOf(intArrayOf(0, 0, 11, 2), intArrayOf(0, 2, 2, 6), intArrayOf(0, 8, 9, 2), intArrayOf(9, 10, 2, 7), intArrayOf(0, 17, 9, 2))
        '6' -> listOf(intArrayOf(2, 0, 9, 2), intArrayOf(0, 2, 2, 15), intArrayOf(2, 8, 7, 2), intArrayOf(9, 10, 2, 7), intArrayOf(2, 17, 7, 2))
        '7' -> listOf(intArrayOf(0, 0, 11, 2), intArrayOf(9, 2, 2, 5), intArrayOf(7, 7, 2, 4), intArrayOf(5, 11, 2, 4), intArrayOf(3, 15, 2, 4))
        '8' -> listOf(intArrayOf(2, 0, 7, 2), intArrayOf(2, 8, 7, 2), intArrayOf(2, 17, 7, 2), intArrayOf(0, 2, 2, 6), intArrayOf(9, 2, 2, 6), intArrayOf(0, 10, 2, 7), intArrayOf(9, 10, 2, 7))
        '9' -> listOf(intArrayOf(2, 0, 7, 2), intArrayOf(0, 2, 2, 6), intArrayOf(2, 8, 7, 2), intArrayOf(9, 2, 2, 15), intArrayOf(0, 17, 9, 2))
        'A' -> listOf(intArrayOf(2, 0, 7, 2), intArrayOf(0, 2, 2, 17), intArrayOf(9, 2, 2, 17), intArrayOf(2, 9, 7, 2))
        'B' -> listOf(intArrayOf(0, 0, 2, 19), intArrayOf(2, 0, 7, 2), intArrayOf(2, 8, 7, 2), intArrayOf(2, 17, 7, 2), intArrayOf(9, 2, 2, 6), intArrayOf(9, 10, 2, 7))
        'C' -> listOf(intArrayOf(2, 0, 9, 2), intArrayOf(0, 2, 2, 15), intArrayOf(2, 17, 9, 2))
        'D' -> listOf(intArrayOf(0, 0, 2, 19), intArrayOf(2, 0, 7, 2), intArrayOf(2, 17, 7, 2), intArrayOf(9, 2, 2, 15))
        'E' -> listOf(intArrayOf(0, 0, 2, 19), intArrayOf(2, 0, 9, 2), intArrayOf(2, 8, 7, 2), intArrayOf(2, 17, 9, 2))
        'F' -> listOf(intArrayOf(0, 0, 2, 19), intArrayOf(2, 0, 9, 2), intArrayOf(2, 8, 7, 2))
        'G' -> listOf(intArrayOf(2, 0, 9, 2), intArrayOf(0, 2, 2, 15), intArrayOf(2, 17, 7, 2), intArrayOf(9, 10, 2, 7), intArrayOf(5, 9, 6, 2))
        'J' -> listOf(intArrayOf(9, 0, 2, 17), intArrayOf(2, 17, 7, 2), intArrayOf(0, 12, 2, 5))
        'L' -> listOf(intArrayOf(0, 0, 2, 19), intArrayOf(2, 17, 9, 2))
        'M' -> listOf(intArrayOf(0, 0, 2, 19), intArrayOf(9, 0, 2, 19), intArrayOf(2, 2, 2, 3), intArrayOf(7, 2, 2, 3), intArrayOf(4, 5, 3, 3))
        'N' -> listOf(intArrayOf(0, 0, 2, 19), intArrayOf(9, 0, 2, 19), intArrayOf(2, 3, 2, 4), intArrayOf(4, 7, 2, 4), intArrayOf(6, 11, 2, 4), intArrayOf(7, 13, 2, 4))
        'O' -> listOf(intArrayOf(2, 0, 7, 2), intArrayOf(2, 17, 7, 2), intArrayOf(0, 2, 2, 15), intArrayOf(9, 2, 2, 15))
        'P' -> listOf(intArrayOf(0, 0, 2, 19), intArrayOf(2, 0, 7, 2), intArrayOf(2, 8, 7, 2), intArrayOf(9, 2, 2, 6))
        'R' -> listOf(intArrayOf(0, 0, 2, 19), intArrayOf(2, 0, 7, 2), intArrayOf(2, 8, 7, 2), intArrayOf(9, 2, 2, 6), intArrayOf(5, 10, 2, 3), intArrayOf(7, 13, 2, 3), intArrayOf(9, 16, 2, 3))
        'S' -> listOf(intArrayOf(2, 0, 9, 2), intArrayOf(0, 2, 2, 6), intArrayOf(2, 8, 7, 2), intArrayOf(9, 10, 2, 7), intArrayOf(0, 17, 9, 2))
        'T' -> listOf(intArrayOf(0, 0, 11, 2), intArrayOf(4, 2, 3, 17))
        'U' -> listOf(intArrayOf(0, 0, 2, 17), intArrayOf(9, 0, 2, 17), intArrayOf(2, 17, 7, 2))
        'V' -> listOf(intArrayOf(0, 0, 2, 12), intArrayOf(9, 0, 2, 12), intArrayOf(2, 12, 2, 4), intArrayOf(7, 12, 2, 4), intArrayOf(4, 16, 3, 3))
        'Y' -> listOf(intArrayOf(0, 0, 2, 7), intArrayOf(9, 0, 2, 7), intArrayOf(2, 7, 2, 3), intArrayOf(7, 7, 2, 3), intArrayOf(4, 10, 3, 9))
        else -> listOf(intArrayOf(2, 8, 7, 2))
    }

    private data class SegBar(
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int,
        val horizontal: Boolean
    )

    private fun chamferInset(pos: Int, span: Int): Int {
        val maxInset = if (span >= 5) 2 else 1
        val dEdge = minOf(pos, span - 1 - pos)
        return (maxInset - dEdge).coerceAtLeast(0)
    }

    private fun drawBarOutline(buf: PixelBuffer, b: SegBar, outline: Int) {
        if (b.horizontal) {
            for (row in 0 until b.h) {
                val inset = chamferInset(row, b.h)
                val x0 = b.x + inset
                val segW = b.w - inset * 2
                if (segW <= 0) continue
                buf.fillRect(x0 - 1, b.y + row - 1, segW + 2, 3, outline)
            }
        } else {
            for (col in 0 until b.w) {
                val inset = chamferInset(col, b.w)
                val y0 = b.y + inset
                val segH = b.h - inset * 2
                if (segH <= 0) continue
                buf.fillRect(b.x + col - 1, y0 - 1, 3, segH + 2, outline)
            }
        }
    }

    private fun drawChamferedBar(
        buf: PixelBuffer,
        b: SegBar,
        edge: Int,
        core: Int,
        hi: Int
    ) {
        if (b.horizontal) {
            for (row in 0 until b.h) {
                val inset = chamferInset(row, b.h)
                val x0 = b.x + inset
                val segW = b.w - inset * 2
                if (segW <= 0) continue
                val isEdgeRow = row == 0 || row == b.h - 1
                buf.fillRect(x0, b.y + row, segW, 1, if (isEdgeRow) edge else core)
                if (!isEdgeRow) {
                    buf.setPixel(x0, b.y + row, edge)
                    buf.setPixel(x0 + segW - 1, b.y + row, edge)
                }
            }
            if (b.w >= 6 && b.h >= 5) {
                buf.fillRect(b.x + 2, b.y + 1, b.w - 4, 1, hi)
            } else if (b.w >= 5 && b.h == 3) {
                buf.fillRect(b.x + 2, b.y + 1, minOf(3, b.w - 4), 1, hi)
            }
        } else {
            for (col in 0 until b.w) {
                val inset = chamferInset(col, b.w)
                val y0 = b.y + inset
                val segH = b.h - inset * 2
                if (segH <= 0) continue
                val isEdgeCol = col == 0 || col == b.w - 1
                buf.fillRect(b.x + col, y0, 1, segH, if (isEdgeCol) edge else core)
                if (!isEdgeCol) {
                    buf.setPixel(b.x + col, y0, edge)
                    buf.setPixel(b.x + col, y0 + segH - 1, edge)
                }
            }
            if (b.h >= 6 && b.w >= 5) {
                buf.fillRect(b.x + 1, b.y + 2, 1, b.h - 4, hi)
            } else if (b.h >= 5 && b.w == 3) {
                buf.fillRect(b.x + 1, b.y + 2, 1, minOf(3, b.h - 4), hi)
            }
        }
    }

    private fun drawChamferedDot(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        size: Int,
        edge: Int,
        core: Int,
        hi: Int
    ) {
        for (row in 0 until size) {
            val inset = if (row == 0 || row == size - 1) 1 else 0
            val w = size - inset * 2
            val isEdge = row == 0 || row == size - 1
            buf.fillRect(x + inset, y + row, w, 1, if (isEdge) edge else core)
            if (!isEdge) {
                buf.setPixel(x + inset, y + row, edge)
                buf.setPixel(x + inset + w - 1, y + row, edge)
            }
        }
        if (size >= 5) buf.setPixel(x + 1, y + 1, hi)
    }

    private fun drawChamferedRing(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        size: Int,
        outline: Int,
        edge: Int,
        core: Int,
        hi: Int
    ) {
        // Pass 1: outer silhouette
        for (row in 0 until size + 2) {
            val inset = if (row == 0 || row == size + 1) 1 else 0
            buf.fillRect(x - 1 + inset, y - 1 + row, size + 2 - inset * 2, 1, outline)
        }
        // Pass 2: bevelled ring
        for (row in 0 until size) {
            val inset = if (row == 0 || row == size - 1) 1 else 0
            val isEdge = row == 0 || row == size - 1
            val w = size - inset * 2
            buf.fillRect(x + inset, y + row, w, 1, if (isEdge) edge else core)
            if (!isEdge) {
                buf.setPixel(x + inset, y + row, edge)
                buf.setPixel(x + inset + w - 1, y + row, edge)
            }
        }
        // Crisp 1px inner highlight on top-left interior edge
        buf.fillRect(x + 2, y + 1, size - 4, 1, hi)
        // Hollow interior cutout in outline color (matches sky cleanly)
        buf.fillRect(x + 2, y + 2, size - 4, size - 4, outline)
    }

    fun formatOneDecimal(value: Double): String {
        val neg = value < 0.0
        val tenths = kotlin.math.abs((value * 10.0).roundToInt())
        val whole = tenths / 10
        val frac = tenths % 10
        return (if (neg && tenths != 0) "-" else "") + "$whole.$frac"
    }

    fun formatSignedOneDecimal(value: Double): String {
        val sign = if (value > 0.0) "+" else ""
        return sign + formatOneDecimal(value)
    }
}
