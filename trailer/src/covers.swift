import AppKit
// Six original album covers.
let out = CommandLine.arguments[1]
func rgb(_ h: Int) -> CGColor { CGColor(red: CGFloat(h>>16&255)/255, green: CGFloat(h>>8&255)/255, blue: CGFloat(h&255)/255, alpha: 1) }
struct G: RandomNumberGenerator { var s: UInt64; mutating func next() -> UInt64 { s &+= 0x9E3779B97F4A7C15; var z = s; z = (z ^ (z >> 30)) &* 0xBF58476D1CE4E5B9; return z ^ (z >> 31) } }
let palettes = [[0x0d1b4c,0xff6b4a,0xffc857,0x3ec1d3], [0x10231c,0xb8f2a6,0x2a9d8f,0xf4a261], [0xf2e8d5,0xd1495b,0x30638e,0x003d5b],
                [0x1a0b2e,0xf72585,0x7209b7,0x4cc9f0], [0xe9c46a,0x264653,0xe76f51,0xf4f1de], [0x081c15,0x52b788,0xd8f3dc,0x1b4965]]
for (n, p) in palettes.enumerated() {
    let s: CGFloat = 900
    let c = CGContext(data: nil, width: 900, height: 900, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    var r = G(s: UInt64(n * 7 + 3))
    c.setFillColor(rgb(p[0])); c.fill(CGRect(x: 0, y: 0, width: s, height: s))
    switch n {
    case 0: for i in 0..<9 { c.setFillColor(rgb(p[1 + i % 3])); let d = s * (0.95 - CGFloat(i) * 0.1); c.fillEllipse(in: CGRect(x: (s-d)/2, y: -d/2 + 120, width: d, height: d)) }
    case 1: for i in 0..<14 { c.setStrokeColor(rgb(p[1 + i % 3])); c.setLineWidth(22); c.beginPath(); c.move(to: CGPoint(x: -20, y: CGFloat(i) * 70))
            for x in stride(from: 0, through: 920, by: 20) { c.addLine(to: CGPoint(x: CGFloat(x), y: CGFloat(i)*70 + 70 * sin(CGFloat(x)/130 + CGFloat(i)*0.5))) }; c.strokePath() }
    case 2: for x in 0..<5 { for y in 0..<5 { c.setFillColor(rgb(p[Int.random(in: 1...3, using: &r)])); let q = CGRect(x: CGFloat(x)*180, y: CGFloat(y)*180, width: 180, height: 180)
            let corner = [CGPoint(x: q.minX, y: q.minY), CGPoint(x: q.maxX, y: q.minY), CGPoint(x: q.maxX, y: q.maxY), CGPoint(x: q.minX, y: q.maxY)].randomElement(using: &r)!
            c.saveGState(); c.clip(to: q); c.fillEllipse(in: CGRect(x: corner.x-180, y: corner.y-180, width: 360, height: 360)); c.restoreGState() } }
    case 3: c.setFillColor(rgb(p[1])); c.fillEllipse(in: CGRect(x: 200, y: 300, width: 500, height: 500)); c.setFillColor(rgb(p[0]))
            for i in 0..<9 { c.fill(CGRect(x: 0, y: 300 + CGFloat(i)*40, width: s, height: CGFloat(22 - i*2))) }
            c.setStrokeColor(rgb(p[3])); c.setLineWidth(4); for i in -8...8 { c.move(to: CGPoint(x: 450, y: 300)); c.addLine(to: CGPoint(x: 450 + CGFloat(i)*130, y: 0)) }
            for y in [40, 100, 180, 260] { c.move(to: CGPoint(x: 0, y: y)); c.addLine(to: CGPoint(x: 900, y: y)) }; c.strokePath()
    case 4: for i in 0..<4 { c.setFillColor(rgb(p[[1,2,3,1][i]])); c.beginPath(); let b = CGFloat(i)*150
            c.move(to: CGPoint(x: -50, y: 0)); c.addLine(to: CGPoint(x: 200 + b, y: 700 - b)); c.addLine(to: CGPoint(x: 520 + b, y: 0)); c.fillPath() }
            c.setFillColor(rgb(p[2])); c.fillEllipse(in: CGRect(x: 620, y: 620, width: 180, height: 180))
    default: for _ in 0..<60 { c.setFillColor(rgb(p[Int.random(in: 1...3, using: &r)])); let d = CGFloat.random(in: 30...260, using: &r); c.setAlpha(0.75)
            c.fillEllipse(in: CGRect(x: .random(in: -100...850, using: &r), y: .random(in: -100...850, using: &r), width: d, height: d)) } }
    let data = NSBitmapImageRep(cgImage: c.makeImage()!).representation(using: .jpeg, properties: [.compressionFactor: 0.92])!
    try! data.write(to: URL(fileURLWithPath: "\(out)/cover\(n).jpg"))
}
