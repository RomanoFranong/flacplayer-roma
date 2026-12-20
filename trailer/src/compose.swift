import AppKit
import CoreText
// Draws the trailer frame by frame and writes raw RGBA to stdout. Args: frames dir, pixel font, [still seconds outDir].
let args = CommandLine.arguments
let dir = args[1]
CTFontManagerRegisterFontsForURL(URL(fileURLWithPath: args[2]) as CFURL, .process, nil)
let W = 1920, H = 1080, FPS = 60.0, LENGTH = 60.0

func rgb(_ h: Int, _ a: CGFloat = 1) -> CGColor { CGColor(srgbRed: CGFloat(h>>16&255)/255, green: CGFloat(h>>8&255)/255, blue: CGFloat(h&255)/255, alpha: a) }
let space = CGColorSpace(name: CGColorSpace.sRGB)!
let ctx = CGContext(data: nil, width: W, height: H, bitsPerComponent: 8, bytesPerRow: W*4, space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
ctx.interpolationQuality = .high

var counts: [String: Int] = [:]
var cache: [String: CGImage] = [:]
func frame(_ clip: String, _ at: Double) -> CGImage {
    if counts[clip] == nil { counts[clip] = try! FileManager.default.contentsOfDirectory(atPath: "\(dir)/\(clip)").count }
    let n = min(max(Int(at * FPS) + 1, 1), counts[clip]!)
    let path = String(format: "%@/%@/%05d.jpg", dir, clip, n)
    if let i = cache[path] { return i }
    if cache.count > 12 { cache.removeAll() }
    let src = CGImageSourceCreateWithURL(URL(fileURLWithPath: path) as CFURL, nil)!
    let image = CGImageSourceCreateImageAtIndex(src, 0, nil)!
    cache[path] = image; return image
}
func ease(_ x: Double) -> CGFloat { let c = min(max(x, 0), 1); return CGFloat(1 - pow(1 - c, 3)) }

// Text is placed by its top edge, in top-down coordinates.
func text(_ s: String, _ x: CGFloat, _ top: CGFloat, _ size: CGFloat, _ color: CGColor, center: Bool = false, bold: Bool = false, alpha: CGFloat = 1) {
    var font = CTFontCreateWithName("PixelifySans-Regular" as CFString, size, nil)
    // The bundled font is variable: pick the weight on its axis.
    font = CTFontCreateCopyWithAttributes(font, size, nil, CTFontDescriptorCreateWithAttributes(
        [kCTFontVariationAttribute: [0x77676874: bold ? 700 : 450]] as CFDictionary))
    let line = CTLineCreateWithAttributedString(NSAttributedString(string: s, attributes: [
        NSAttributedString.Key(kCTFontAttributeName as String): font,
        NSAttributedString.Key(kCTForegroundColorAttributeName as String): color,
        // The font's "fi" ligature reads badly.
        NSAttributedString.Key(kCTLigatureAttributeName as String): 0]))
    let width = CGFloat(CTLineGetTypographicBounds(line, nil, nil, nil))
    ctx.saveGState(); ctx.setAlpha(alpha)
    ctx.textPosition = CGPoint(x: center ? x - width/2 : x, y: CGFloat(H) - top - size * 0.82)
    CTLineDraw(line, ctx); ctx.restoreGState()
}
func rect(_ x: CGFloat, _ top: CGFloat, _ w: CGFloat, _ h: CGFloat) -> CGRect { CGRect(x: x, y: CGFloat(H) - top - h, width: w, height: h) }

func background(_ t: Double, _ accent: Int) {
    let g = CGGradient(colorsSpace: space, colors: [rgb(0x171a22), rgb(0x07080b)] as CFArray, locations: [0, 1])!
    ctx.drawLinearGradient(g, start: CGPoint(x: 0, y: H), end: CGPoint(x: W, y: 0), options: [])
    let glow = CGGradient(colorsSpace: space, colors: [rgb(accent, 0.28), rgb(accent, 0)] as CFArray, locations: [0, 1])!
    let at = CGPoint(x: 960 + 620 * cos(t * 0.21), y: 540 + 300 * sin(t * 0.17))
    ctx.drawRadialGradient(glow, startCenter: at, startRadius: 0, endCenter: at, endRadius: 900, options: [])
    // Rings like a wheel's, breathing on the beat.
    let beat = CGFloat(exp(-(t.truncatingRemainder(dividingBy: 0.5)) * 8)) * (t > 4 ? 1 : 0)
    ctx.setLineWidth(2)
    for i in 0..<5 {
        let r = 260 + CGFloat(i) * 190 + beat * 10
        ctx.setStrokeColor(rgb(0xffffff, 0.035 + beat * 0.015))
        ctx.strokeEllipse(in: CGRect(x: 960 - r, y: 540 - r, width: r*2, height: r*2))
    }
}

func phone(_ image: CGImage, _ cx: CGFloat, _ cy: CGFloat, _ height: CGFloat, alpha: CGFloat = 1) {
    let w = height * 0.45, r = rect(cx - w/2, cy - height/2, w, height)
    let rim = height * 0.012
    ctx.saveGState(); ctx.setAlpha(alpha)
    ctx.setShadow(offset: CGSize(width: 0, height: -18), blur: 50, color: rgb(0, 0.6))
    ctx.setFillColor(rgb(0x2b2e36))
    ctx.addPath(CGPath(roundedRect: r.insetBy(dx: -rim, dy: -rim), cornerWidth: height*0.062, cornerHeight: height*0.062, transform: nil)); ctx.fillPath()
    ctx.setShadow(offset: .zero, blur: 0, color: nil)
    ctx.addPath(CGPath(roundedRect: r, cornerWidth: height*0.05, cornerHeight: height*0.05, transform: nil)); ctx.clip()
    ctx.draw(image, in: r)
    ctx.restoreGState()
}

/** A headline and up to three short lines, sliding in. */
func caption(_ local: Double, _ length: Double, _ left: Bool, _ kicker: String, _ title: [String], _ lines: [String], _ accent: Int) {
    let out = ease((length - local) / 0.25)
    func at(_ delay: Double) -> (CGFloat, CGFloat) { let p = ease((local - delay) / 0.5); return ((1 - p) * -50, p * out) }
    let x: CGFloat = left ? 150 : 900
    var y: CGFloat = 540 - (CGFloat(title.count) * 118 + CGFloat(lines.count) * 56 + 90) / 2
    var (dx, a) = at(0.05)
    ctx.saveGState(); ctx.setAlpha(a); ctx.setFillColor(rgb(accent)); ctx.fill(rect(x + dx, y + 8, 56, 8)); ctx.restoreGState()
    text(kicker, x + 76 + dx, y, 32, rgb(accent), alpha: a)
    y += 62
    for (i, s) in title.enumerated() { (dx, a) = at(0.12 + Double(i) * 0.08); text(s, x + dx, y, 108, rgb(0xf4f5f7), bold: true, alpha: a); y += 118 }
    y += 28
    for (i, s) in lines.enumerated() { (dx, a) = at(0.45 + Double(i) * 0.12); text(s, x + dx, y, 40, rgb(0xb7bcc8), alpha: a); y += 56 }
}

/** One phone on one side with its caption on the other. */
func feature(_ local: Double, _ length: Double, _ clip: String, _ from: Double, phoneRight: Bool, _ kicker: String, _ title: [String], _ lines: [String], _ accent: Int) {
    let enter = ease(local / 0.45), zoom = 1 + CGFloat(local / length) * 0.035
    phone(frame(clip, from + local), (phoneRight ? 1430 : 490) + (1 - enter) * (phoneRight ? 90 : -90), 540, 960 * zoom, alpha: enter * ease((length - local) / 0.18))
    caption(local, length, phoneRight, kicker, title, lines, accent)
}

func draw(_ t: Double) {
    let marks: [Double] = [0, 4, 12, 20, 26, 30, 38, 46, 52, 56, LENGTH]
    let accents = [0x4a90ff, 0x4a90ff, 0xff8a5c, 0x5fd0a0, 0x57c7e8, 0xc792ff, 0xff6fae, 0xffc857, 0x4a90ff, 0x4a90ff]
    let s = marks.lastIndex { $0 <= t && $0 < LENGTH }!
    let local = t - marks[s], length = marks[s+1] - marks[s], accent = accents[s]
    background(t, accent)
    switch s {
    case 0:
        let rise = ease((local - 0.5) / 1.2), out = ease((length - local) / 0.25)
        phone(frame("scroll", 0.5), 1430, 560 + (1 - rise) * 700, 960, alpha: out)
        text("FLAC", 150, 290, 210, rgb(0xf4f5f7), bold: true, alpha: ease(local / 0.6) * out)
        text("PLAYER", 150, 500, 210, rgb(0xf4f5f7), bold: true, alpha: ease((local - 0.25) / 0.6) * out)
        text("Your music. Your files. Click by click.", 158, 760, 40, rgb(accent), alpha: ease((local - 1.6) / 0.6) * out)
    case 1: feature(local, length, "scroll", 1.0, phoneRight: true, "THE WHEEL", ["Spin to", "scroll."], ["A click wheel on your phone.", "Turn, press, done."], accent)
    case 2: feature(local, length, "wall", 1.0, phoneRight: false, "ALBUM WALL", ["Flip through", "your shelf."], ["Shuffled every visit,", "lit by each cover."], accent)
    case 3: feature(local, length, "playing", 2.5, phoneRight: true, "NOW PLAYING", ["Hi-res.", "Hands on."], ["24-bit / 96 kHz FLAC.", "Scrub, rate and shuffle.", "See where the sound goes."], accent)
    case 4: feature(local, length, "signal", 3.9, phoneRight: false, "SIGNAL PATH", ["No", "guesswork."], ["Every step to your ears,", "marked as it really is."], accent)
    case 5:
        let looks: [(String, String, Double)] = [("Silver", "themes", 1.2), ("Black", "themes", 4.0), ("Slate", "themes", 7.0), ("Paper", "themes", 10.0),
            ("Pulse", "themes", 13.0), ("Aurora", "themes", 16.0), ("Grooves", "Grooves", 3.0), ("Halftone", "themes", 19.5)]
        let i = min(Int(local), 7), within = local - Double(i)
        let look = looks[i]
        phone(frame(look.1, look.2 + within), 1430, 540, 960 * (1.03 - 0.03 * ease(within / 0.3)))
        caption(local, length, true, "THEMES", ["Eight", "looks."], ["Pick one from a menu", "of previews."], accent)
        text(look.0, 150, 900, 72, rgb(accent), bold: true, alpha: ease(within / 0.15))
    case 6:
        let out = ease((length - local) / 0.25)
        text("Faces that move with the music.", 960, 56, 72, rgb(0xf4f5f7), center: true, bold: true, alpha: ease(local / 0.5) * out)
        for (i, name) in ["Pulse", "Aurora", "Grooves", "Halftone"].enumerated() {
            let p = ease((local - Double(i) * 0.25) / 0.6), x = 285 + CGFloat(i) * 450
            phone(frame(name, 0.8 + local), x, 575 + (1 - p) * 500, 800, alpha: p * out)
            text(name, x, 1005, 42, rgb(0xb7bcc8), center: true, alpha: p * out)
        }
    case 7: feature(local, length, "mac", 3.2, phoneRight: true, "GET MUSIC", ["Bring your", "own."], ["Send albums from your Mac", "over Wi-Fi.", "Search the Internet Archive."], accent)
    case 8:
        let out = ease((length - local) / 0.25)
        text("And there's more.", 960, 170, 96, rgb(0xf4f5f7), center: true, bold: true, alpha: ease(local / 0.4) * out)
        let chips = ["FLAC + MP3", "Folder browsing", "Cover picker", "Sleep timer", "Magnet links", "Mac library manager", "Spotify remote", "TalkBack labels", "Adaptive layout"]
        for (i, c) in chips.enumerated() {
            let p = ease((local - 0.3 - Double(i) * 0.17) / 0.35)
            let x = 360 + CGFloat(i % 3) * 600, y = 390 + CGFloat(i / 3) * 160 + (1 - p) * 30
            ctx.saveGState(); ctx.setAlpha(p * out); ctx.setStrokeColor(rgb(accent, 0.8)); ctx.setFillColor(rgb(0xffffff, 0.05)); ctx.setLineWidth(2)
            let box = CGPath(roundedRect: rect(x - 270, y, 540, 110), cornerWidth: 24, cornerHeight: 24, transform: nil)
            ctx.addPath(box); ctx.drawPath(using: .fillStroke); ctx.restoreGState()
            text(c, x, y + 32, 44, rgb(0xf4f5f7), center: true, alpha: p * out)
        }
    default:
        let p = ease(local / 0.7)
        // An original wheel mark that turns once.
        let c = CGPoint(x: 960, y: 1080 - 340)
        ctx.saveGState(); ctx.setAlpha(p); ctx.setFillColor(rgb(0xf4f5f7)); ctx.fillEllipse(in: CGRect(x: c.x - 150, y: c.y - 150, width: 300, height: 300))
        ctx.setFillColor(rgb(0x10131a)); ctx.fillEllipse(in: CGRect(x: c.x - 58, y: c.y - 58, width: 116, height: 116))
        let a = CGFloat.pi/2 - ease(local / 2.2) * .pi * 2
        ctx.setFillColor(rgb(accent)); ctx.fillEllipse(in: CGRect(x: c.x + 104 * cos(a) - 20, y: c.y + 104 * sin(a) - 20, width: 40, height: 40)); ctx.restoreGState()
        text("FLAC PLAYER", 960, 560, 150, rgb(0xf4f5f7), center: true, bold: true, alpha: ease((local - 0.3) / 0.6))
        text("A click-wheel style player for Android", 960, 750, 46, rgb(0xb7bcc8), center: true, alpha: ease((local - 0.8) / 0.6))
    }
    // Fade from and to black.
    let dim = max(1 - ease(t / 0.5), CGFloat(max(0, (t - (LENGTH - 0.8)) / 0.8)))
    if dim > 0 { ctx.setFillColor(rgb(0, dim)); ctx.fill(CGRect(x: 0, y: 0, width: W, height: H)) }
}

if args.count > 3 {
    for s in args[3].split(separator: ",") {
        draw(Double(s)!)
        try! NSBitmapImageRep(cgImage: ctx.makeImage()!).representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: "\(args[4])/still\(s).png"))
    }
} else {
    for n in 0..<Int(LENGTH * FPS) {
        autoreleasepool { draw(Double(n) / FPS); FileHandle.standardOutput.write(Data(bytesNoCopy: ctx.data!, count: W*H*4, deallocator: .none)) }
    }
}
