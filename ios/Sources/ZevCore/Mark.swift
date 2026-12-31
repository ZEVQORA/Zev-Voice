#if canImport(SwiftUI) && canImport(UIKit)
import SwiftUI
import UIKit

/// The Zev mark. `Brand` holds its points.
public struct ZevMark: Shape {
    public init() {}
    public func path(in r: CGRect) -> Path {
        let k = min(r.width / Brand.width, r.height / Brand.height)
        let x = r.midX - Brand.width * k / 2, y = r.midY - Brand.height * k / 2
        var p = Path()
        for s in Brand.strokes {
            func at(_ i: Int) -> CGPoint { CGPoint(x: x + s[i] * k, y: y + s[i + 1] * k) }
            p.move(to: at(0))
            for i in stride(from: 2, to: s.count, by: 6) { p.addCurve(to: at(i + 4), control1: at(i), control2: at(i + 2)) }
            p.closeSubpath()
        }
        return p
    }
}
#endif
