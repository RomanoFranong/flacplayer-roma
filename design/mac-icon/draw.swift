import AppKit
// Album Drop's icon: an album falling into the phone app's wheel. Writes AlbumDrop-1024.png, a size preview and
// mac/AppIcon.icns. Run from this folder.
func rgb(_ h: Int, _ a: CGFloat = 1) -> CGColor { CGColor(srgbRed: CGFloat(h>>16&255)/255, green: CGFloat(h>>8&255)/255, blue: CGFloat(h&255)/255, alpha: a) }
let space = CGColorSpace(name: CGColorSpace.sRGB)!
func canvas(_ w: Int, _ h: Int) -> CGContext { CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)! }
func save(_ c: CGContext, _ name: String) { try! NSBitmapImageRep(cgImage: c.makeImage()!).representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: name)) }
func linear(_ c: CGContext, _ colors: [CGColor], _ from: CGFloat, _ to: CGFloat) {
    c.drawLinearGradient(CGGradient(colorsSpace: space, colors: colors as CFArray, locations: nil)!,
        start: CGPoint(x: 512, y: from), end: CGPoint(x: 512, y: to), options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
}
func circle(_ x: CGFloat, _ y: CGFloat, _ r: CGFloat) -> CGRect { CGRect(x: x - r, y: y - r, width: 2*r, height: 2*r) }

/// The small version drops the glyphs and motion lines, which only blur at 16 and 32 points.
func icon(small: Bool) -> CGImage {
let c = canvas(1024, 1024)
// Apple's icon grid: an 824 square with its own soft shadow, on clear.
let tile = CGPath(roundedRect: CGRect(x: 100, y: 100, width: 824, height: 824), cornerWidth: 186, cornerHeight: 186, transform: nil)
c.saveGState(); c.setShadow(offset: CGSize(width: 0, height: -12), blur: 28, color: rgb(0, 0.35)); c.addPath(tile); c.setFillColor(rgb(0x17509f)); c.fillPath(); c.restoreGState()
c.saveGState(); c.addPath(tile); c.clip()
linear(c, [rgb(0x5aa9f0), rgb(0x17509f)], 924, 100)

// The wheel, with the glyphs of the phone app's icon.
let wx: CGFloat = 512, wy: CGFloat = small ? 410 : 372, R: CGFloat = small ? 290 : 250
c.saveGState(); c.setShadow(offset: CGSize(width: 0, height: -20), blur: 36, color: rgb(0x06224d, 0.5)); c.setFillColor(rgb(0xfafafa)); c.fillEllipse(in: circle(wx, wy, R)); c.restoreGState()
c.setFillColor(rgb(0xd3d8df)); c.fillEllipse(in: circle(wx, wy, small ? 130 : 98))
c.setFillColor(rgb(0x2f7fdb)); c.fillEllipse(in: circle(wx, wy, small ? 104 : 76))
if !small {
c.setFillColor(rgb(0x3a4350))
func tri(_ x: CGFloat, _ y: CGFloat, _ dir: CGFloat) { c.move(to: CGPoint(x: x, y: y + 27)); c.addLine(to: CGPoint(x: x + 34*dir, y: y)); c.addLine(to: CGPoint(x: x, y: y - 27)); c.fillPath() }
tri(wx + 136, wy, 1); tri(wx + 170, wy, 1); c.fill(CGRect(x: wx + 204, y: wy - 27, width: 12, height: 54))
tri(wx - 136, wy, -1); tri(wx - 170, wy, -1); c.fill(CGRect(x: wx - 216, y: wy - 27, width: 12, height: 54))
tri(wx - 46, wy - 172, 1); c.fill(CGRect(x: wx + 4, y: wy - 199, width: 15, height: 54)); c.fill(CGRect(x: wx + 32, y: wy - 199, width: 15, height: 54))

}

// Falling lines above the album.
if !small {
c.setStrokeColor(rgb(0xffffff, 0.7)); c.setLineCap(.round); c.setLineWidth(24)
for (x, a, b) in [(396.0, 832.0, 858.0), (512.0, 842.0, 888.0), (628.0, 832.0, 858.0)] { c.move(to: CGPoint(x: x, y: a)); c.addLine(to: CGPoint(x: x, y: b)); c.strokePath() }
}

// The album, tipped a little, about to land in the wheel.
c.saveGState(); c.translateBy(x: 512, y: small ? 660 : 618); c.rotate(by: -0.14)
if small { c.scaleBy(x: 1.25, y: 1.25) }
let cover = CGRect(x: -170, y: -170, width: 340, height: 340)
let path = CGPath(roundedRect: cover, cornerWidth: 34, cornerHeight: 34, transform: nil)
c.saveGState(); c.setShadow(offset: CGSize(width: 0, height: -24), blur: 44, color: rgb(0x06224d, 0.55)); c.addPath(path); c.setFillColor(rgb(0x14265c)); c.fillPath(); c.restoreGState()
c.addPath(path); c.clip()
// An original sleeve: a sun of rings coming up.
for (i, color) in [0xff6b4a, 0xffc857, 0x3ec1d3, 0xff6b4a, 0xffc857, 0x14265c].enumerated() { c.setFillColor(rgb(color)); c.fillEllipse(in: circle(0, -170, 290 - CGFloat(i)*46)) }
c.restoreGState()
c.restoreGState()
return c.makeImage()!
}

let full = icon(small: false), little = icon(small: true)
func scaled(_ image: CGImage, _ size: Int, _ path: String) {
    let c = canvas(size, size); c.interpolationQuality = .high
    c.draw(image, in: CGRect(x: 0, y: 0, width: size, height: size)); save(c, path)
}
scaled(full, 1024, "AlbumDrop-1024.png")
let set = NSTemporaryDirectory() + "AppIcon.iconset"
try! FileManager.default.createDirectory(atPath: set, withIntermediateDirectories: true)
for points in [16, 32, 128, 256, 512] {
    for scale in [1, 2] {
        scaled(points <= 32 ? little : full, points * scale, "\(set)/icon_\(points)x\(points)\(scale == 2 ? "@2x" : "").png")
    }
}
let pack = try! Process.run(URL(fileURLWithPath: "/usr/bin/iconutil"), arguments: ["-c", "icns", set, "-o", "../../mac/AppIcon.icns"])
pack.waitUntilExit()

// The sizes the Dock and Finder use, on light and dark.
let sheet = canvas(1100, 640)
sheet.interpolationQuality = .high
for (row, bg) in [(1, 0xececee), (0, 0x1e1f22)] {
    sheet.setFillColor(rgb(bg)); sheet.fill(CGRect(x: 0, y: row*320, width: 1100, height: 320))
    var x: CGFloat = 30
    for s: CGFloat in [256, 128, 64, 32, 16] { sheet.draw(s <= 32 ? little : full, in: CGRect(x: x, y: CGFloat(row*320) + 160 - s/2, width: s, height: s)); x += s + 60 }
}
save(sheet, "preview-sizes.png")
