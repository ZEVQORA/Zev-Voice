#if canImport(UIKit)
import ImageIO
import UIKit

/// Temuge's face, cut from the picture the app already has. Small: a keyboard has little memory.
public enum Face {
    public static func load(_ path: String?) -> UIImage? {
        let how: [CFString: Any] = [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceThumbnailMaxPixelSize: 360]
        guard let path, let source = CGImageSourceCreateWithURL(URL(fileURLWithPath: path) as CFURL, nil), let all = CGImageSourceCreateThumbnailAtIndex(source, 0, how as CFDictionary) else { return nil }
        let w = CGFloat(all.width), part = CGRect(x: w * 0.294, y: w * 0.086, width: w * 0.403, height: w * 0.403).integral
        return all.cropping(to: part).map { UIImage(cgImage: $0) }
    }
}
#endif
