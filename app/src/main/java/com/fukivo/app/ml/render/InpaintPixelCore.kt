package com.fukivo.app.ml.render

import com.fukivo.app.domain.analysis.BubbleBox
import com.fukivo.app.domain.render.BubbleShapeKind
import com.fukivo.app.domain.render.CleanMethod
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Çekirdek girdisi: kırpılmış bölge pikselleri üzerinde çalışır (sayfa koordinatı değil, kırpım koordinatı). */
data class InpaintCoreParams(
    /** Baloncuk kutusu, kırpım koordinatlarında. */
    val bubbleRect: BubbleBox,
    val touchesTop: Boolean = false,
    val touchesBottom: Boolean = false,
    /** FALLBACK veya STITCH kaynağı: %10 dışa genişletme toleransı (#31). */
    val fallbackLike: Boolean = false,
    /** ONNX BUBBLE: asla FRAMELESS yoluna düşmez, kimlik OVAL_BUBBLE (#26). */
    val onnxBubble: Boolean = false,
    val forcedMethod: CleanMethod = CleanMethod.AUTO,
    /** Kapalı kontur doğrulandıysa (oyuk/LIR koşulu için). */
    val contourVerified: Boolean = false,
    /** Baloncuk metin açısı (derece); |angle|>=12 ise maske döndürülmüş kutuyla sınırlanır. */
    val angleDeg: Float = 0f,
    /**
     * Kutu bir konuşma baloncuğu mu? ONNX_TEXT sıkı kutusu da (fallbackLike=false,
     * onnxBubble=false) konuşma baloncuğudur; çerçeve koruması buna göre çalışır.
     */
    val isBubbleType: Boolean = onnxBubble || contourVerified,
)

data class InpaintCoreResult(
    /** Kırpım boyutunda maske; true = silinecek/fill edilecek piksel. */
    val mask: BooleanArray,
    val dominantBg: Int,
    /** Çözümlenmiş yöntem: SOLID veya TELEA. */
    val method: CleanMethod,
    /** Metin yerleşimi için hedef dikdörtgen (kırpım koordinatında). */
    val targetRect: BubbleBox,
    val carvedCorner: Boolean,
    val shape: BubbleShapeKind,
    /** Tanı sayaçları (maske=0 günlüğü için). */
    val enclosedRegion: Boolean = false,
    val floodActive: Boolean = false,
    val glyphCount: Int = 0,
    val wallCount: Int = 0,
    val maskCount: Int = 0,
    /** Teşhis: enclosedRegion sonrası nihai kapalı bölge kararı. */
    val effectiveEnclosed: Boolean = false,
    /** Teşhis: exterior kutu içindeki baskın zemine sızdı. */
    val leakedIntoRect: Boolean = false,
    /** Teşhis: sızıntıda rect içi exterior sınıflandırmada yok sayıldı. */
    val ignoreRectExterior: Boolean = false,
    /** Teşhis: çerçeve benzeri kutu (ONNX baloncuk veya doğrulanmış kontur). */
    val frameLike: Boolean = false,
    /** Konuşma baloncuğu mu (çerçeve koruması bu bayrağa göre çalışır). */
    val isBubbleType: Boolean = false,
    /** Teşhis: çekirdeğe giren baloncuk dikdörtgeni (kırpım koordinatı). */
    val bubbleRect: BubbleBox = BubbleBox(0, 0, 0, 0),
    /** Teşhis: duvar sayılan bileşen maskesi (yalnız gözlem; sahip çağıran). */
    val wallMask: BooleanArray? = null,
    /** Yalnız harf glif gövdeleri (duvar ve zemin hariç); mürekkep rengi örneklemesi için. */
    val letterGlyph: BooleanArray? = null,
    /** Teşhis: resolveMethod sayaçları (SOLID/TELEA kararı). */
    val nearCount: Int = 0,
    val midCount: Int = 0,
    val flatness: Float? = null,
    val ringFlatness: Float? = null,
    /** Kutu içi çizim/orta-ton oranı (LaMa maske yarıçapı kararı için). */
    val artworkRatio: Float = 0f,
    /** Kutu içi baskın zemine yakın piksel oranı (LaMa aday kararı için). */
    val nearRatio: Float = 0f,
)

/**
 * Temizleme çekirdeği (saf Kotlin, OpenCV/Bitmap bağımlılığı yok).
 *
 * Sıra: kaba (filtresiz) exterior flood ile kapalı kontur tespiti → baskın arka plan
 * (flood zemini yuttuysa kutunun flood'a gitmiş zemin rengi, kapalı kontur varsa
 * interior, yoksa ham kutu histogramı) → dominanttan farklı kenarlardan exterior
 * flood → 5×5 çoklu tohumlu bgFlood → interior glif kümesi →
 * 2px dengeli (açma) erozyon + kenar-bağlı bileşen filtresi → 3px renkli harf
 * dilatasyonu. Parlaklık bazlı duvar atlaması yapılmaz;
 * yalnızca gerçek bağlı kontur bileşenleri (borderConnectedWallMask) ve
 * removedContourMask korunur, tüm izole iç harf gövdeleri maskelenir (#30).
 */
object InpaintPixelCore {

    const val BASE_EXTERIOR_TOLERANCE = 42f
    const val FALLBACK_TOLERANCE_FACTOR = 1.10f
    const val BG_TOLERANCE = 48f
    const val GLYPH_TOLERANCE = 56f

    /** Baskın zemin oranı bunun altındaysa SOLID güvenli değildir (LaMa adayı). */
    const val MIN_NEAR_RATIO = 0.58f

    /** Açık konturlu çizim üstü kutularında tek renk kapısını aşan çizim oranı. */
    const val OPEN_ARTWORK_LAMA_MIN_RATIO = 0.15f

    /** Çizim oranı bunun üstündeyse SOLID yerine LaMa adayına yönlendir. */
    const val MAX_ARTWORK_RATIO = 0.22f

    /** Kutu %68+ saf tek renkse parlak renkli yazı çizim sayılmaz; SOLID kalır. */
    const val SINGLE_COLOR_NEAR_RATIO = 0.68f
    const val GHOST_CLEANUP_TOLERANCE = 28f
    const val COLORED_CHROMA = 28

    /**
     * Exterior flood sonrası "gerçek interior bölgesi" eşiği: en büyük interior
     * bileşeni kırpımın bu oranından küçükse flood yalnız ince harf gövdelerini
     * bırakmıştır, yani kapalı kontur yoktur ve flood zemini yutmuştur.
     */
    const val ENCLOSED_REGION_MIN_FRACTION = 0.02f

    /** Çekirdeksiz karma bileşen ayrımında çerçeve sayılan kenar bandı (px). */
    const val FRAME_SPLIT_BAND_PX = 6

    /** Dolgun kitle sayılmak için bbox doluluk oranı (harf iskeletleri bunun altında kalır). */
    const val SOLID_MASS_FILL = 0.85f

    /** Dolgun kitle kuralının devreye girdiği en küçük kutu alanı payı. */
    const val SOLID_MASS_MIN_FRACTION = 0.20f

    /**
     * Kapalı kontur dalında baskın rengi ham kutu histogramından almaya karar
     * verme eşiği: bir rengin kutu içindeki piksellerinin bu kadarı kaba flood'a
     * gittiyse o renk zemin, interior ise yalnız mürekkebi bırakmıştır.
     */
    const val GROUND_FLOODED_MIN_FRACTION = 0.60f

    /** Ham histogramda zemin adayı için gereken en küçük piksel payı (kutu alanına göre). */
    private const val MIN_FLOODED_BUCKET_FRACTION = 0.05f

    /** Flood'a gitmiş zemin adayının kutu alanındaki en küçük payı. */
    private const val MIN_GROUND_SHARE = 0.30f

    /**
     * Interior baskın renginin "katı zemin" sayılması için 2 px erozyondan sonra
     * kutu alanının en az bu kadarını kaplaması gerekir. İnce/uzun harf gövdeleri
     * erozyonda küçülür; dolu zemin bölgesi ayakta kalır. Bu ayrım, flood zemini
     * yuttuğunda interior'un yalnız mürekkebi göstermesini yakalar.
     */
    const val SOLID_CORE_MIN_FRACTION = 0.08f

    /**
     * Interior baskın renginin en büyük bileşeninin kutu alanına oranı için alt
     * sınır: gerçek zemin kutuyu doldurur, mürekkep yalnız küçük bileşen bırakır.
     */
    private const val MIN_DOMINANT_SHARE = 0.25f

    fun exteriorTolerance(fallbackLike: Boolean): Float =
        if (fallbackLike) BASE_EXTERIOR_TOLERANCE * FALLBACK_TOLERANCE_FACTOR
        else BASE_EXTERIOR_TOLERANCE

    /**
     * Kırpım genişletme (#31): FALLBACK/STITCH kutularında komşu-sınırlı geniş
     * bağlam (+%35 veya 45px, büyüğü). ONNX kutularında küçük pay. Sayfa sınırına kenetlenir.
     */
    fun expandCropRect(box: BubbleBox, fallbackLike: Boolean, pageWidth: Int, pageHeight: Int): BubbleBox {
        val (padX, padY) = if (fallbackLike) {
            maxOf((box.width * 0.35).toInt(), 45) to maxOf((box.height * 0.35).toInt(), 45)
        } else {
            12 to 12
        }
        return BubbleBox.of(
            box.left - padX,
            box.top - padY,
            box.right + padX,
            box.bottom + padY,
        ).clampTo(pageWidth.coerceAtLeast(1), pageHeight.coerceAtLeast(1))
            .let { clamped ->
                // Kenetleme kutuyu küçültmemeli: genişlik/yükseklik korunur (sayfa dışındaysa kaydırılır).
                val w = clamped.width.coerceAtMost(pageWidth)
                val h = clamped.height.coerceAtMost(pageHeight)
                val l = clamped.left.coerceIn(0, max(0, pageWidth - w))
                val t = clamped.top.coerceIn(0, max(0, pageHeight - h))
                BubbleBox(l, t, l + w, t + h)
            }
    }

    fun compute(pixels: IntArray, width: Int, height: Int, params: InpaintCoreParams): InpaintCoreResult {
        require(width > 0 && height > 0 && pixels.size >= width * height) { "Geçersiz kırpım" }
        val n = width * height
        val rect = params.bubbleRect

        // Çalışma alanı: FALLBACK benzeri kutularda sıkı kutu yerine genişletilmiş
        // kırpım bağlamı (harf taşmaları da temizlensin); ONNX'te baloncuk kutusu.
        val workRect = if (params.fallbackLike) BubbleBox(0, 0, width, height) else rect
        fun inWork(x: Int, y: Int) =
            x in workRect.left until workRect.right && y in workRect.top until workRect.bottom

        // 1) Kaba (tohum filtresiz) flood: kırpım kenarlarından yayılan dış alan.
        //    Bu sonuç iki soruyu yanıtlar: kapalı bir baloncuk konturu var mı ve
        //    flood baloncuk zeminini yuttu mu?
        val tolerance = exteriorTolerance(params.fallbackLike)
        val roughExterior = floodFromBorders(pixels, width, height, tolerance, dominantBg = null)
        val roughInterior = BooleanArray(n) { !roughExterior[it] }

        // Kaba flood geriye ince harf gövdelerinden başka bir bölge bırakmadıysa
        // (en büyük interior bileşeni kırpımın %2'sinden küçükse) kırpım kenarları da
        // baloncuk zeminindendi: flood zemini "exterior" saymış, interior tabanlı
        // baskın renk yalnız mürekkebi (harfleri/delikleri) gösterir.
        val enclosedRegion = hasComponentAtLeast(
            roughInterior,
            width,
            height,
            limit = max(16, (n * ENCLOSED_REGION_MIN_FRACTION).toInt()),
        )

        // 2) Baskın arka plan rengi.
        //    - Kapalı kontur varsa flood zemini kesmiştir; baskın renk interior ∩ kutu
        //      çoğunluğudur (dokulu sayfa çevresi histogramı ele geçirmez).
        //    - Ancak flood zemini kutu içinde de yuttuysa interior yalnız mürekkebi
        //      bırakır; interior histogramı o zaman harfi "baskın renk" seçer. Bunu
        //      ayırt etmek için interior baskın renginin "katı zemin çekirdeği" ölçülür:
        //      dolu zemin 2 px erozyonda kutu alanının belirgin bir kısmını korur,
        //      ince/uzun harf gövdeleri koruyamaz. Zemin değilse flood'a gitmiş
        //      (gerçek zemin) renk, yoksa ham kutu çoğunluğu kullanılır.
        //    - Kontur yoksa (kırpım büyük baloncuğun/siyah bandın içinde) baskın renk
        //      kutunun HAM histogramından alınır (metin kutusunda çoğunluk arka plandır).
        var dominantBg: Int
        var exterior: BooleanArray
        if (enclosedRegion) {
            val interiorDominant =
                dominantFromInterior(pixels, width, height, roughInterior, rect, workRect)
            val rawDominant = dominantFromRect(pixels, width, height, rect, workRect)
            val interiorIsGround = interiorDominant == rawDominant ||
                (solidCoreFraction(pixels, width, height, rect, interiorDominant) >=
                    SOLID_CORE_MIN_FRACTION &&
                    dominantShare(pixels, width, height, roughInterior, interiorDominant, rect) >=
                    MIN_DOMINANT_SHARE)
            if (interiorIsGround) {
                dominantBg = interiorDominant
                exterior = roughExterior
            } else {
                dominantBg = floodedGroundColor(pixels, width, height, rect, roughExterior)
                    ?: rawDominant
                exterior = floodFromBorders(pixels, width, height, tolerance, dominantBg)
            }
        } else {
            dominantBg = dominantFromRect(pixels, width, height, rect, workRect)
            // Kenarlar dominant renkteyse hiç tohum olmaz: zemin yanlışlıkla exterior
            // sayılmaz; interior tüm çalışma alanı kalır ve bgFlood zemini doldurur.
            exterior = floodFromBorders(pixels, width, height, tolerance, dominantBg)
        }
        val floodActive = exterior.any { it }
        val interior = BooleanArray(n) { !exterior[it] }
        // Kaba flood kapalı bölge bırakmasa da nihai flood (dominant renkle)
        // bırakabilir: çerçeve koruması bayat bayrakla çalışmasın.
        val effectiveEnclosed = enclosedRegion || (
            floodActive && hasComponentAtLeast(
                interior,
                width,
                height,
                limit = max(16, (n * ENCLOSED_REGION_MIN_FRACTION).toInt()),
            )
        )

        // Sızıntı durumu: exterior kutu içindeki baskın renkli zemine sızmışsa
        // (kontur boşluğu/tüylü kenar + aynı renk iç/dış zemin) harf
        // bileşenleri bu yüzden duvar sanılmamalı; dilatasyon ve hedef hesabı
        // da kutu içinde zemini interior kabul etmelidir. Kapalı kontur
        // bölgesinde de görülebilir (kontur kırığından sızan ince cep).
        fun inRect(x: Int, y: Int, pad: Int = 0): Boolean =
            x in rect.left - pad until rect.right + pad &&
                y in rect.top - pad until rect.bottom + pad

        val leakedIntoRect = (0 until n).any { i ->
            exterior[i] && inRect(i % width, i / width) &&
                colorDistance(pixels[i], dominantBg) <= BG_TOLERANCE
        }

        // 3) bgFlood: tohumlardan baskın renge yakın piksellere yayılma (çalışma alanı içinde).
        val bgFlood = floodSeeds(pixels, width, height, rect, workRect, dominantBg)

        // 4) Glif kümesi: interior içinde baskın renkten uzak pikseller (harfler + çerçeve).
        val glyph = BooleanArray(n) { i ->
            val x = i % width
            val y = i / width
            // Sızıntıda kutu içi harf kenarları flood yüzünden interior dışına
            // düşebilir; rect içindeki alan güvenli kabul edilir (harfler silinsin).
            val safeArea = interior[i] || (leakedIntoRect && inRect(x, y))
            safeArea && inWork(x, y) && colorDistance(pixels[i], dominantBg) > GLYPH_TOLERANCE
        }

        // 5) Erozyon yalnızca bileşen sınıflandırmasında köprü kırıcıdır (kesik kenar
        //    istisnası dahil); nihai maske aşındırılmamış orijinal bileşenlerden gelir,
        //    böylece ince (2-3px) harf gövdeleri de %100 silinir.
        val eroded = erode(glyph, width, height, rect, params.touchesTop, params.touchesBottom, radius = 2)

        // 6) Bileşen sınıflandırması: duvar = exterior'a bitişik bileşenler ve
        //    (yalnızca ONNX/doğrulanmış konturda) kutu kenarına değenler. Sıkı
        //    FREE_TEXT kutusunda kenara değen harfler duvar sayılmaz.
        //    Flood hiç çalışmadıysa (kenarlar dominant renkte) kutu dışında kalan glif
        //    bileşenleri gerçek baloncuk çerçevesidir; silinmemeleri için duvar sayılır.
        val (letterGlyph, wallMask) = classifyGlyphMask(
            glyph = glyph,
            eroded = eroded,
            interior = interior,
            width = width,
            height = height,
            rect = rect,
            pixels = pixels,
            dominantBg = dominantBg,
            frameLike = params.onnxBubble || params.contourVerified,
            protectOutsideRect = !floodActive,
            fallbackLike = params.fallbackLike,
            // Sınıflandırma eski davranışı korur: yalnız kapalı konturun
            // doğrulanamadığı sızıntıda rect içi exterior yok sayılır; kapalı
            // konturda çerçeve korunur (sızıntı yalnız dilatasyon/nihai kapıda
            // ve hedef hesabında dikkate alınır).
            ignoreRectExterior = leakedIntoRect && !effectiveEnclosed,
            enclosedRegion = effectiveEnclosed,
            isBubbleType = params.isBubbleType,
            leakedIntoRect = leakedIntoRect,
        )

        // 7) Antialias dilatasyonu: harf maskesini interior içinde, duvarın dışında
        //    2px büyüt (gri hale kalsın diye); renkli harflerde 3px. Çerçeve aşınmaz.
        //    Sızıntıda kutu içindeki exterior pikseller de interior sayılır;
        //    böylece dilatasyon ve nihai kapı harf çevresindeki antialias
        //    bandında kesilmez (duvar yine hariç, yarıçap yine sınırlı).
        //    bgFlood pikselleri de bu 2px halkada baskın renkle eşitlenir;
        //    koyulaşmış zemin harf biçiminde hayalet iz bırakmaz.
        val mask = letterGlyph.copyOf()
        val interiorOrLeak = if (leakedIntoRect) {
            BooleanArray(n) { i -> interior[i] || inRect(i % width, i / width) }
        } else {
            interior
        }
        val allowedPlain = BooleanArray(n) { i -> interiorOrLeak[i] && !wallMask[i] }
        dilateInto(mask, allowedPlain, width, height, radius = 2)
        val allowedColored = BooleanArray(n) { i -> interiorOrLeak[i] && !wallMask[i] }
        dilateColoredInto(pixels, mask, allowedColored, width, height, radius = 3)
        // Eğik kutuda (|angle|>=12) maske döndürülmüş kutu+2px ile sınırlanır:
        // eksen hizalı kutu köşelerindeki parmak/ten pikselleri maskeye giremez.
        val useRotatedGate = !params.contourVerified && abs(params.angleDeg) >= 12f
        val rotRad = Math.toRadians(params.angleDeg.toDouble())
        val rotCos = kotlin.math.cos(rotRad).toFloat()
        val rotSin = kotlin.math.sin(rotRad).toFloat()
        val rectCenterX = rect.centerX
        val rectCenterY = rect.centerY
        fun inRotatedBox(x: Int, y: Int): Boolean {
            if (!useRotatedGate) return true
            val dx = x - rectCenterX
            val dy = y - rectCenterY
            val lx = dx * rotCos + dy * rotSin
            val ly = -dx * rotSin + dy * rotCos
            return abs(lx) <= rect.width / 2f + 2f && abs(ly) <= rect.height / 2f + 2f
        }

        for (i in 0 until n) {
            val x = i % width
            val y = i / width
            // Kontursuz kutuda maske orijinal kutu + 4px ile sınırlı kalır;
            // flood/glif sızıntısı kulak/saç gibi harf dışı alanlara taşmaz.
            val inOriginalBox = params.contourVerified || inRect(x, y, pad = 4)
            mask[i] = mask[i] && interiorOrLeak[i] && inWork(x, y) && !wallMask[i] &&
                inOriginalBox && inRotatedBox(x, y)
        }

        // 8) Yöntem kararı: arka plan düzse SOLID, değilse TELEA.
        val methodCounters = MethodCounters()
        val method = resolveMethod(
            forced = params.forcedMethod,
            pixels = pixels,
            width = width,
            height = height,
            rect = rect,
            dominantBg = dominantBg,
            enclosedRegion = effectiveEnclosed,
            isBubbleType = params.isBubbleType,
            counters = methodCounters,
        )

        // Düz zeminli (SOLID) baloncuklarda anti-alias ve JPEG hayalet izlerini temizle:
        // Yalnızca 28..56 hayalet bandı hedeflenir; gri dış köşeler (leakedIntoRect)
        // ve duvar maskesi (!wallMask) kesin olarak korunur.
        if (method == CleanMethod.SOLID) {
            val solidAllowed = BooleanArray(n) { i ->
                val x = i % width
                val y = i / width
                val inOriginalBox = params.contourVerified || inRect(x, y, pad = 4)
                val safeInterior = if (effectiveEnclosed && !leakedIntoRect) interior[i] else interiorOrLeak[i]
                safeInterior && inWork(x, y) && !wallMask[i] && inOriginalBox && inRotatedBox(x, y)
            }
            val ghostZone = if (effectiveEnclosed && !leakedIntoRect) {
                solidAllowed
            } else {
                // Sızıntılı/açık kutuda yalnızca gerçek harf gliflerinin 4px çevresi taranır;
                // kutu köşelerindeki gri dış alan asla beyaza boyanmaz.
                letterGlyph.copyOf().also { zone ->
                    dilateInto(zone, solidAllowed, width, height, radius = 4)
                }
            }
            for (i in 0 until n) {
                if (solidAllowed[i] && ghostZone[i] && !mask[i]) {
                    val x = i % width
                    val y = i / width
                    val d = colorDistance(pixels[i], dominantBg)
                    if (inRect(x, y, pad = 2) &&
                        d > GHOST_CLEANUP_TOLERANCE && d <= GLYPH_TOLERANCE
                    ) {
                        mask[i] = true
                    }
                }
            }
            dilateInto(mask, solidAllowed, width, height, radius = 2)
        }

        // 9) Hedef dikdörtgen: oyuk (LIR) / dikenli koruma / merkez dikdörtgen.
        val shape = when {
            params.onnxBubble -> BubbleShapeKind.OVAL_BUBBLE
            params.contourVerified -> BubbleShapeKind.ELLIPSE
            else -> BubbleShapeKind.RECTANGLE
        }
        // Hedef dikdörtgen: sızıntıda kutu içindeki zemin interior sayılır;
        // aksi halde satır doluluğu düşüp iç dikdörtgen merkez yedeğe küçülür.
        val interiorForTarget = if (leakedIntoRect && !params.contourVerified) {
            BooleanArray(n) { i ->
                interior[i] || (inRect(i % width, i / width) &&
                    colorDistance(pixels[i], dominantBg) <= BG_TOLERANCE)
            }
        } else {
            interior
        }
        val (computedTarget, carved) = computeTargetRect(
            interior = interiorForTarget,
            width = width,
            height = height,
            rect = rect,
            contourVerified = params.contourVerified,
            onnxBubble = params.onnxBubble,
        )
        // 10) Genişletme + dikey merkez kilidi (#53): sıkı kutu aynı düz
        // baloncuk zemininde duvara 6px kala genişletilir; sonra dikey merkez
        // bubble.box merkezinden >%15 uzaktaysa ona kilitlenir ve alt kenar
        // kontur bandının üstünde tutulur.
        // Oyuklu (LIR) hedefte genişletme/kilit yapılmaz: oyuk köşeye taşma olur,
        // asimetrik hedef kasten merkezden uzaktadır.
        val targetRect = if (carved) {
            computedTarget
        } else {
            val expanded = expandWithinFlatBg(
                candidate = computedTarget,
                interior = interiorForTarget,
                pixels = pixels,
                width = width,
                height = height,
                dominantBg = dominantBg,
            )
            // Sızıntılı genişletme sınırı (12.2 tabanı düzeltmesi): hedef,
            // baloncuk kutusunun en fazla max(4px, genişlik*0.15) kadar dışına
            // taşabilir; böylece düz zemin sızıntısı komşu baloncuklara geçmez.
            val clampedExpanded = clampExpansionToBubble(expanded, rect, effectiveEnclosed)
            lockVerticalCenter(clampedExpanded, rect, interiorForTarget, width)
        }

        return InpaintCoreResult(
            mask = mask,
            dominantBg = dominantBg,
            method = method,
            targetRect = targetRect,
            carvedCorner = carved,
            shape = shape,
            enclosedRegion = effectiveEnclosed,
            floodActive = floodActive,
            glyphCount = glyph.count { it },
            wallCount = wallMask.count { it },
            maskCount = mask.count { it },
            effectiveEnclosed = effectiveEnclosed,
            leakedIntoRect = leakedIntoRect,
            ignoreRectExterior = leakedIntoRect && !effectiveEnclosed,
            frameLike = params.onnxBubble || params.contourVerified,
            isBubbleType = params.isBubbleType,
            bubbleRect = rect,
            wallMask = wallMask,
            letterGlyph = letterGlyph,
            nearCount = methodCounters.near,
            midCount = methodCounters.mid,
            flatness = methodCounters.flatness,
            ringFlatness = methodCounters.ringFlatness,
            artworkRatio = methodCounters.artworkRatio ?: 0f,
            nearRatio = methodCounters.nearRatio ?: 0f,
        )
    }

    /** Güçlendirilmiş RGB + kroma mesafesi. */
    fun colorDistance(a: Int, b: Int): Float {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        val rgb = sqrt((dr * dr + dg * dg + db * db).toFloat())
        return rgb + 0.5f * abs(chroma(a) - chroma(b))
    }

    /**
     * Sıkı gerçek dış alan kuralı: interior asla dış alan değildir; dış piksel
     * yalnızca baskın renkten gerçekten farklıysa (sızmış beyaz zemin veya beyaz
     * antialias cebi değil) gerçek dış arka plandır.
     */
    internal fun strictExteriorPixel(isInterior: Boolean, pixel: Int, dominantBg: Int): Boolean =
        !isInterior && colorDistance(pixel, dominantBg) > BG_TOLERANCE

    fun chroma(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return max(r, max(g, b)) - min(r, min(g, b))
    }

    /**
     * Kırpım sınırlarından exterior flood.
     *
     * [dominantBg] verilirse yalnızca kenarda o renkten **farklı** pikseller tohumlanır:
     * kenarlar baloncuk zeminiyle aynıysa (büyük beyaz/siyah baloncuğun içindeki kırpım)
     * hiç tohum olmaz ve zemin yanlışlıkla "exterior" sayılmaz. [dominantBg] null ise
     * tüm kenar pikselleri tohumlanır (kaba flood: kapalı kontur tespiti için).
     */
    private fun floodFromBorders(
        pixels: IntArray,
        width: Int,
        height: Int,
        tolerance: Float,
        dominantBg: Int?,
    ): BooleanArray {
        val visited = BooleanArray(width * height)
        val queue = ArrayDeque<Int>()
        fun seed(i: Int) {
            if (visited[i]) return
            if (dominantBg != null && colorDistance(pixels[i], dominantBg) <= BG_TOLERANCE) return
            visited[i] = true
            queue.addLast(i)
        }
        for (x in 0 until width) {
            seed(x)
            seed((height - 1) * width + x)
        }
        for (y in 0 until height) {
            seed(y * width)
            seed(y * width + width - 1)
        }
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            val x = i % width
            val y = i / width
            val here = pixels[i]
            val neighbors = intArrayOf(
                if (x > 0) i - 1 else -1,
                if (x < width - 1) i + 1 else -1,
                if (y > 0) i - width else -1,
                if (y < height - 1) i + width else -1,
            )
            for (nb in neighbors) {
                if (nb >= 0 && !visited[nb] && colorDistance(pixels[nb], here) <= tolerance) {
                    visited[nb] = true
                    queue.addLast(nb)
                }
            }
        }
        return visited
    }

    private fun seedPoints(rect: BubbleBox): List<Pair<Int, Int>> {
        val points = mutableListOf<Pair<Int, Int>>()
        for (gy in 0 until 5) {
            for (gx in 0 until 5) {
                val x = rect.left + ((gx + 0.5) * rect.width / 5).toInt()
                val y = rect.top + ((gy + 0.5) * rect.height / 5).toInt()
                points += x.coerceIn(rect.left, (rect.right - 1).coerceAtLeast(rect.left)) to
                    y.coerceIn(rect.top, (rect.bottom - 1).coerceAtLeast(rect.top))
            }
        }
        return points
    }

    private fun dominantBackground(pixels: IntArray, width: Int, height: Int, rect: BubbleBox): Int {
        val seeds = seedPoints(rect).filter { (x, y) -> x in 0 until width && y in 0 until height }
        if (seeds.isEmpty()) return pixels.getOrElse(0) { 0xFFFFFFFF.toInt() }
        val counts = HashMap<Int, Int>()
        val sums = HashMap<Int, LongArray>()
        for ((x, y) in seeds) {
            val c = pixels[y * width + x]
            val key = ((c shr 16) and 0xF0) shl 20 or (((c shr 8) and 0xF0) shl 12) or ((c and 0xF0) shl 4)
            counts[key] = (counts[key] ?: 0) + 1
            val acc = sums.getOrPut(key) { LongArray(3) }
            acc[0] += (c shr 16) and 0xFF
            acc[1] += (c shr 8) and 0xFF
            acc[2] += c and 0xFF
        }
        val bestKey = counts.maxByOrNull { it.value }?.key ?: return pixels[seeds.first().let { it.second * width + it.first }]
        val acc = sums.getValue(bestKey)
        val count = counts.getValue(bestKey).toLong()
        val r = (acc[0] / count).toInt().coerceIn(0, 255)
        val g = (acc[1] / count).toInt().coerceIn(0, 255)
        val b = (acc[2] / count).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun floodSeeds(pixels: IntArray, width: Int, height: Int, seedRect: BubbleBox, bounds: BubbleBox, dominantBg: Int): BooleanArray {
        val visited = BooleanArray(width * height)
        val queue = ArrayDeque<Int>()
        for ((x, y) in seedPoints(seedRect)) {
            if (x !in 0 until width || y !in 0 until height) continue
            val i = y * width + x
            if (!visited[i] && colorDistance(pixels[i], dominantBg) <= BG_TOLERANCE) {
                visited[i] = true
                queue.addLast(i)
            }
        }
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            val x = i % width
            val y = i / width
            val neighbors = intArrayOf(
                if (x > 0) i - 1 else -1,
                if (x < width - 1) i + 1 else -1,
                if (y > 0) i - width else -1,
                if (y < height - 1) i + width else -1,
            )
            for (nb in neighbors) {
                if (nb < 0 || visited[nb]) continue
                val nx = nb % width
                val ny = nb / width
                if (nx in bounds.left until bounds.right && ny in bounds.top until bounds.bottom &&
                    colorDistance(pixels[nb], dominantBg) <= BG_TOLERANCE
                ) {
                    visited[nb] = true
                    queue.addLast(nb)
                }
            }
        }
        return visited
    }

    /**
     * Ham kutu histogramında, kaba flood'un **kutu içinde yuttuğu** zemin rengi.
     *
     * Kapalı kontur dalında interior histogramı flood zemini yuttuysa yalnız
     * mürekkebi görür ve baskın rengi harfe düşürür (küçük/kalın kutularda "O"
     * deliğinin boyanması). Zemin, tanımı gereği kutunun içinde exterior kalmış
     * renktir; bu yüzden aday, ham histogramda piksellerinin yeterli payı
     * exterior olan renktir. En çok exterior piksele sahip aday kazanır; böylece
     * ince antialias halkası değil gerçek zemin seçilir.
     *
     * Hiçbir aday eşiği geçmezse null döner (flood zemini yutmamıştır; interior
     * histogramı güvenilirdir).
     */
    private fun floodedGroundColor(
        pixels: IntArray,
        width: Int,
        height: Int,
        rect: BubbleBox,
        exterior: BooleanArray,
    ): Int? {
        val left = rect.left.coerceIn(0, width)
        val right = rect.right.coerceIn(left, width)
        val top = rect.top.coerceIn(0, height)
        val bottom = rect.bottom.coerceIn(top, height)
        val total = (right - left) * (bottom - top)
        if (total <= 0) return null

        val counts = HashMap<Int, Int>()
        val sums = HashMap<Int, LongArray>()
        for (y in top until bottom) {
            for (x in left until right) {
                val c = pixels[y * width + x]
                val key = ((c shr 16) and 0xF0) shl 20 or (((c shr 8) and 0xF0) shl 12) or ((c and 0xF0) shl 4)
                counts[key] = (counts[key] ?: 0) + 1
                val acc = sums.getOrPut(key) { LongArray(3) }
                acc[0] += (c shr 16) and 0xFF
                acc[1] += (c shr 8) and 0xFF
                acc[2] += c and 0xFF
            }
        }

        val minMatches = max(12, (total * MIN_FLOODED_BUCKET_FRACTION).toInt())
        val minGroundMatches = max(minMatches, (total * MIN_GROUND_SHARE).toInt())
        var best: Int? = null
        var bestMatches = 0
        for ((key, count) in counts) {
            if (count < minGroundMatches) continue
            val acc = sums.getValue(key)
            val bucketSize = count.toLong()
            val mean = (0xFF shl 24) or
                ((acc[0] / bucketSize).toInt().coerceIn(0, 255) shl 16) or
                ((acc[1] / bucketSize).toInt().coerceIn(0, 255) shl 8) or
                (acc[2] / bucketSize).toInt().coerceIn(0, 255)
            var matches = 0
            var flooded = 0
            for (y in top until bottom) {
                for (x in left until right) {
                    val i = y * width + x
                    if (colorDistance(pixels[i], mean) <= BG_TOLERANCE) {
                        matches++
                        if (exterior[i]) flooded++
                    }
                }
            }
            if (matches < minGroundMatches) continue
            val fraction = flooded.toFloat() / matches.toFloat()
            // En çok exterior piksel değil, kutu içinde EN BÜYÜK payı olan zemin
            // rengi kazanır: kırpımın içine sarkan sayfa dokusu yalnız kenardaysa
            // gerçek zeminin yerini almaz.
            if (fraction >= GROUND_FLOODED_MIN_FRACTION && matches > bestMatches) {
                bestMatches = matches
                best = mean
            }
        }
        return best
    }

    /**
     * [color] ile uyumlu interior piksellerinin en büyük bileşeninin kutu alanına
     * oranı. Gerçek baloncuk zemini kutuyu doldurur; mürekkep yalnız küçük
     * bileşenler bırakır.
     */
    private fun dominantShare(
        pixels: IntArray,
        width: Int,
        height: Int,
        interior: BooleanArray,
        color: Int,
        rect: BubbleBox,
    ): Float {
        val area = rect.area.toFloat().coerceAtLeast(1f)
        val matching = BooleanArray(pixels.size) { index ->
            interior[index] && colorDistance(pixels[index], color) <= BG_TOLERANCE
        }
        val largest = componentsOf(matching, width, height).maxOfOrNull { it.size } ?: 0
        return largest / area
    }

    /**
     * [color] piksellerinin 2 px erozyondan sonra kutu alanının ne kadarını
     * kapladığı (0..1). Dolu zemin bölgesi ayakta kalır; ince/uzun harf
     * gövdeleri erozyonda neredeyse tümüyle kaybolur.
     */
    private fun solidCoreFraction(
        pixels: IntArray,
        width: Int,
        height: Int,
        rect: BubbleBox,
        color: Int,
        radius: Int = 2,
    ): Float {
        val left = rect.left.coerceIn(0, width)
        val right = rect.right.coerceIn(left, width)
        val top = rect.top.coerceIn(0, height)
        val bottom = rect.bottom.coerceIn(top, height)
        val total = (right - left) * (bottom - top)
        if (total <= 0) return 0f

        fun solidAt(x: Int, y: Int): Boolean {
            for (dy in -radius..radius) {
                val ny = y + dy
                if (ny < 0 || ny >= height) return false
                for (dx in -radius..radius) {
                    val nx = x + dx
                    if (nx < 0 || nx >= width) return false
                    if (colorDistance(pixels[ny * width + nx], color) > BG_TOLERANCE) return false
                }
            }
            return true
        }

        var core = 0
        for (y in top until bottom) {
            for (x in left until right) {
                if (colorDistance(pixels[y * width + x], color) <= BG_TOLERANCE && solidAt(x, y)) {
                    core++
                }
            }
        }
        return core.toFloat() / total.toFloat()
    }

    /**
     * Baskın arka plan rengi: **kutunun ham piksel histogramı** (interior filtresi yok).
     *
     * Metin kutusunda piksellerin çoğunluğu (%70-85) arka plandır: beyaz baloncukta
     * beyaz, siyah bantta siyah. Interior'a bağlı histogram, kırpım kenarları baloncuk
     * zeminiyle aynı renkteyse (flood tüm zemini exterior sayar) yalnız harf gövdelerini
     * ve kapalı harf deliklerini görüp yanlış renk (mürekkep) seçiyordu. Kutu tamamen
     * boşsa tohum tabanlı [dominantBackground] kullanılır.
     */
    private fun dominantFromRect(
        pixels: IntArray,
        width: Int,
        height: Int,
        rect: BubbleBox,
        workRect: BubbleBox,
    ): Int {
        val counts = HashMap<Int, Int>()
        val sums = HashMap<Int, LongArray>()

        fun accumulate(x: Int, y: Int) {
            val c = pixels[y * width + x]
            val key = ((c shr 16) and 0xF0) shl 20 or (((c shr 8) and 0xF0) shl 12) or ((c and 0xF0) shl 4)
            counts[key] = (counts[key] ?: 0) + 1
            val acc = sums.getOrPut(key) { LongArray(3) }
            acc[0] += (c shr 16) and 0xFF
            acc[1] += (c shr 8) and 0xFF
            acc[2] += c and 0xFF
        }

        val fullLeft = rect.left.coerceIn(0, width)
        val fullRight = rect.right.coerceIn(fullLeft, width)
        val fullTop = rect.top.coerceIn(0, height)
        val fullBottom = rect.bottom.coerceIn(fullTop, height)
        // Merkez ağırlıklı: histogram kutunun merkez %50 alt-dikdörtgeninden alınır;
        // kenarlara taşan parmak/giyim pikselleri çoğunluğu ele geçiremez.
        val insetX = (fullRight - fullLeft) / 4
        val insetY = (fullBottom - fullTop) / 4
        val left = if (fullRight - fullLeft >= 8) fullLeft + insetX else fullLeft
        val right = if (fullRight - fullLeft >= 8) fullRight - insetX else fullRight
        val top = if (fullBottom - fullTop >= 8) fullTop + insetY else fullTop
        val bottom = if (fullBottom - fullTop >= 8) fullBottom - insetY else fullBottom
        for (y in top until bottom) {
            for (x in left until right) accumulate(x, y)
        }
        var bestKey = counts.maxByOrNull { it.value }?.key
            ?: return dominantBackground(pixels, width, height, workRect)
        // Merkez baskın rengin payı düşükse (yoğun metin) tam kutu histogramına düş.
        val centerTotal = counts.values.sum()
        if (centerTotal > 0 && (counts[bestKey] ?: 0).toFloat() / centerTotal < 0.35f &&
            (right - left < fullRight - fullLeft || bottom - top < fullBottom - fullTop)
        ) {
            counts.clear()
            sums.clear()
            for (y in fullTop until fullBottom) {
                for (x in fullLeft until fullRight) accumulate(x, y)
            }
            bestKey = counts.maxByOrNull { it.value }?.key
                ?: return dominantBackground(pixels, width, height, workRect)
        }
        val acc = sums.getValue(bestKey)
        val count = counts.getValue(bestKey).toLong()
        val r = (acc[0] / count).toInt().coerceIn(0, 255)
        val g = (acc[1] / count).toInt().coerceIn(0, 255)
        val b = (acc[2] / count).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * Baskın arka plan rengi: **yalnızca kutu içindeki** interior piksellerin çoğunluğu.
     *
     * Kapalı baloncuk konturu varsa exterior flood zemini keser; bu durumda interior
     * gerçek baloncuk zeminini içerir ve dokulu/çizimli sayfa çevresi histogramı ele
     * geçiremez. Kontur yoksa (flood zemini yuttuysa) interior yalnız harf gövdelerini
     * bırakır; o durumda [compute] ham kutu histogramını ([dominantFromRect]) kullanır.
     */
    private fun dominantFromInterior(
        pixels: IntArray,
        width: Int,
        height: Int,
        interior: BooleanArray,
        rect: BubbleBox,
        workRect: BubbleBox,
    ): Int {
        val counts = HashMap<Int, Int>()
        val sums = HashMap<Int, LongArray>()

        fun accumulate(x: Int, y: Int) {
            val c = pixels[y * width + x]
            val key = ((c shr 16) and 0xF0) shl 20 or (((c shr 8) and 0xF0) shl 12) or ((c and 0xF0) shl 4)
            counts[key] = (counts[key] ?: 0) + 1
            val acc = sums.getOrPut(key) { LongArray(3) }
            acc[0] += (c shr 16) and 0xFF
            acc[1] += (c shr 8) and 0xFF
            acc[2] += c and 0xFF
        }

        val left = rect.left.coerceIn(0, width)
        val right = rect.right.coerceIn(left, width)
        val top = rect.top.coerceIn(0, height)
        val bottom = rect.bottom.coerceIn(top, height)
        for (y in top until bottom) {
            for (x in left until right) {
                if (interior[y * width + x]) accumulate(x, y)
            }
        }
        if (counts.isEmpty()) {
            // Kutu tamamen exterior sayılmış: kutu pikselleri yine en güvenilir tahmindir.
            for (y in top until bottom) {
                for (x in left until right) accumulate(x, y)
            }
        }
        val bestKey = counts.maxByOrNull { it.value }?.key
            ?: return dominantBackground(pixels, width, height, workRect)
        val acc = sums.getValue(bestKey)
        val count = counts.getValue(bestKey).toLong()
        val r = (acc[0] / count).toInt().coerceIn(0, 255)
        val g = (acc[1] / count).toInt().coerceIn(0, 255)
        val b = (acc[2] / count).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun erode(source: BooleanArray, width: Int, height: Int, rect: BubbleBox, touchesTop: Boolean, touchesBottom: Boolean, radius: Int): BooleanArray {
        val out = BooleanArray(source.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val i = y * width + x
                if (!source[i]) continue
                // Kesik kenar istisnası: kutunun ilk/son satırları aşındırılmadan korunur (#21).
                val topEdge = touchesTop && y <= rect.top + radius
                val bottomEdge = touchesBottom && y >= rect.bottom - 1 - radius
                if (topEdge || bottomEdge) {
                    out[i] = true
                    continue
                }
                var all = true
                var dy = -radius
                while (dy <= radius && all) {
                    var dx = -radius
                    while (dx <= radius && all) {
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until width || ny !in 0 until height || !source[ny * width + nx]) {
                            all = false
                        }
                        dx++
                    }
                    dy++
                }
                out[i] = all
            }
        }
        return out
    }

    /**
     * [mask] içinde [limit] pikselden büyük bir bağlı bileşen var mı?
     *
     * Exterior flood sonrası interior yalnızca ince harf gövdelerinden oluşuyorsa
     * (kapalı kontur bırakmadıysa) false döner. Eşik aşıldığında arama erken biter.
     */
    private fun hasComponentAtLeast(mask: BooleanArray, width: Int, height: Int, limit: Int): Boolean {
        if (limit <= 0) return mask.any { it }
        val seen = BooleanArray(mask.size)
        val stack = IntArray(mask.size)
        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            var size = 0
            var top = 0
            stack[top++] = start
            seen[start] = true
            while (top > 0) {
                val i = stack[--top]
                size++
                val x = i % width
                val y = i / width
                if (x > 0 && mask[i - 1] && !seen[i - 1]) {
                    seen[i - 1] = true
                    stack[top++] = i - 1
                }
                if (x < width - 1 && mask[i + 1] && !seen[i + 1]) {
                    seen[i + 1] = true
                    stack[top++] = i + 1
                }
                if (y > 0 && mask[i - width] && !seen[i - width]) {
                    seen[i - width] = true
                    stack[top++] = i - width
                }
                if (y < height - 1 && mask[i + width] && !seen[i + width]) {
                    seen[i + width] = true
                    stack[top++] = i + width
                }
            }
            if (size >= limit) return true
        }
        return false
    }

    private fun componentsOf(source: BooleanArray, width: Int, height: Int): List<List<Int>> {
        val seen = BooleanArray(source.size)
        val result = mutableListOf<List<Int>>()
        val stack = ArrayDeque<Int>()
        for (start in source.indices) {
            if (!source[start] || seen[start]) continue
            val component = mutableListOf<Int>()
            seen[start] = true
            stack.addLast(start)
            while (stack.isNotEmpty()) {
                val i = stack.removeLast()
                component += i
                val x = i % width
                val y = i / width
                val neighbors = intArrayOf(
                    if (x > 0) i - 1 else -1,
                    if (x < width - 1) i + 1 else -1,
                    if (y > 0) i - width else -1,
                    if (y < height - 1) i + width else -1,
                )
                for (nb in neighbors) {
                    if (nb >= 0 && source[nb] && !seen[nb]) {
                        seen[nb] = true
                        stack.addLast(nb)
                    }
                }
            }
            result += component
        }
        return result
    }

    /**
     * Glif bileşenlerini duvar/harf diye sınıflandırır.
     *
     * Duvar = exterior'a bitişik bileşen (gerçek balon çerçevesi) veya yalnızca
     * çerçeve benzeri kutularda (ONNX BUBBLE / doğrulanmış kontur) kutu kenar
     * bandına değen bileşen. Erozyon çekirdekleri sınıflandırmada köprü kırıcıdır;
     * ince gövdeler orijinal bileşen üzerinden harf sayılır.
     *
     * [protectOutsideRect] (flood hiç çalışmadığında) kutuyla kesişmeyen glif
     * bileşenlerini duvar sayar: baloncuk zemini kırpım kenarlarıyla aynı renkteyse
     * exterior yoktur, kutu dışındaki gerçek çerçeve yanlışlıkla silinmemelidir.
     */
    private fun classifyGlyphMask(
        glyph: BooleanArray,
        eroded: BooleanArray,
        interior: BooleanArray,
        width: Int,
        height: Int,
        rect: BubbleBox,
        pixels: IntArray,
        dominantBg: Int,
        frameLike: Boolean,
        protectOutsideRect: Boolean,
        /** FALLBACK/STITCH/MLKIT_RESCUE kaynağı: geniş toleranslı eski davranış. */
        fallbackLike: Boolean = false,
        ignoreRectExterior: Boolean = false,
        /**
         * Kapalı bir interior bölgesi doğrulandı: çerçeve biçimli kutu olmasa da
         * kutu bandına uzanan koyu kapalı kontur duvar sayılır (silinmez).
         */
        enclosedRegion: Boolean = false,
        /** Kutu bir konuşma baloncuğu: kavisli/dikenli çerçeve koruması. */
        isBubbleType: Boolean = frameLike,
        /** Teşhis: exterior kutu içindeki baskın zemine sızdı. */
        leakedIntoRect: Boolean = ignoreRectExterior,
    ): Pair<BooleanArray, BooleanArray> {
        // Sızıntıda kutu (+ yarıçap) içindeki exterior komşular duvar kanıtı
        // sayılmaz; gerçek çerçeve kutu dışında exterior'a komşu kalmaya
        // devam eder ve duvar sayılmayı sürdürür.
        fun isTrueExterior(idx: Int): Boolean {
            if (interior[idx]) return false
            if (!ignoreRectExterior && !leakedIntoRect) return true
            // Kapalı bölgede bile sızıntı varsa baskın renge yakın sızmış beyaz
            // pikseller ASLA gerçek dış alan sayılmaz; yalnızca gri/renkli/koyu
            // dış arka plan gerçek dış alandır.
            return colorDistance(pixels[idx], dominantBg) > BG_TOLERANCE
        }

        fun adjacentToExterior(component: List<Int>): Boolean {
            for (i in component) {
                val x = i % width
                val y = i / width
                val neighbors = intArrayOf(
                    if (x > 0) i - 1 else -1,
                    if (x < width - 1) i + 1 else -1,
                    if (y > 0) i - width else -1,
                    if (y < height - 1) i + width else -1,
                )
                for (nb in neighbors) {
                    // Crop kenar pikselleri flood tohumu gereği exterior sayılır; kesik
                    // baloncukta kenara yakın harfler bu yüzden duvar sanılmamalı.
                    if (nb < 0) continue
                    val nx = nb % width
                    val ny = nb / width
                    val onCropBorder = nx == 0 || ny == 0 || nx == width - 1 || ny == height - 1
                    if (!onCropBorder && isTrueExterior(nb)) {
                        return true
                    }
                }
            }
            return false
        }

        /**
         * Sızmış beyaz zemin veya beyaz antialias cebi ASLA gerçek dış alan sayılmaz:
         * yalnızca baskın renkten gerçekten farklı gri/renkli/koyu dış arka plan
         * gerçek dış alandır.
         */
        fun isStrictNonBgExterior(idx: Int): Boolean =
            strictExteriorPixel(interior[idx], pixels[idx], dominantBg)

        /** [component] pikselleri gerçek (baskın renk dışı) dış arka plana komşu mu? */
        fun adjacentToStrictExterior(component: List<Int>, radius: Int = 1): Boolean {
            for (i in component) {
                val x = i % width
                val y = i / width
                for (dy in -radius..radius) {
                    val ny = y + dy
                    if (ny !in 1 until height - 1) continue
                    for (dx in -radius..radius) {
                        val nx = x + dx
                        if (nx !in 1 until width - 1) continue
                        if (isStrictNonBgExterior(ny * width + nx)) return true
                    }
                }
            }
            return false
        }

        // Erozyon bileşeni orijinalden 2px içerdedir; duvar testi 2px dilate edilmiş
        // komşulukla yapılır ki çerçeve exterior bitişikliğini kaybetmesin.
        fun adjacentToExteriorDilated(component: List<Int>, radius: Int = 3): Boolean {            for (i in component) {
                val x = i % width
                val y = i / width
                for (dy in -radius..radius) {
                    for (dx in -radius..radius) {
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 1 until width - 1 || ny !in 1 until height - 1) continue
                        if (isTrueExterior(ny * width + nx)) {
                            return true
                        }
                    }
                }
            }
            return false
        }

        fun pixelNearExterior(px: Int, py: Int, radius: Int = 3): Boolean {
            for (dy in -radius..radius) {
                val ny = py + dy
                if (ny !in 1 until height - 1) continue
                for (dx in -radius..radius) {
                    val nx = px + dx
                    if (nx !in 1 until width - 1) continue
                    if (isTrueExterior(ny * width + nx)) {
                        return true
                    }
                }
            }
            return false
        }

        fun pixelNearStrictExterior(px: Int, py: Int, radius: Int = 3): Boolean {
            for (dy in -radius..radius) {
                val ny = py + dy
                if (ny !in 1 until height - 1) continue
                for (dx in -radius..radius) {
                    val nx = px + dx
                    if (nx !in 1 until width - 1) continue
                    if (isStrictNonBgExterior(ny * width + nx)) {
                        return true
                    }
                }
            }
            return false
        }

        fun touchesRectBand(component: List<Int>): Boolean {
            for (i in component) {
                val x = i % width
                val y = i / width
                if (x < rect.left + 2 || x >= rect.right - 2 || y < rect.top + 2 || y >= rect.bottom - 2) {
                    return true
                }
            }
            return false
        }

        /** Bileşen sınırlayıcı kutusu: [minX, maxX, minY, maxY]. */
        fun bboxOf(component: List<Int>): IntArray {
            var minX = Int.MAX_VALUE
            var maxX = Int.MIN_VALUE
            var minY = Int.MAX_VALUE
            var maxY = Int.MIN_VALUE
            for (i in component) {
                val x = i % width
                val y = i / width
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
            return intArrayOf(minX, maxX, minY, maxY)
        }

        /**
         * Kenar bandı duvarı: bileşen değdiği kenar boyunca uzunsa çerçevedir.
         * Sıkı kutuda kenara değen harf gövdesi kısa olduğundan duvar sayılmaz
         * (aksi halde harf silinmez, arkada hayalet kalır).
         */
        fun bandWall(component: List<Int>): Boolean {
            if (component.isEmpty() || rect.width <= 0 || rect.height <= 0) return false
            val (minX, maxX, minY, maxY) = bboxOf(component)
            val spanX = (maxX - minX + 1).toFloat()
            val spanY = (maxY - minY + 1).toFloat()
            val touchesHorizontalEdge = minY < rect.top + 2 || maxY >= rect.bottom - 2
            val touchesVerticalEdge = minX < rect.left + 2 || maxX >= rect.right - 2
            return (touchesHorizontalEdge && spanX >= rect.width * 0.45f) ||
                (touchesVerticalEdge && spanY >= rect.height * 0.45f)
        }

        fun outsideRect(component: List<Int>): Boolean = component.none { i ->
            val x = i % width
            val y = i / width
            x in rect.left until rect.right && y in rect.top until rect.bottom
        }

        // Baloncuk zemini: interior'ın glif olmayan en büyük bileşeni. Koyu
        // kapalı kontur bu zeminin tamamını sarıyorsa çerçevedir; metin satırı
        // yüksekliği yetmediği için saramaz.
        val groundBBox: IntArray? = run {
            val ground = BooleanArray(interior.size) { interior[it] && !glyph[it] }
            componentsOf(ground, width, height)
                .maxByOrNull { it.size }
                ?.let { bboxOf(it) }
        }

        fun enclosesInterior(component: List<Int>): Boolean {
            val ground = groundBBox ?: return false
            val (minX, maxX, minY, maxY) = bboxOf(component)
            return minX <= ground[0] && maxX >= ground[1] &&
                minY <= ground[2] && maxY >= ground[3]
        }

        // Sızıntıda rect ile kesişen bileşen (kenarı aşan harf) yalnızca sızmış
        // exterior komşuluğuyla duvar sayılmaz; rect dışındaki çerçeve
        // parçaları komşuluk duvarı olarak korunmaya devam eder.
        // Dikenli/tüylü çerçevede dış cepler rect içindeki harflere yaklaşır:
        // çerçeve-benzeri olmayan yolda yalnızca kenar bandına değen ya da
        // rect dışında kalan bileşenler komşulukla duvar sayılır; iç harf
        // çekirdekleri korunur. ONNX/doğrulanmış konturda eski davranış sürer.
        // Devasa bileşenler (ten/saç/parmak kitleleri) harf olamaz: duvar sayılır.
        // Ancak kutu içinde kalan kalın başlık/SFX kelimeleri (QUIET!, RUMMAGE)
        // asla duvar değildir: isHuge yalnız kutu dışına belirgin taşan
        // bileşenleri ya da FALLBACK benzeri kaynakları yakalar.
        /** Bileşenin sınırlayıcı kutusunu doldurma oranı (0..1): dolgun kitle ayrımı. */
        fun bboxFillRatio(component: List<Int>): Float {
            if (component.isEmpty()) return 0f
            val (minX, maxX, minY, maxY) = bboxOf(component)
            val bboxArea = (maxX - minX + 1).toLong() * (maxY - minY + 1).toLong()
            if (bboxArea <= 0L) return 0f
            return component.size.toFloat() / bboxArea.toFloat()
        }

        fun greatlyOutsideRect(component: List<Int>): Boolean {
            if (component.isEmpty()) return false
            val (minX, maxX, minY, maxY) = bboxOf(component)
            val margin = maxOf(
                rect.left - minX,
                maxX - (rect.right - 1),
                rect.top - minY,
                maxY - (rect.bottom - 1),
                0,
            )
            if (margin <= FRAME_SPLIT_BAND_PX) return false
            var outside = 0
            for (i in component) {
                val x = i % width
                val y = i / width
                if (x < rect.left || x >= rect.right || y < rect.top || y >= rect.bottom) outside++
            }
            return outside.toFloat() / component.size.toFloat() >= 0.10f
        }

        fun isHuge(component: List<Int>): Boolean {
            val maxFraction = when {
                !fallbackLike && (isBubbleType || !frameLike) -> 0.65f
                frameLike || enclosedRegion -> 0.45f
                else -> 0.55f
            }
            val area = rect.area.toFloat()
            val size = component.size.toFloat()
            if (size > area * maxFraction && (fallbackLike || greatlyOutsideRect(component))) {
                return true
            }
            // Dolgun kitle (yüz/ten/saç/çerçeve dolgusu) harf olamaz: bbox'ını
            // neredeyse tamamen dolduran büyük bileşen, kutu içinde olsa da duvardır.
            if (size > area * SOLID_MASS_MIN_FRACTION && bboxFillRatio(component) >= SOLID_MASS_FILL) {
                return true
            }
            return false
        }

        // Serbest metin/SFX kutusu (çerçeve yok, kapalı bölge yok, baloncuk değil):
        // kutu içindeki ön-plan bileşenleri duvar sayılmaz; duvar yalnız kutu
        // dışındaki gerçek arka plan kitleleri için çalışır.
        val freeTextLike = !frameLike && !enclosedRegion && !isBubbleType

        fun hugeWall(component: List<Int>): Boolean =
            isHuge(component) && (!freeTextLike || outsideRect(component))

        // İki lobu ayıran iç çizgi: kutuyu boydan boya kat edip incedir; kutu
        // ortasında da olsa çerçeve sayılır (harf diye silinmesin). Yalnızca
        // çerçeve-biçimli kutularda (ONNX baloncuk / doğrulanmış kontur).
        fun spansRect(component: List<Int>): Boolean {
            if (component.isEmpty() || rect.width <= 0 || rect.height <= 0) return false
            var minX = Int.MAX_VALUE
            var maxX = Int.MIN_VALUE
            var minY = Int.MAX_VALUE
            var maxY = Int.MIN_VALUE
            for (i in component) {
                val x = i % width
                val y = i / width
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
            val spanX = (maxX - minX + 1).toFloat()
            val spanY = (maxY - minY + 1).toFloat()
            val horizontal = spanX >= rect.width * 0.70f &&
                spanY <= maxOf(8f, rect.height * 0.10f)
            val vertical = spanY >= rect.height * 0.70f &&
                spanX <= maxOf(8f, rect.width * 0.10f)
            return horizontal || vertical
        }

        fun isWall(component: List<Int>): Boolean =
            hugeWall(component) ||
            ((frameLike || enclosedRegion) && spansRect(component)) ||
            enclosesInterior(component) ||
            (adjacentToExterior(component) &&
                (frameLike || (enclosedRegion && touchesRectBand(component)) || outsideRect(component)) &&
                !(ignoreRectExterior && !outsideRect(component))) ||
            (isBubbleType && (outsideRect(component) || touchesRectBand(component)) &&
                adjacentToStrictExterior(component)) ||
            (frameLike && bandWall(component)) ||
            (protectOutsideRect && outsideRect(component))

        fun isWallEroded(component: List<Int>): Boolean =
            hugeWall(component) ||
            ((frameLike || enclosedRegion) && spansRect(component)) ||
            enclosesInterior(component) ||
            (adjacentToExteriorDilated(component) &&
                (frameLike || (enclosedRegion && touchesRectBand(component)) || outsideRect(component)) &&
                !(ignoreRectExterior && !outsideRect(component))) ||
            (isBubbleType && (outsideRect(component) || touchesRectBand(component)) &&
                adjacentToStrictExterior(component, radius = 3)) ||
            (frameLike && bandWall(component)) ||
            (protectOutsideRect && outsideRect(component))

        val comps = componentsOf(glyph, width, height)
        val compId = IntArray(glyph.size) { -1 }
        comps.forEachIndexed { index, comp ->
            for (p in comp) compId[p] = index
        }

        val erodedComps = componentsOf(eroded, width, height)
        val erodedIsWall = erodedComps.map { isWallEroded(it) }
        val seedKind = IntArray(glyph.size) { -1 } // -1 tohum yok, 0 harf, 1 duvar
        erodedComps.forEachIndexed { index, comp ->
            // Erozyon ten/saç kitlesini küçültse bile tam bileşen devasaysa duvar tohumu ver.
            val fullCompHuge = comp.groupingBy { p -> compId[p] }
                .eachCount()
                .entries
                .maxByOrNull { it.value }
                ?.let { (fullId, _) -> fullId >= 0 && hugeWall(comps[fullId]) }
                ?: false
            val kind = if (erodedIsWall[index] || fullCompHuge) 1 else 0
            for (p in comp) seedKind[p] = kind
        }

        val letterGlyph = BooleanArray(glyph.size)
        val wallMask = BooleanArray(glyph.size)

        // BFS mesafesi/sahibi bileşen başına yeniden kullanılır; yalnız o bileşenin
        // pikselleri dokunulur ve sonunda sıfırlanır.
        val distance = IntArray(glyph.size)
        val ownerKind = IntArray(glyph.size)

        comps.forEachIndexed { index, comp ->
            fun addNeighbor(nb: Int, bit: Int, nextBits: HashMap<Int, Int>) {
                if (compId[nb] != index || distance[nb] != 0) return
                nextBits[nb] = (nextBits[nb] ?: 0) or bit
            }

            var hasSeed = false
            for (p in comp) {
                if (seedKind[p] >= 0) {
                    hasSeed = true
                    break
                }
            }
            if (!hasSeed) {
                // Erozyonda tamamen kaybolan ince gövde: bileşen bütünlüğüyle karar ver.
                val wall = isWall(comp)
                if (wall && !frameLike && !outsideRect(comp)) {
                    // İnce çerçeve + değen harfler tek bileşense piksel piksel ayır:
                    // rect dışı / geniş kenar bandındaki pikseller duvar, derin iç harf.
                    for (p in comp) {
                        val x = p % width
                        val y = p / width
                        val inBand = x < rect.left + FRAME_SPLIT_BAND_PX ||
                            x >= rect.right - FRAME_SPLIT_BAND_PX ||
                            y < rect.top + FRAME_SPLIT_BAND_PX ||
                            y >= rect.bottom - FRAME_SPLIT_BAND_PX
                        val outside = x < rect.left || x >= rect.right ||
                            y < rect.top || y >= rect.bottom
                        val nearExt = ((enclosedRegion || frameLike) &&
                            pixelNearExterior(x, y, radius = 3)) ||
                            (isBubbleType && (inBand || outside) &&
                                pixelNearStrictExterior(x, y, radius = 3))
                        if (inBand || outside || nearExt) wallMask[p] = true else letterGlyph[p] = true
                    }
                } else {
                    for (p in comp) {
                        if (wall) wallMask[p] = true else letterGlyph[p] = true
                    }
                }
                return@forEachIndexed
            }

            // Çok kaynaklı BFS: her piksel glif içinde en yakın tohuma atanır.
            // Aynı mesafede hem duvar hem harf tohumuna eşit uzaksa duvar kazanır
            // (çerçeve asla aşınmasın); böylece köprüyle çerçeveye bağlı harfler
            // kendi bölgelerinde temizlenir, çerçeve korunur.
            var frontier = ArrayList<Int>()
            for (p in comp) {
                val k = seedKind[p]
                if (k >= 0) {
                    distance[p] = 1
                    ownerKind[p] = k
                    frontier.add(p)
                }
            }
            var level = 1
            while (frontier.isNotEmpty()) {
                val nextBits = HashMap<Int, Int>(frontier.size * 2)
                for (p in frontier) {
                    val x = p % width
                    val y = p / width
                    val bit = if (ownerKind[p] == 1) 2 else 1
                    if (x > 0) addNeighbor(p - 1, bit, nextBits)
                    if (x < width - 1) addNeighbor(p + 1, bit, nextBits)
                    if (y > 0) addNeighbor(p - width, bit, nextBits)
                    if (y < height - 1) addNeighbor(p + width, bit, nextBits)
                }
                if (nextBits.isEmpty()) break
                val next = ArrayList<Int>(nextBits.size)
                for ((nb, bits) in nextBits) {
                    distance[nb] = level + 1
                    // bits == 1 → yalnız harf; 2 veya 3 (beraberlik) → duvar.
                    ownerKind[nb] = if (bits == 1) 0 else 1
                    next.add(nb)
                }
                frontier = next
                level++
            }

            for (p in comp) {
                if (ownerKind[p] == 1) wallMask[p] = true else letterGlyph[p] = true
                distance[p] = 0
                ownerKind[p] = 0
            }
        }

        // Nihai dış çizgi kalkanı: gerçek dış arka plana 2 px komşu siyah
        // baloncuk çerçevesi BFS harfi taşsa bile asla silinmez. Yalnızca kutu
        // kenar bandındaki/kutu dışındaki pikseller çerçeve sayılır; iç harfin
        // kırık konturdan sızan dış cebe komşu olması onu duvar yapmaz.
        if (frameLike || enclosedRegion) {
            for (p in glyph.indices) {
                if (!letterGlyph[p]) continue
                val x = p % width
                val y = p / width
                val inBand = x < rect.left + FRAME_SPLIT_BAND_PX ||
                    x >= rect.right - FRAME_SPLIT_BAND_PX ||
                    y < rect.top + FRAME_SPLIT_BAND_PX ||
                    y >= rect.bottom - FRAME_SPLIT_BAND_PX
                val outside = x < rect.left || x >= rect.right ||
                    y < rect.top || y >= rect.bottom
                if ((inBand || outside) && pixelNearExterior(x, y, radius = 2)) {
                    letterGlyph[p] = false
                    wallMask[p] = true
                }
            }
        }

        // ONNX_TEXT konuşma baloncuğu: yalnız kutu kenar bandındaki/kutu dışındaki
        // kavisli/dikenli çerçeve korunur; derin iç harf gövdeleri asla duvar olmaz.
        if (isBubbleType) {
            for (p in glyph.indices) {
                if (!letterGlyph[p]) continue
                val x = p % width
                val y = p / width
                val inBand = x < rect.left + FRAME_SPLIT_BAND_PX ||
                    x >= rect.right - FRAME_SPLIT_BAND_PX ||
                    y < rect.top + FRAME_SPLIT_BAND_PX ||
                    y >= rect.bottom - FRAME_SPLIT_BAND_PX
                val outside = x < rect.left || x >= rect.right ||
                    y < rect.top || y >= rect.bottom
                if ((inBand || outside) && pixelNearStrictExterior(x, y, radius = 2)) {
                    letterGlyph[p] = false
                    wallMask[p] = true
                }
            }
        }

        return letterGlyph to wallMask
    }

    /** Maskeyi yalnızca [allowed] piksellere yayarak [radius] derinliğe kadar büyütür. */
    private fun dilateInto(mask: BooleanArray, allowed: BooleanArray, width: Int, height: Int, radius: Int) {
        if (radius <= 0) return
        val distance = IntArray(mask.size) { -1 }
        val queue = ArrayDeque<Int>()
        for (i in mask.indices) {
            if (mask[i]) {
                distance[i] = 0
                queue.addLast(i)
            }
        }
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            val d = distance[i]
            if (d >= radius) continue
            val x = i % width
            val y = i / width
            for (dy in -1..1) {
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until width || ny !in 0 until height) continue
                    val nb = ny * width + nx
                    if (distance[nb] >= 0 || !allowed[nb]) continue
                    distance[nb] = d + 1
                    mask[nb] = true
                    queue.addLast(nb)
                }
            }
        }
    }

    /** Renkli (yüksek kroma) piksellere maskeyi [radius] kadar yaklaştırır; [allowed] dışına çıkmaz. */
    private fun dilateColoredInto(pixels: IntArray, mask: BooleanArray, allowed: BooleanArray, width: Int, height: Int, radius: Int) {
        val additions = BooleanArray(mask.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val i = y * width + x
                if (mask[i] || !allowed[i]) continue
                if (chroma(pixels[i]) < COLORED_CHROMA) continue
                var near = false
                for (dy in -radius..radius) {
                    for (dx in -radius..radius) {
                        val nx = x + dx
                        val ny = y + dy
                        if (nx in 0 until width && ny in 0 until height && mask[ny * width + nx]) {
                            near = true
                            break
                        }
                    }
                    if (near) break
                }
                if (near) additions[i] = true
            }
        }
        for (i in mask.indices) {
            if (additions[i]) mask[i] = true
        }
    }

    /** resolveMethod sayaçları (teşhis: neden SOLID/TELEA?). */
    data class MethodCounters(
        var near: Int = 0,
        var mid: Int = 0,
        var ringFlatness: Float? = null,
        var flatness: Float? = null,
        var artwork: Int = 0,
        var nearRatio: Float? = null,
        var artworkRatio: Float? = null,
    )

    internal fun resolveMethod(
        forced: CleanMethod,
        pixels: IntArray,
        width: Int,
        height: Int,
        rect: BubbleBox,
        dominantBg: Int,
        enclosedRegion: Boolean = true,
        isBubbleType: Boolean = true,
        counters: MethodCounters? = null,
    ): CleanMethod {
        if (forced != CleanMethod.AUTO) return forced
        var near = 0
        var mid = 0
        var artworkCount = 0
        val left = rect.left.coerceIn(0, width)
        val right = rect.right.coerceIn(0, width)
        val top = rect.top.coerceIn(0, height)
        val bottom = rect.bottom.coerceIn(0, height)
        for (y in top until bottom) {
            for (x in left until right) {
                val pixel = pixels[y * width + x]
                val d = colorDistance(pixel, dominantBg)
                when {
                    d <= BG_TOLERANCE -> near++
                    d <= GLYPH_TOLERANCE -> mid++
                }
                if (d > BG_TOLERANCE) {
                    val r = (pixel shr 16) and 0xFF
                    val g = (pixel shr 8) and 0xFF
                    val b = pixel and 0xFF
                    val lum = 0.299f * r + 0.587f * g + 0.114f * b
                    val chroma = maxOf(r, maxOf(g, b)) - minOf(r, minOf(g, b))
                    // Renkli veya orta-ton çizim yüzeyi (saf siyah/beyaz mürekkep hariç).
                    if (chroma > COLORED_CHROMA || lum in 55f..195f) artworkCount++
                }
            }
        }
        counters?.near = near
        counters?.mid = mid
        counters?.artwork = artworkCount
        if (near == 0) return CleanMethod.TELEA
        val flatness = near.toFloat() / (near + mid)
        counters?.flatness = flatness
        if (flatness < 0.90f) return CleanMethod.TELEA
        val totalPixels = (right - left) * (bottom - top)
        // Global çizim / düşük baskın-oran kapısı: near/(near+mid) paydadan uzak
        // renkleri attığı için flatness yanıltıcı olabilir; gerçek kutu oranına bak.
        if (totalPixels > 0) {
            val nearRatio = near.toFloat() / totalPixels.toFloat()
            val artworkRatio = artworkCount.toFloat() / totalPixels.toFloat()
            counters?.nearRatio = nearRatio
            counters?.artworkRatio = artworkRatio
            // Açık kutudaki çizim, beyaz hale nearRatio'yu şişirse bile LaMa ister.
            if (!enclosedRegion && artworkRatio >= OPEN_ARTWORK_LAMA_MIN_RATIO) {
                return CleanMethod.TELEA
            }
            // Saf tek renk (%68+) zemin: parlak renkli yazı çizim sayılmaz, SOLID kalır.
            val singleColor = nearRatio >= SINGLE_COLOR_NEAR_RATIO
            if (nearRatio < MIN_NEAR_RATIO || (!singleColor && artworkRatio >= MAX_ARTWORK_RATIO)) {
                return CleanMethod.TELEA
            }
        }
        // İçi temiz ve baskın renk oranı yüksek kapalı/düz konuşma baloncukları dış
        // köşeler griye değse bile hızlı SOLID kalır (gereksiz LaMa'ya gitmez).
        if (isBubbleType && totalPixels > 0 && flatness >= 0.93f &&
            (near.toFloat() / totalPixels.toFloat()) >= 0.82f
        ) {
            return CleanMethod.SOLID
        }

        // Kapalı kontur yoksa (!enclosedRegion): kutu içi harflerden etkilenmemek için
        // kutunun 1..5 px dışındaki çevre halkasını örnekle. Büyük beyaz baloncuk/siyah
        // bantta bu halka tamamen düzdür (SOLID); dokulu çizim üstü FREE_TEXT'te
        // (yastık/arka plan) düzlüğü düşer (TELEA).
        var ringFlatness: Float? = null
        if (!enclosedRegion) {
            val haloPad = 5
            val hLeft = (left - haloPad).coerceIn(0, width)
            val hRight = (right + haloPad).coerceIn(0, width)
            val hTop = (top - haloPad).coerceIn(0, height)
            val hBottom = (bottom + haloPad).coerceIn(0, height)
            var ringNear = 0
            var ringTotal = 0
            for (y in hTop until hBottom) {
                for (x in hLeft until hRight) {
                    if (x in left until right && y in top until bottom) continue
                    ringTotal++
                    if (colorDistance(pixels[y * width + x], dominantBg) <= BG_TOLERANCE) {
                        ringNear++
                    }
                }
            }
            if (ringTotal >= 16) {
                ringFlatness = ringNear.toFloat() / ringTotal.toFloat()
                counters?.ringFlatness = ringFlatness
                if (ringFlatness < 0.78f) return CleanMethod.TELEA
            }
        }

        // FREE_TEXT / SFX (kapalı konuşma baloncuğu değil, çizim/yastık üstü):
        // zemin saf tek renk düz şerit değilse LaMa için TELEA'ya yönlendir.
        if (!isBubbleType && !enclosedRegion) {
            if (flatness < 0.96f || (ringFlatness ?: 1f) < 0.92f) return CleanMethod.TELEA
        }
        return CleanMethod.SOLID
    }

    private fun centerRect(rect: BubbleBox, insetFraction: Float): BubbleBox {
        val dx = (rect.width * insetFraction).toInt()
        val dy = (rect.height * insetFraction).toInt()
        return BubbleBox.of(rect.left + dx, rect.top + dy, rect.right - dx, rect.bottom - dy)
            .let { if (it.width <= 0 || it.height <= 0) rect else it }
    }

    private fun quadrantOccupancy(interior: BooleanArray, width: Int, rect: BubbleBox): List<Float> {
        val midX = (rect.left + rect.right) / 2
        val midY = (rect.top + rect.bottom) / 2
        val quadrants = listOf(
            rect.left until midX to (rect.top until midY),
            midX until rect.right to (rect.top until midY),
            rect.left until midX to (midY until rect.bottom),
            midX until rect.right to (midY until rect.bottom),
        )
        return quadrants.map { (xs, ys) ->
            var total = 0
            var inside = 0
            for (y in ys) {
                for (x in xs) {
                    total++
                    if (interior[y * width + x]) inside++
                }
            }
            if (total == 0) 0f else inside.toFloat() / total
        }
    }

    private fun isVerifiedCarvedCorner(interior: BooleanArray, width: Int, rect: BubbleBox): Boolean {
        val occ = quadrantOccupancy(interior, width, rect)
        val minOcc = occ.minOrNull() ?: 0f
        val maxOcc = occ.maxOrNull() ?: 0f
        // Asimetrik oyuk: bir köşe boş, diğerleri dolu.
        return minOcc < 0.35f && maxOcc >= 0.60f
    }

    /** Histogram tabanlı en büyük iç dikdörtgen (LIR). */
    fun largestInscribedRectangle(binary: BooleanArray, width: Int, height: Int, region: BubbleBox): BubbleBox? {
        val heights = IntArray(max(1, region.width))
        var best: BubbleBox? = null
        var bestArea = 0L
        val stack = ArrayDeque<Int>()
        for (y in region.top until region.bottom) {
            for (lx in 0 until region.width) {
                val x = region.left + lx
                heights[lx] = if (binary[y * width + x]) heights[lx] + 1 else 0
            }
            stack.clear()
            for (lx in 0..region.width) {
                val cur = if (lx < region.width) heights[lx] else 0
                while (stack.isNotEmpty() && cur < heights[stack.last()]) {
                    val h = heights[stack.removeLast()]
                    val leftIdx = if (stack.isEmpty()) 0 else stack.last() + 1
                    val w = lx - leftIdx
                    val area = h.toLong() * w
                    if (area > bestArea && h > 0 && w > 0) {
                        bestArea = area
                        val topY = y - h + 1
                        best = BubbleBox.of(region.left + leftIdx, topY, region.left + leftIdx + w, y + 1)
                    }
                }
                stack.addLast(lx)
            }
        }
        return best
    }

    /**
     * Hedef dikdörtgeni aynı düz baloncuk zemini içinde genişletir (#53):
     * kenar satır/sütun interior + baskın renge yakın kaldıkça büyür; duvar
     * bandından en az 6px içeride durulur. Sıkı İngilizce kutusunun dışında
     * kalan gerçek baloncuk içi alanı typeset'e açılır.
     */
    private fun expandWithinFlatBg(
        candidate: BubbleBox,
        interior: BooleanArray,
        pixels: IntArray,
        width: Int,
        height: Int,
        dominantBg: Int,
    ): BubbleBox {
        // Düzlük yalnızca pikselden ölçülür: flood sızıntısında interior
        // baloncuk içinde false olabiliyor; kontur pikselleri mesafeyle elenir.
        fun flatRow(y: Int, x0: Int, x1: Int): Boolean {
            if (y !in 0 until height) return false
            var flat = 0
            var total = 0
            var x = x0
            while (x <= x1) {
                total++
                val i = y * width + x
                if (colorDistance(pixels[i], dominantBg) <= BG_TOLERANCE) flat++
                x += 2
            }
            return total > 0 && flat.toFloat() / total >= 0.90f
        }

        fun flatCol(x: Int, y0: Int, y1: Int): Boolean {
            if (x !in 0 until width) return false
            var flat = 0
            var total = 0
            var y = y0
            while (y <= y1) {
                total++
                val i = y * width + x
                if (colorDistance(pixels[i], dominantBg) <= BG_TOLERANCE) flat++
                y += 2
            }
            return total > 0 && flat.toFloat() / total >= 0.90f
        }

        val margin = 6
        var leftLimit = candidate.left
        var x = candidate.left - 1
        while (x >= 0 && flatCol(x, candidate.top, candidate.bottom)) x--
        leftLimit = minOf(candidate.left, (x + 1) + margin).coerceAtLeast(0)

        var rightLimit = candidate.right
        x = candidate.right + 1
        while (x < width && flatCol(x, candidate.top, candidate.bottom)) x++
        rightLimit = maxOf(candidate.right, x - margin).coerceAtMost(width)

        var topLimit = candidate.top
        var y = candidate.top - 1
        while (y >= 0 && flatRow(y, candidate.left, candidate.right)) y--
        topLimit = minOf(candidate.top, (y + 1) + margin).coerceAtLeast(0)

        var bottomLimit = candidate.bottom
        y = candidate.bottom + 1
        while (y < height && flatRow(y, candidate.left, candidate.right)) y++
        bottomLimit = maxOf(candidate.bottom, y - margin).coerceAtMost(height)

        val expanded = BubbleBox.of(leftLimit, topLimit, rightLimit, bottomLimit)
        return if (expanded.width <= 0 || expanded.height <= 0) candidate else expanded
    }

    /**
     * Genişletmeyi baloncuk kutusu çevresinde sınırlar: hedef, bubbleRect'in
     * en fazla max(4px, genişlik*0.15) dışına taşabilir (genişlik için
     * genişletilmiş kutunun genişliği esas alınır).
     */
    internal fun clampExpansionToBubble(
        expanded: BubbleBox,
        bubbleRect: BubbleBox,
        enclosedRegion: Boolean = false,
    ): BubbleBox {
        val factor = if (enclosedRegion) 0.28f else 0.15f
        val maxGrowX = maxOf(4, (bubbleRect.width * factor).roundToInt())
        val maxGrowY = maxOf(4, (bubbleRect.height * factor).roundToInt())
        return BubbleBox.of(
            maxOf(expanded.left, bubbleRect.left - maxGrowX),
            maxOf(expanded.top, bubbleRect.top - maxGrowY),
            minOf(expanded.right, bubbleRect.right + maxGrowX),
            minOf(expanded.bottom, bubbleRect.bottom + maxGrowY),
        )
    }

    /**
     * Dikey merkez kilidi (#53): merkez bubble.box merkezinden >%15 uzaktaysa
     * ona kilitlenir; alt kenar interior doluluğunun bittiği kontur bandının
     * üstünde tutulur.
     */
    private fun lockVerticalCenter(
        candidate: BubbleBox,
        bubbleRect: BubbleBox,
        interior: BooleanArray,
        width: Int,
    ): BubbleBox {
        var result = candidate
        val maxShift = 0.15f * bubbleRect.height
        if (abs(result.centerY - bubbleRect.centerY) > maxShift) {
            val dy = (bubbleRect.centerY - result.centerY).toInt()
            var top = result.top + dy
            var bottom = result.bottom + dy
            if (top < bubbleRect.top) {
                bottom += bubbleRect.top - top
                top = bubbleRect.top
            }
            if (bottom > bubbleRect.bottom) {
                top -= bottom - bubbleRect.bottom
                bottom = bubbleRect.bottom
            }
            result = BubbleBox(result.left, top, result.right, bottom)
        }
        var bottomLimit = bubbleRect.bottom
        var y = bubbleRect.bottom - 1
        while (y >= bubbleRect.top) {
            if (rowOccupancy(interior, width, bubbleRect, y) >= 0.5f) {
                bottomLimit = y + 1
                break
            }
            y--
        }
        if (result.bottom > bottomLimit) {
            // Yalnızca alt kenar kırpılır; üst korunur (kuyruklu şekillerde dikdörtgen kaymaz).
            result = BubbleBox(result.left, result.top, result.right, bottomLimit)
        }
        return if (result.width <= 0 || result.height <= 0) candidate else result
    }

    private fun computeTargetRect(
        interior: BooleanArray,
        width: Int,
        height: Int,
        rect: BubbleBox,
        contourVerified: Boolean,
        onnxBubble: Boolean,
    ): Pair<BubbleBox, Boolean> {
        val carved = contourVerified && isVerifiedCarvedCorner(interior, width, rect)
        val candidate: BubbleBox? = if (carved) {
            largestInscribedRectangle(interior, width, height, rect)
        } else {
            // Satır kırpma (trimTail): çerçeve bandı (2px) dışındaki satırlarda
            // doluluk eşiğinin altındaki baş/son satırlar atılır.
            var top = rect.top + 2
            var bottom = rect.bottom - 2
            while (top < bottom && rowOccupancy(interior, width, rect, top) < 0.20f) top++
            while (bottom > top && rowOccupancy(interior, width, rect, bottom - 1) < 0.20f) bottom--
            if (bottom > top) BubbleBox(rect.left, top, rect.right, bottom) else null
        }

        val fallback = centerRect(rect, insetFraction = 0.10f)
        if (candidate == null) return fallback to false

        // Dikenli koruma: kalan yükseklik <%50 veya merkez kayması >%15 ise
        // (doğrulanmış oyuk hariç) iptal et, tam merkez dikdörtgeni kullan.
        val heightRatio = candidate.height.toFloat() / rect.height.coerceAtLeast(1)
        val shiftX = abs(candidate.centerX - rect.centerX) / rect.width.coerceAtLeast(1)
        val shiftY = abs(candidate.centerY - rect.centerY) / rect.height.coerceAtLeast(1)
        val spiky = heightRatio < 0.50f || shiftX > 0.15f || shiftY > 0.15f
        val result = if (spiky && !carved) fallback else candidate
        // ONNX baloncuk: hedef dikdörtgen kutu içinde kalır (#26).
        val clamped = if (onnxBubble) {
            BubbleBox.of(
                result.left.coerceIn(rect.left, rect.right),
                result.top.coerceIn(rect.top, rect.bottom),
                result.right.coerceIn(rect.left, rect.right),
                result.bottom.coerceIn(rect.top, rect.bottom),
            ).let { if (it.width <= 0 || it.height <= 0) fallback else it }
        } else {
            result
        }
        return clamped to carved
    }

    private fun rowOccupancy(interior: BooleanArray, width: Int, rect: BubbleBox, y: Int): Float {
        // Çerçeve duvarları (2px yan bantlar) doluluk hesabına katılmaz.
        val from = rect.left + 2
        val until = rect.right - 2
        val count = (until - from).coerceAtLeast(0)
        if (count <= 0) return 0f
        var inside = 0
        for (x in from until until) {
            if (interior[y * width + x]) inside++
        }
        return inside.toFloat() / count
    }
}
