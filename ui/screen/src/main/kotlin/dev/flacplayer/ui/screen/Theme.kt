package dev.flacplayer.ui.screen

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/** Pixelify Sans (SIL Open Font License, see assets/licenses), one variable file for all weights. */
@OptIn(ExperimentalTextApi::class)
private val pixelFont = FontFamily(
    listOf(FontWeight.Normal, FontWeight.SemiBold, FontWeight.Bold).map {
        Font(R.font.pixelify_sans, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

data class PlayerTheme(
    val faceTop: Color,
    val faceBottom: Color,
    val wheelRing: Color,
    val wheelLabel: Color,
    val wheelCenter: Color,
    val wheelOutline: Color,
    /** The scroll ring inside the four buttons, on segmented wheels. */
    val wheelInner: Color = wheelRing,
    val segmentedWheel: Boolean = false,
    /** A grid icon and outline glyphs instead of the MENU lettering and solid glyphs. */
    val outlineWheel: Boolean = false,
    /** Whether status bar icons must be light. */
    val darkFace: Boolean = false,
    val lcdBackground: Color = Color(0xFFF4F7F8),
    val lcdBackgroundBottom: Color = lcdBackground,
    val lcdText: Color = Color(0xFF111418),
    val lcdDim: Color = Color(0xFF5B6470),
    val highlightTop: Color = Color(0xFF5AA9F0),
    val highlightBottom: Color = Color(0xFF1E66C9),
    val highlightText: Color = Color.White,
    /** Play-state icon and progress fill. */
    val accent: Color = highlightBottom,
    val scrub: Color = Color(0xFFE08A1E),
    val track: Color = Color(0xFFD5D9DE),
    val barTop: Color = Color(0xFFF2F2F4),
    val barBottom: Color = Color(0xFFBFC3CA),
    val batteryOutline: Color = Color(0xFF3A3F46),
    val batteryFill: Color = Color(0xFF3DA33D),
    val bezelCorner: Int = 10,
    val bezelWidth: Int = 3,
    val artPane: Boolean = true,
    /** Title bar and menu rows. */
    val menuFont: FontFamily = FontFamily.Default,
    /** The artwork melts into the screen background on Now Playing. */
    val immersive: Boolean = false,
    /** One-ink screen: grey artwork, pixel grid and vignette. */
    val monochrome: Boolean = false,
    /** If set, the face is drawn from the cover in this way and moves with the music. */
    val visual: Visual? = null,
) {
    val reactive: Boolean get() = visual != null
}

/** The reactive themes differ only in what is drawn: the wheel floats over it, see-through. */
private fun reactiveTheme(visual: Visual) = PlayerTheme(
    // The face colours only show for a moment: the moving cover art is drawn over them.
    faceTop = Color(0xFF2B2E34),
    faceBottom = Color(0xFF07080A),
    wheelRing = Color(0xA6121316),
    wheelLabel = Color(0xFFE6E8EC),
    wheelCenter = Color(0xE61E2024),
    wheelOutline = Color(0x55FFFFFF),
    darkFace = true,
    visual = visual,
)

private val paperInk = Color(0xFF222920)
private val paperLcd = Color(0xFFC5CFBE)

fun themeFor(choice: ThemeChoice): PlayerTheme = when (choice) {
    ThemeChoice.Silver -> PlayerTheme(
        faceTop = Color(0xFFE3E5E8),
        faceBottom = Color(0xFFB4B8BE),
        wheelRing = Color(0xFFFAFAFA),
        wheelLabel = Color(0xFF80858C),
        wheelCenter = Color(0xFFD3D6DA),
        wheelOutline = Color(0x33000000),
    )
    ThemeChoice.Black -> PlayerTheme(
        faceTop = Color(0xFF2A2B2E),
        faceBottom = Color(0xFF0E0E10),
        wheelRing = Color(0xFF1B1C1F),
        wheelLabel = Color(0xFFD8DADD),
        wheelCenter = Color(0xFF2C2D31),
        wheelOutline = Color(0x40FFFFFF),
        darkFace = true,
    )
    ThemeChoice.Slate -> PlayerTheme(
        faceTop = Color(0xFF525C6E),
        faceBottom = Color(0xFF3A4253),
        wheelRing = Color(0xFF212328),
        wheelLabel = Color(0xFFE9ECF1),
        wheelCenter = Color(0xFF262932),
        wheelOutline = Color(0x66000000),
        outlineWheel = true,
        darkFace = true,
        lcdBackground = Color(0xFF34556F),
        lcdBackgroundBottom = Color(0xFF0E1C2D),
        lcdText = Color(0xFFF2F6FA),
        lcdDim = Color(0xFFA9BACB),
        highlightTop = Color(0x40FFFFFF),
        highlightBottom = Color(0x2EFFFFFF),
        accent = Color(0xFFC3D3E6),
        track = Color(0x40FFFFFF),
        barTop = Color.Transparent,
        barBottom = Color.Transparent,
        batteryOutline = Color(0xFFE6ECF3),
        batteryFill = Color(0xFFF2F6FA),
        bezelCorner = 22,
        bezelWidth = 6,
        immersive = true,
    )
    ThemeChoice.Paper -> PlayerTheme(
        faceTop = Color(0xFFF8F8F5),
        faceBottom = Color(0xFFE4E4DF),
        wheelRing = Color(0xFFFDFDFB),
        wheelLabel = Color(0xFF8B8F94),
        wheelCenter = Color(0xFFF1F1EE),
        wheelOutline = Color(0x30000000),
        wheelInner = Color(0xFFE9E9E5),
        segmentedWheel = true,
        lcdBackground = paperLcd,
        lcdText = paperInk,
        lcdDim = Color(0xFF48513F),
        highlightTop = paperInk,
        highlightBottom = paperInk,
        highlightText = paperLcd,
        scrub = paperInk,
        track = Color(0x33222920),
        barTop = paperLcd,
        barBottom = paperLcd,
        batteryOutline = paperInk,
        batteryFill = paperInk,
        bezelCorner = 6,
        artPane = false,
        menuFont = pixelFont,
        monochrome = true,
    )
    ThemeChoice.Pulse -> reactiveTheme(Visual.Sand)
    ThemeChoice.Aurora -> reactiveTheme(Visual.Aurora)
    ThemeChoice.Grooves -> reactiveTheme(Visual.Grooves)
    ThemeChoice.Halftone -> reactiveTheme(Visual.Halftone)
}
