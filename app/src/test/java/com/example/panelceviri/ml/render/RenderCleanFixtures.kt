package com.example.panelceviri.ml.render

import com.example.panelceviri.domain.analysis.BubbleBox
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sqrt

/** Bir temizleme fixture'ı: kırpım pikselleri + doğrulanacak piksel kümeleri. */
data class RenderCleanFixture(
    val pixels: IntArray,
    val width: Int,
    val height: Int,
    /** Harf gövdeleri (silinmesi gereken siyah/açık boya). */
    val letterPixels: Set<Int>,
    /** A/B/O/D gibi kapalı harflerin iç boşlukları (boyanmamalı). */
    val holePixels: Set<Int>,
    /** Baloncuk çerçevesi (korunmalı). */
    val framePixels: Set<Int>,
    /** Sıkı FREE_TEXT/FALLBACK kutusu. */
    val tightRect: BubbleBox,
    /** ONNX BUBBLE kutusu (oval sınırlayıcı kutu). */
    val ovalBox: BubbleBox,
    /** Harf gövdelerinin çevresindeki antialias halkası (dilatasyonla boyanmalı). */
    val aaPixels: Set<Int> = emptySet(),
    /** Baskın renkten ~36 mesafedeki koyulaşmış zemin halkası (bgFlood sınıfı). */
    val haloPixels: Set<Int> = emptySet(),
    /** Sıkı kutunun sağ/alt kenarını aşan ince harf gövdeleri. */
    val edgePixels: Set<Int> = emptySet(),
) {
    fun x(index: Int): Int = index % width
    fun y(index: Int): Int = index / width
}

/**
 * Cihazdaki gerçek hatayı taklit eden fixture'lar (10-b düzeltmesi).
 *
 * [forward]: koyu/dokulu sayfa çevresi (exterior flood'a takılmayan 2×2 dama),
 * beyaz oval, siyah çerçeve ve sıkı kutu içinde açık (I/W/S) + kapalı delikli
 * (A/B/O/D) siyah harfler. Eski kod çevredeki koyu damayı "interior" sayıp
 * baskın rengi siyah seçiyordu; yeni kod histogramı kutu içiyle sınırlar.
 *
 * [inverse]: siyah zemin + açık harfler + açık çevre; düzeltmenin aşırıya
 * kaçmadığını (baskın rengin bu kez koyu kalması gerektiğini) doğrular.
 */
object RenderCleanFixtures {

    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BLACK = 0xFF000000.toInt()
    private const val BASE = 0xFF1E1E1E.toInt()
    private const val DARK_A = 0xFF000000.toInt()
    private const val DARK_B = 0xFF3C3C3C.toInt()
    private const val INVERSE_BASE = 0xFFE6E6E6.toInt()
    private const val INVERSE_FRAME = 0xFF808080.toInt()
    private const val INVERSE_LETTER = 0xFFF0F0F0.toInt()
    private const val YELLOW = 0xFFFFD700.toInt()
    private const val GREY_GROUND = 0xFFD7D7D7.toInt()
    private const val DARK_EDGE = 0xFF1B2134.toInt()
    private const val TEAL_EDGE = 0xFF14505A.toInt()
    private const val AA_RING_1 = 0xFFB9B9B9.toInt()
    private const val AA_RING_2 = 0xFFC8C8C8.toInt()
    private const val HALO_RING = 0xFFC2C2C2.toInt()

    private fun put(pixels: IntArray, width: Int, x: Int, y: Int, color: Int) {
        pixels[y * width + x] = color
    }

    private fun fill(
        pixels: IntArray,
        width: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        color: Int,
        record: MutableSet<Int>? = null,
    ) {
        for (y in top until bottom) {
            for (x in left until right) {
                put(pixels, width, x, y, color)
                record?.add(y * width + x)
            }
        }
    }

    private fun record(rect: BubbleBox, width: Int, into: MutableSet<Int>) {
        for (y in rect.top until rect.bottom) {
            for (x in rect.left until rect.right) {
                into.add(y * width + x)
            }
        }
    }

    /**
     * Sıkı kutu içindeki harf bloğu: açık (I/W/S) ve kapalı delikli (A/B/O/D)
     * harfler + kutunun dört kenarına değen ince çizgiler. Koordinatlar 200×140
     * tuvalde (72,52)-(128,88) sıkı kutusuna göredir.
     */
    private fun drawLetterBlock(
        pixels: IntArray,
        w: Int,
        color: Int,
        letters: MutableSet<Int>,
        holes: MutableSet<Int>,
    ) {
        fun stroke(left: Int, top: Int, right: Int, bottom: Int) =
            fill(pixels, w, left, top, right, bottom, color, letters)

        // Açık harfler (I / W / S).
        stroke(75, 55, 78, 67) // I
        stroke(83, 55, 85, 67) // W sol
        stroke(87, 55, 89, 67)
        stroke(91, 55, 93, 67)
        stroke(95, 55, 97, 67) // W sağ
        stroke(100, 55, 110, 57) // S üst
        stroke(100, 57, 102, 61) // S sol
        stroke(100, 61, 110, 63) // S orta
        stroke(108, 63, 110, 67) // S sağ
        stroke(100, 67, 110, 69) // S alt

        // Kapalı harfler (A / B / O / D) — delikleri kaydet.
        // A
        stroke(73, 72, 85, 74)
        stroke(73, 72, 75, 86)
        stroke(83, 72, 85, 86)
        stroke(73, 79, 85, 81)
        record(BubbleBox(75, 74, 83, 79), w, holes)
        // B (iki delik)
        stroke(89, 72, 91, 86)
        stroke(89, 72, 99, 74)
        stroke(89, 78, 99, 80)
        stroke(89, 84, 99, 86)
        stroke(97, 72, 99, 86)
        record(BubbleBox(91, 74, 97, 78), w, holes)
        record(BubbleBox(91, 80, 97, 84), w, holes)
        // O
        stroke(104, 72, 106, 86)
        stroke(114, 72, 116, 86)
        stroke(104, 72, 116, 74)
        stroke(104, 84, 116, 86)
        record(BubbleBox(106, 74, 114, 84), w, holes)
        // D
        stroke(118, 72, 120, 86)
        stroke(118, 72, 128, 74)
        stroke(118, 84, 128, 86)
        stroke(126, 74, 128, 84)
        record(BubbleBox(120, 74, 126, 84), w, holes)

        // Sıkı kutunun kenarlarına değen ince harf çizgileri.
        stroke(72, 60, 75, 70) // sol kenar
        stroke(125, 60, 128, 70) // sağ kenar
        stroke(95, 52, 106, 55) // üst kenar
        stroke(95, 85, 106, 88) // alt kenar

        holes.removeAll(letters)
    }

    fun forward(): RenderCleanFixture {
        val w = 200
        val h = 140
        val pixels = IntArray(w * h)

        // 1) Dokulu koyu çevre: 2×2 dama. Komşu bloklar arası renk mesafesi
        //    tolere edilemeyecek kadar büyük; exterior flood çevreye yayılamaz.
        for (y in 0 until h) {
            for (x in 0 until w) {
                val even = ((x / 2) + (y / 2)) % 2 == 0
                pixels[y * w + x] = if (even) DARK_A else DARK_B
            }
        }

        val cx = 100.0
        val cy = 70.0
        val rx = 50.0
        val ry = 34.0

        // 2) Çerçevenin dışında flood'a açık taban halkası (kalın) + yatay koridorlar.
        //    Koridor sayesinde halka crop kenarından ulaşılabilir olur; böylece
        //    gerçek baloncuk çerçevesi "exterior'a bitişik" sayılır ve korunur.
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dx = (x - cx) / rx
                val dy = (y - cy) / ry
                val d = sqrt(dx * dx + dy * dy)
                if (d > 1.0 && d <= 1.22) put(pixels, w, x, y, BASE)
            }
        }
        fill(pixels, w, 0, 67, 43, 74, BASE)
        fill(pixels, w, 158, 67, w, 74, BASE)

        val framePixels = mutableSetOf<Int>()
        // 3) Beyaz oval + kalın siyah çerçeve.
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dx = (x - cx) / rx
                val dy = (y - cy) / ry
                val d = sqrt(dx * dx + dy * dy)
                when {
                    d < 0.84 -> put(pixels, w, x, y, WHITE)
                    d <= 1.0 -> {
                        put(pixels, w, x, y, BLACK)
                        framePixels += y * w + x
                    }
                }
            }
        }

        val letters = mutableSetOf<Int>()
        val holes = mutableSetOf<Int>()
        drawLetterBlock(pixels, w, BLACK, letters, holes)

        return RenderCleanFixture(
            pixels = pixels,
            width = w,
            height = h,
            letterPixels = letters,
            holePixels = holes,
            framePixels = framePixels,
            tightRect = BubbleBox(72, 52, 128, 88),
            ovalBox = BubbleBox(50, 36, 150, 104),
        )
    }

    fun inverse(): RenderCleanFixture {
        val w = 160
        val h = 120
        val pixels = IntArray(w * h) { INVERSE_BASE }
        val cx = 80.0
        val cy = 60.0
        val rx = 40.0
        val ry = 28.0

        val framePixels = mutableSetOf<Int>()
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dx = (x - cx) / rx
                val dy = (y - cy) / ry
                val d = sqrt(dx * dx + dy * dy)
                when {
                    d < 0.80 -> put(pixels, w, x, y, BLACK)
                    d <= 1.0 -> {
                        put(pixels, w, x, y, INVERSE_FRAME)
                        framePixels += y * w + x
                    }
                }
            }
        }

        val letters = mutableSetOf<Int>()
        val holes = mutableSetOf<Int>()
        fun stroke(left: Int, top: Int, right: Int, bottom: Int) =
            fill(pixels, w, left, top, right, bottom, INVERSE_LETTER, letters)

        // A (kapalı)
        stroke(68, 50, 80, 52)
        stroke(68, 50, 70, 66)
        stroke(78, 50, 80, 66)
        stroke(68, 59, 80, 61)
        record(BubbleBox(71, 53, 77, 59), w, holes)
        // O (kapalı)
        stroke(84, 50, 86, 66)
        stroke(94, 50, 96, 66)
        stroke(84, 50, 96, 52)
        stroke(84, 64, 96, 66)
        record(BubbleBox(86, 52, 94, 64), w, holes)

        holes.removeAll(letters)
        return RenderCleanFixture(
            pixels = pixels,
            width = w,
            height = h,
            letterPixels = letters,
            holePixels = holes,
            framePixels = framePixels,
            tightRect = BubbleBox(62, 44, 98, 76),
            ovalBox = BubbleBox(40, 32, 120, 88),
        )
    }

    /**
     * "Büyük beyaz baloncuk içi": kırpımın 4 kenarı da tamamen beyaz; kırpımda
     * siyah oval çerçeve YOK. Ortada siyah A/B/O/D/I/W/S harfleri. Cihazdaki
     * hatanın asıl senaryosu: flood beyaz zeminin tamamını exterior yapmamalı,
     * dominant beyaz kalmalı ve harfler (delikler değil) temizlenmeli.
     */
    fun bigWhiteBubble(): RenderCleanFixture {
        val w = 200
        val h = 140
        val pixels = IntArray(w * h) { WHITE }
        val letters = mutableSetOf<Int>()
        val holes = mutableSetOf<Int>()
        drawLetterBlock(pixels, w, BLACK, letters, holes)
        return RenderCleanFixture(
            pixels = pixels,
            width = w,
            height = h,
            letterPixels = letters,
            holePixels = holes,
            framePixels = emptySet(),
            tightRect = BubbleBox(72, 52, 128, 88),
            ovalBox = BubbleBox(50, 36, 150, 104),
        )
    }

    /**
     * "Siyah bant içi": kırpımın 4 kenarı da tamamen siyah; ortada sarı harfler.
     * Flood siyah bandı exterior yapmamalı, dominant siyah kalmalı ve açık
     * harfler koyu opak temizlenmeli.
     */
    fun blackBand(): RenderCleanFixture {
        val w = 200
        val h = 140
        val pixels = IntArray(w * h) { BLACK }
        val letters = mutableSetOf<Int>()
        val holes = mutableSetOf<Int>()
        drawLetterBlock(pixels, w, YELLOW, letters, holes)
        return RenderCleanFixture(
            pixels = pixels,
            width = w,
            height = h,
            letterPixels = letters,
            holePixels = holes,
            framePixels = emptySet(),
            tightRect = BubbleBox(72, 52, 128, 88),
            ovalBox = BubbleBox(50, 36, 150, 104),
        )
    }

    /**
     * "Sızıntılı kontur" (cihaz hatası): iç/dış zemin aynı gri, kenarlarda koyu
     * dış çizim ve oval çerçevenin alt-sağında bir boşluk. Exterior flood degrade
     * koridordan (sıkıştırılmış/antialias kenar geçişi taklidi) boşluğa ulaşıp
     * baloncuk zeminini exterior yapar; harfler interior'da izole kalır ve
     * düzeltilmezse tamamı "duvar" sayılıp maske boş çıkar. Taban 200×140'ta
     * çizilip piksel bilgisi korunarak 2× büyütülür (gerçek sayfa ölçeği).
     */
    fun leakyOutline(): RenderCleanFixture {
        val bw = 200
        val bh = 140
        val base = IntArray(bw * bh) { GREY_GROUND }

        // Kenarlarda koyu dış çizim (flood tohumları).
        fill(base, bw, 0, 0, 44, 26, DARK_EDGE)
        fill(base, bw, 156, 0, bw, 20, TEAL_EDGE)

        // Degrade koridor: alt kenardan (koyu) ovalin alt-sağ boşluğuna (gri);
        // komşu adım mesafeleri küçük olduğu için flood koridorda ilerleyebilir.
        for (y in 96 until bh) {
            val fraction = (bh - 1 - y).toFloat() / (bh - 1 - 96).toFloat()
            val ch = (46 + (215 - 46) * fraction).toInt().coerceIn(0, 255)
            val color = (0xFF shl 24) or (ch shl 16) or (ch shl 8) or ch
            for (x in 128..130) base[y * bw + x] = color
        }

        // Denetimli boyutlu mini harf bloğu: O (kapalı delikli) + I (açık) +
        // sıkı kutunun kenarlarına değen çizgiler. En büyük interior bileşeni
        // (O gövde + deliği) kapalı-kontur eşiğinin altında kalmalıdır.
        val letters = mutableSetOf<Int>()
        val holes = mutableSetOf<Int>()
        fun stroke(left: Int, top: Int, right: Int, bottom: Int) =
            fill(base, bw, left, top, right, bottom, BLACK, letters)

        stroke(82, 58, 84, 70) // O sol
        stroke(90, 58, 92, 70) // O sağ
        stroke(82, 58, 92, 60) // O üst
        stroke(82, 68, 92, 70) // O alt
        record(BubbleBox(84, 60, 90, 68), bw, holes)
        stroke(104, 58, 106, 70) // I
        // J: çevresine dist~36 koyulaşmış zemin halkası çizilecek harf.
        val jPixels = mutableSetOf<Int>()
        fill(base, bw, 112, 58, 114, 70, BLACK, jPixels)
        letters.addAll(jPixels)
        stroke(72, 62, 75, 72) // sol kenar
        stroke(125, 62, 128, 72) // sağ kenar
        stroke(96, 52, 107, 55) // üst kenar
        stroke(96, 85, 107, 88) // alt kenar
        holes.removeAll(letters)

        // Harf çevresinde iki kademeli antialias halkası: dış halka komşu
        // adımlarla flood'a açık, iç halka baskın renkten yeterince uzak.
        fun neighbors8(idx: Int): List<Int> {
            val x = idx % bw
            val y = idx / bw
            val out = mutableListOf<Int>()
            for (dy in -1..1) {
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    val ny = y + dy
                    if (nx in 0 until bw && ny in 0 until bh) out += ny * bw + nx
                }
            }
            return out
        }

        val ring1 = mutableSetOf<Int>()
        for (idx in letters) {
            for (nb in neighbors8(idx)) {
                if (nb !in letters && nb !in holes) ring1 += nb
            }
        }
        val ring2 = mutableSetOf<Int>()
        for (idx in ring1) {
            for (nb in neighbors8(idx)) {
                if (nb !in letters && nb !in holes && nb !in ring1) {
                    ring2 += nb
                }
            }
        }
        for (idx in ring2) base[idx] = AA_RING_2
        for (idx in ring1) base[idx] = AA_RING_1

        // J halkası bgFlood sınıfında (dist~36) yeniden boyanır ve aaPixels'ten
        // ayrılır: harf çevresindeki koyulaşmış zemin de dominantla eşitlenmeli.
        val haloBase = mutableSetOf<Int>()
        for (idx in jPixels) {
            for (nb in neighbors8(idx)) {
                if (nb !in letters && nb !in holes) haloBase += nb
            }
        }
        for (idx in haloBase) base[idx] = HALO_RING
        ring1.removeAll(haloBase)

        // 2× büyütme (en yakın komşu): kümeler birlikte taşınır.
        val scale = 2
        val w = bw * scale
        val h = bh * scale
        val pixels = IntArray(w * h)
        for (y in 0 until bh) {
            for (x in 0 until bw) {
                val c = base[y * bw + x]
                for (dy in 0 until scale) {
                    for (dx in 0 until scale) {
                        pixels[(y * scale + dy) * w + (x * scale + dx)] = c
                    }
                }
            }
        }

        fun upscaleSet(src: Set<Int>): Set<Int> {
            val out = mutableSetOf<Int>()
            for (idx in src) {
                val x = idx % bw
                val y = idx / bw
                for (dy in 0 until scale) {
                    for (dx in 0 until scale) {
                        out += (y * scale + dy) * w + (x * scale + dx)
                    }
                }
            }
            return out
        }

        // Çerçeve son ölçekte ince çizilir: asıl boşluk alt-sağda; karşıt küçük
        // boşluk en büyük çerçeve parçasını kapalı-kontur eşiğinin (%2) altında
        // tutar (gerçek sayfada da hat kuyruk birleşiminde bölünür).
        val framePixels = mutableSetOf<Int>()
        val fcx = 200.0
        val fcy = 140.0
        val frx = 100.0
        val fry = 68.0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dx = (x - fcx) / frx
                val dy = (y - fcy) / fry
                val d = sqrt(dx * dx + dy * dy)
                if (d > 0.98 && d <= 1.0) {
                    val angle = atan2(y - fcy, x - fcx) * 180.0 / PI
                    if (angle in 30.0..75.0 || angle in -165.0..-120.0) continue
                    put(pixels, w, x, y, BLACK)
                    framePixels += y * w + x
                }
            }
        }

        // Sıkı kutunun sağ (x=256) ve alt (y=176) kenarını 3px aşan ince
        // harfler (son ölçekte): erozyonda çekirdekleri kaybolur.
        val edgePixels = mutableSetOf<Int>()
        fill(pixels, w, 253, 148, 259, 152, BLACK, edgePixels)
        fill(pixels, w, 180, 173, 184, 179, BLACK, edgePixels)

        return RenderCleanFixture(
            pixels = pixels,
            width = w,
            height = h,
            letterPixels = upscaleSet(letters),
            holePixels = upscaleSet(holes),
            framePixels = framePixels,
            tightRect = BubbleBox(144, 104, 256, 176),
            ovalBox = BubbleBox(100, 72, 300, 208),
            aaPixels = upscaleSet(ring1),
            haloPixels = upscaleSet(haloBase),
            edgePixels = edgePixels,
        )
    }
}
