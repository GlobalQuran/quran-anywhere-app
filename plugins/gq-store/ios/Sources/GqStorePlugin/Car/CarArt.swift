import UIKit
import CoreText

/// The pictures the car shows, drawn here so they match the app: the calligraphic surah name on rings of light (the Listen view's Ripples),
/// as the Now Playing artwork, as list thumbnails and on the quick-pick grid.
enum CarArt {
    private static let gold = UIColor(red: 0.875, green: 0.765, blue: 0.40, alpha: 1)      // #dfc366
    private static let goldPale = UIColor(red: 0.965, green: 0.894, blue: 0.651, alpha: 1) // #f6e4a6
    private static let caption = UIColor(red: 0.812, green: 0.702, blue: 0.353, alpha: 1)  // #cfb35a
    private static var nameDescriptor: CTFontDescriptor? = {
        let urls = [Bundle.main.url(forResource: "sura_names", withExtension: "woff2", subdirectory: "public/fonts"),
                    Bundle.main.url(forResource: "sura_names", withExtension: "woff2")]
        for case let u? in urls {
            CTFontManagerRegisterFontsForURL(u as CFURL, .process, nil)
            if let d = (CTFontManagerCreateFontDescriptorsFromURL(u as CFURL) as? [CTFontDescriptor])?.first { return d }
        }
        return nil
    }()
    private static var cache: [String: UIImage] = [:]
    private static let lock = NSLock()

    private static func nameFont(_ size: CGFloat) -> UIFont? {
        guard let d = nameDescriptor else { return nil }
        return CTFontCreateWithFontDescriptor(d, size, nil) as UIFont
    }

    private static func background(_ ctx: CGContext, _ size: CGSize) {
        let space = CGColorSpaceCreateDeviceRGB()
        let colors = [UIColor(red: 0.184, green: 0.290, blue: 0.314, alpha: 1).cgColor, UIColor(red: 0.082, green: 0.141, blue: 0.169, alpha: 1).cgColor] as CFArray
        if let g = CGGradient(colorsSpace: space, colors: colors, locations: [0, 0.72]) {
            ctx.drawRadialGradient(g, startCenter: CGPoint(x: size.width / 2, y: size.height * 0.42), startRadius: 0,
                                   endCenter: CGPoint(x: size.width / 2, y: size.height * 0.42), endRadius: size.width * 0.75, options: [.drawsAfterEndLocation])
        }
    }

    private static func rings(_ ctx: CGContext, _ size: CGSize, outer: CGFloat) {
        let c = CGPoint(x: size.width / 2, y: size.height * 0.49)
        let radii: [(CGFloat, CGFloat)] = [(0.47, 0.10), (0.38, 0.17), (0.29, 0.26), (0.21, 0.38)]
        ctx.setLineWidth(max(1, size.width / 360))
        for (r, a) in radii {
            ctx.setStrokeColor(gold.withAlphaComponent(a).cgColor)
            let rad = outer * r * 2
            ctx.strokeEllipse(in: CGRect(x: c.x - rad, y: c.y - rad, width: rad * 2, height: rad * 2))
        }
    }

    private static func drawName(_ n: Int, in rect: CGRect, size: CGFloat, color: UIColor) {
        let text = CarCatalog.ligature(n)
        let font = nameFont(size) ?? UIFont.systemFont(ofSize: size * 0.5, weight: .semibold)
        let shown = nameFont(size) == nil ? CarCatalog.surah(n).en : text
        let attrs: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: color]
        let s = NSAttributedString(string: shown, attributes: attrs)
        let w = min(rect.width * 0.86, s.size().width)
        let scale = s.size().width > 0 ? w / s.size().width : 1
        let sized = NSAttributedString(string: shown, attributes: [.font: (nameFont(size * scale) ?? font.withSize(size * scale)), .foregroundColor: color])
        let sz = sized.size()
        sized.draw(at: CGPoint(x: rect.midX - sz.width / 2, y: rect.midY - sz.height / 2))
    }

    /// The Now Playing picture: rings, the calligraphic name and "AL-BAQARA · 2:255".
    static func artwork(surah n: Int, label: String, side: CGFloat = 600) -> UIImage {
        let key = "a-\(n)-\(label)-\(Int(side))"
        lock.lock(); if let c = cache[key] { lock.unlock(); return c }; lock.unlock()
        let size = CGSize(width: side, height: side)
        let img = UIGraphicsImageRenderer(size: size, format: { let f = UIGraphicsImageRendererFormat(); f.scale = 1; return f }()).image { r in
            let ctx = r.cgContext
            background(ctx, size)
            rings(ctx, size, outer: side)
            drawName(n, in: CGRect(x: 0, y: side * 0.28, width: side, height: side * 0.42), size: side * 0.2, color: goldPale)
            let para = NSMutableParagraphStyle(); para.alignment = .center
            let cap = NSAttributedString(string: label, attributes: [.font: UIFont.systemFont(ofSize: side * 0.036, weight: .semibold), .foregroundColor: caption, .kern: side * 0.007, .paragraphStyle: para])
            cap.draw(in: CGRect(x: 0, y: side * 0.88, width: side, height: side * 0.06))
        }
        lock.lock(); cache[key] = img; lock.unlock()
        return img
    }

    /// A list thumbnail or grid picture: a small round-cornered square with the calligraphic name.
    static func thumb(surah n: Int, side: CGFloat = 120) -> UIImage {
        let key = "t-\(n)-\(Int(side))"
        lock.lock(); if let c = cache[key] { lock.unlock(); return c }; lock.unlock()
        let size = CGSize(width: side, height: side)
        let img = UIGraphicsImageRenderer(size: size, format: { let f = UIGraphicsImageRendererFormat(); f.scale = 1; return f }()).image { r in
            let ctx = r.cgContext
            UIBezierPath(roundedRect: CGRect(origin: .zero, size: size), cornerRadius: side * 0.2).addClip()
            background(ctx, size)
            ctx.setStrokeColor(gold.withAlphaComponent(0.35).cgColor); ctx.setLineWidth(max(1, side / 60))
            let inset = side * 0.12
            ctx.strokeEllipse(in: CGRect(x: inset, y: inset, width: side - inset * 2, height: side - inset * 2))
            drawName(n, in: CGRect(x: 0, y: 0, width: side, height: side), size: side * 0.3, color: goldPale)
        }
        lock.lock(); cache[key] = img; lock.unlock()
        return img
    }

    /// The gold "Continue" picture for the quick-pick grid: a play triangle on the gold gradient.
    static func playTile(side: CGFloat = 120) -> UIImage {
        let size = CGSize(width: side, height: side)
        return UIGraphicsImageRenderer(size: size, format: { let f = UIGraphicsImageRendererFormat(); f.scale = 1; return f }()).image { r in
            let ctx = r.cgContext
            UIBezierPath(roundedRect: CGRect(origin: .zero, size: size), cornerRadius: side * 0.2).addClip()
            let colors = [UIColor(red: 0.90, green: 0.78, blue: 0.40, alpha: 1).cgColor, UIColor(red: 0.62, green: 0.50, blue: 0.20, alpha: 1).cgColor] as CFArray
            if let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors, locations: [0, 1]) {
                ctx.drawLinearGradient(g, start: .zero, end: CGPoint(x: side, y: side), options: [])
            }
            let tri = UIBezierPath()
            tri.move(to: CGPoint(x: side * 0.40, y: side * 0.28)); tri.addLine(to: CGPoint(x: side * 0.74, y: side * 0.5)); tri.addLine(to: CGPoint(x: side * 0.40, y: side * 0.72)); tri.close()
            UIColor(red: 0.063, green: 0.094, blue: 0.102, alpha: 1).setFill(); tri.fill()
        }
    }
}
