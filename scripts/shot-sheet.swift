import AppKit
// sheet <out.jpg> <cell width> <dir>... : one row per folder, its pictures side by side
let a = Array(CommandLine.arguments.dropFirst()); let out = a[0]; let cw = Int(a[1])!; let dirs = Array(a.dropFirst(2))
func files(_ d: String) -> [String] { ((try? FileManager.default.contentsOfDirectory(atPath: d)) ?? []).filter { $0.hasSuffix(".jpg") }.sorted() }
let first = NSImageRep(contentsOfFile: dirs[0] + "/" + files(dirs[0])[0])!
let ch = Int(Double(cw) * Double(first.pixelsHigh) / Double(first.pixelsWide)), lab = 20
let W = cw*5, H = (ch+lab)*dirs.count
let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: W, pixelsHigh: H, bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
NSGraphicsContext.saveGraphicsState(); NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
NSColor.red.setFill(); NSRect(x: 0, y: 0, width: W, height: H).fill()
for (r, d) in dirs.enumerated() {
  let y = H - (r+1)*(ch+lab)
  (URL(fileURLWithPath: d).lastPathComponent as NSString).draw(at: NSPoint(x: 6, y: y+ch+2), withAttributes: [.foregroundColor: NSColor.white, .font: NSFont.boldSystemFont(ofSize: 14)])
  for (c, f) in files(d).enumerated() { NSImage(contentsOfFile: d + "/" + f)?.draw(in: NSRect(x: c*cw+2, y: y, width: cw-4, height: ch)) }
}
NSGraphicsContext.restoreGraphicsState()
try! rep.representation(using: .jpeg, properties: [.compressionFactor: 0.85])!.write(to: URL(fileURLWithPath: out))
