import MediaAccessibility
import UIKit

/// The caption style chosen in the Apple TV's Accessibility settings, for the subtitles this app draws itself.
struct CaptionStyle {
    let attributes: [NSAttributedString.Key: Any]
    let background: UIColor

    init(size: CaptionSize) {
        let domain = MACaptionAppearanceDomain.user
        func color(_ value: Unmanaged<CGColor>, _ opacity: CGFloat) -> UIColor { UIColor(cgColor: value.takeRetainedValue()).withAlphaComponent(opacity) }
        let relative = MACaptionAppearanceGetRelativeCharacterSize(domain, nil)
        let descriptor = MACaptionAppearanceCopyFontDescriptorForStyle(domain, nil, .default).takeRetainedValue() as UIFontDescriptor
        let font = UIFont(descriptor: descriptor, size: size.points(relative: Double(relative)))
        var attributes: [NSAttributedString.Key: Any] = [
            .font: font,
            .foregroundColor: color(MACaptionAppearanceCopyForegroundColor(domain, nil), MACaptionAppearanceGetForegroundOpacity(domain, nil)),
        ]
        let shadow = NSShadow()
        shadow.shadowColor = UIColor.black
        switch MACaptionAppearanceGetTextEdgeStyle(domain, nil) {
        case .uniform: attributes[.strokeColor] = UIColor.black; attributes[.strokeWidth] = -4
        case .raised: shadow.shadowOffset = CGSize(width: 1, height: 2); attributes[.shadow] = shadow
        case .depressed: shadow.shadowOffset = CGSize(width: -1, height: -2); attributes[.shadow] = shadow
        case .dropShadow: shadow.shadowOffset = CGSize(width: 2, height: 3); shadow.shadowBlurRadius = 5; attributes[.shadow] = shadow
        default: break
        }
        self.attributes = attributes
        // One box behind the lines stands for both the text's background and the window around it.
        let text = MACaptionAppearanceGetBackgroundOpacity(domain, nil), window = MACaptionAppearanceGetWindowOpacity(domain, nil)
        background = text > 0 ? color(MACaptionAppearanceCopyBackgroundColor(domain, nil), text) : color(MACaptionAppearanceCopyWindowColor(domain, nil), window)
    }
}
