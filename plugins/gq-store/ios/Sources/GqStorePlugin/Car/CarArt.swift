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

    /// The Now Playing picture, also the small card beside the map: the Arabic name, large, on rings of light (no small text: it would not be readable at card size).
    static func artwork(surah n: Int, side: CGFloat = 600) -> UIImage {
        let key = "a-\(n)-\(Int(side))"
        lock.lock(); if let c = cache[key] { lock.unlock(); return c }; lock.unlock()
        let size = CGSize(width: side, height: side)
        let img = UIGraphicsImageRenderer(size: size, format: { let f = UIGraphicsImageRendererFormat(); f.scale = 1; return f }()).image { r in
            let ctx = r.cgContext
            background(ctx, size)
            rings(ctx, size, outer: side)
            drawName(n, in: CGRect(x: 0, y: side * 0.22, width: side, height: side * 0.54), size: side * 0.3, color: goldPale)
        }
        lock.lock(); cache[key] = img; lock.unlock()
        return img
    }

    /// A list thumbnail or grid picture: a small round-cornered square with the calligraphic name in a thin circle. The circle fills with the
    /// person's progress (a gold disc with a dark name when the surah is finished); not started looks as it did before there was progress.
    static func thumb(surah n: Int, side: CGFloat = 120, ring: GqRing? = nil) -> UIImage {
        let ring = ring?.shown == true ? ring : nil
        let key = "t-\(n)-\(Int(side))", state = ring.map { "\($0.done)" } ?? ""   // one picture kept per surah and size: the one for `state`
        lock.lock(); if let c = thumbs[key], c.state == state { lock.unlock(); return c.image }; lock.unlock()
        let size = CGSize(width: side, height: side)
        let img = UIGraphicsImageRenderer(size: size, format: { let f = UIGraphicsImageRendererFormat(); f.scale = 1; return f }()).image { r in
            let ctx = r.cgContext
            UIBezierPath(roundedRect: CGRect(origin: .zero, size: size), cornerRadius: side * 0.2).addClip()
            background(ctx, size)
            let inset = side * 0.12, circle = CGRect(x: inset, y: inset, width: side - inset * 2, height: side - inset * 2)
            guard let ring else {
                ctx.setStrokeColor(gold.withAlphaComponent(0.35).cgColor); ctx.setLineWidth(max(1, side / 60))
                ctx.strokeEllipse(in: circle)
                drawName(n, in: CGRect(x: 0, y: 0, width: side, height: side), size: side * 0.3, color: goldPale)
                return
            }
            ctx.setLineWidth(side * 0.05); ctx.setLineCap(.round)
            ctx.setStrokeColor(gold.withAlphaComponent(ring.full ? 1 : 0.28).cgColor)
            ctx.strokeEllipse(in: circle)
            if ring.full {
                ctx.setFillColor(gold.cgColor); ctx.fillEllipse(in: circle.insetBy(dx: side * 0.05, dy: side * 0.05))
            } else if ring.done > 0 {   // clockwise from the top
                ctx.setStrokeColor(gold.cgColor)
                ctx.addArc(center: CGPoint(x: side / 2, y: side / 2), radius: side * 0.38, startAngle: -.pi / 2, endAngle: -.pi / 2 + .pi * 2 * ring.part, clockwise: false)
                ctx.strokePath()
            }
            // a wide name stays inside the ring
            drawName(n, in: CGRect(x: side * 0.14, y: 0, width: side * 0.72, height: side), size: side * 0.3, color: ring.full ? UIColor(red: 0.082, green: 0.141, blue: 0.169, alpha: 1) : goldPale)
        }
        lock.lock(); thumbs[key] = (state, img); lock.unlock()
        return img
    }
    private static var thumbs: [String: (state: String, image: UIImage)] = [:]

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

    // MARK: the picture moving with the voice (design H1)
    /// One frame of the Ripples look: a halo that swells with the voice, rings of light leaving the centre, and a ring of sixteen soft lobes
    /// around the name that follows the voice's waveform (as `lsBgRipples` in the reader's app.js). `time` in seconds of recitation.
    static func ripples(surah n: Int, amp: CGFloat, time: Double, wave: [Float], side: CGFloat = 480) -> UIImage {
        let size = CGSize(width: side, height: side)
        return UIGraphicsImageRenderer(size: size, format: { let f = UIGraphicsImageRendererFormat(); f.scale = 1; return f }()).image { r in
            let ctx = r.cgContext
            background(ctx, size)
            let c = CGPoint(x: side / 2, y: side * 0.49), R = side * 0.5
            // the halo
            let hal = 0.13 + amp * 0.3
            if let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: [gold.withAlphaComponent(hal).cgColor, gold.withAlphaComponent(0.045 + amp * 0.05).cgColor, gold.withAlphaComponent(0).cgColor] as CFArray, locations: [0, 0.45, 1]) {
                ctx.drawRadialGradient(g, startCenter: c, startRadius: 0, endCenter: c, endRadius: R * (1.05 + amp * 0.25), options: [])
            }
            // rings of light spreading outward
            ctx.setLineCap(.round); ctx.setLineJoin(.round)
            for k in 0..<6 {
                let f = CGFloat((time * 0.16 + Double(k) / 6).truncatingRemainder(dividingBy: 1))
                let rad = R * 0.3 + f * R * 0.95 * (1 + amp * 0.12)
                let a = pow(1 - f, 1.3) * 0.42 * (0.6 + amp * 1.1)
                ctx.setStrokeColor(gold.withAlphaComponent(min(1, a)).cgColor)
                ctx.setLineWidth((1.4 + (1 - f) * 1.8) * side / 360)
                ctx.strokeEllipse(in: CGRect(x: c.x - rad, y: c.y - rad, width: rad * 2, height: rad * 2))
            }
            // the ring that follows the voice
            let N = 128, base = R * (0.62 + 0.02 * CGFloat(sin(time * 1.2)))
            let live = wave.contains { abs($0) > 0.0005 }
            for pass in 0..<2 {
                let path = CGMutablePath()
                for i in 0...N {
                    let t = Double(i % N) / Double(N), a = t * .pi * 2 - .pi / 2
                    let s: CGFloat = live ? CGFloat(wave[min(wave.count - 1, Int(t * Double(wave.count - 1)))]) * 2.2
                        : CGFloat(sin(t * .pi * 16 + time * 3)) * 0.12 * (0.4 + amp) + CGFloat(sin(t * .pi * 32 - time * 2)) * 0.06 * amp
                    let rr = base * (1 + CGFloat(pass) * 0.1) + s * R * (0.2 - CGFloat(pass) * 0.07) * (0.5 + amp)
                    let p = CGPoint(x: c.x + CGFloat(cos(a)) * rr, y: c.y + CGFloat(sin(a)) * rr)
                    i == 0 ? path.move(to: p) : path.addLine(to: p)
                }
                path.closeSubpath()
                ctx.addPath(path)
                ctx.setLineWidth((pass == 0 ? 2.4 : 1.2) * side / 360)
                ctx.setStrokeColor((pass == 0 ? goldPale : gold).withAlphaComponent(min(1, 0.55 * (pass == 0 ? 1 : 0.55) * (0.6 + amp * 0.9))).cgColor)
                ctx.strokePath()
            }
            drawName(n, in: CGRect(x: 0, y: side * 0.25, width: side, height: side * 0.48), size: side * 0.26, color: goldPale)
        }
    }

    // MARK: Now Playing button pictures
    /// The speed button shows the speed itself ("1.25×"), so a tap visibly does something.
    static func speedLabel(_ rate: Float) -> UIImage {
        let text = (rate == 1 ? "1" : String(format: "%g", rate)) + "×"
        let side: CGFloat = 60
        let img = UIGraphicsImageRenderer(size: CGSize(width: side, height: side)).image { _ in
            var size: CGFloat = 26
            var a = NSAttributedString(string: text, attributes: [.font: UIFont.systemFont(ofSize: size, weight: .bold)])
            while a.size().width > side - 4, size > 10 { size -= 1; a = NSAttributedString(string: text, attributes: [.font: UIFont.systemFont(ofSize: size, weight: .bold)]) }
            let s = a.size()
            a.draw(at: CGPoint(x: (side - s.width) / 2, y: (side - s.height) / 2))
        }
        return img.withRenderingMode(.alwaysTemplate)
    }

    /// Voices: two speech bubbles, Arabic and English (design I3 B), instead of a microphone, which reads as recording.
    static func voicesIcon(side: CGFloat = 60) -> UIImage {
        let img = UIGraphicsImageRenderer(size: CGSize(width: side, height: side)).image { r in
            let k = side / 24, ctx = r.cgContext
            ctx.setStrokeColor(UIColor.black.cgColor); ctx.setLineWidth(1.7 * k); ctx.setLineJoin(.round); ctx.setLineCap(.round)
            let a = CGMutablePath()
            a.move(to: CGPoint(x: 3 * k, y: 4 * k)); a.addLine(to: CGPoint(x: 14 * k, y: 4 * k)); a.addLine(to: CGPoint(x: 14 * k, y: 12 * k))
            a.addLine(to: CGPoint(x: 8.5 * k, y: 12 * k)); a.addLine(to: CGPoint(x: 5 * k, y: 15 * k)); a.addLine(to: CGPoint(x: 5 * k, y: 12 * k))
            a.addLine(to: CGPoint(x: 3 * k, y: 12 * k)); a.closeSubpath()
            let b = CGMutablePath()
            b.move(to: CGPoint(x: 16.5 * k, y: 9 * k)); b.addLine(to: CGPoint(x: 21 * k, y: 9 * k)); b.addLine(to: CGPoint(x: 21 * k, y: 17 * k))
            b.addLine(to: CGPoint(x: 19 * k, y: 17 * k)); b.addLine(to: CGPoint(x: 19 * k, y: 20 * k)); b.addLine(to: CGPoint(x: 15.5 * k, y: 17 * k))
            b.addLine(to: CGPoint(x: 10 * k, y: 17 * k)); b.addLine(to: CGPoint(x: 10 * k, y: 14 * k))
            ctx.addPath(a); ctx.addPath(b); ctx.strokePath()
            let ar = NSAttributedString(string: "ع", attributes: [.font: UIFont.systemFont(ofSize: 7.5 * k, weight: .bold), .foregroundColor: UIColor.black])
            let s1 = ar.size(); ar.draw(at: CGPoint(x: 8.5 * k - s1.width / 2, y: 8 * k - s1.height / 2))
            let en = NSAttributedString(string: "A", attributes: [.font: UIFont.systemFont(ofSize: 6.5 * k, weight: .heavy), .foregroundColor: UIColor.black])
            let s2 = en.size(); en.draw(at: CGPoint(x: 16.5 * k - s2.width / 2, y: 13.4 * k - s2.height / 2))
        }
        return img.withRenderingMode(.alwaysTemplate)
    }
}
