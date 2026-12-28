// Fabrique l'icône iPhone (1024x1024, opaque) à partir de l'icône Android.
import AppKit

let args = CommandLine.arguments
guard args.count == 3,
      let data = FileManager.default.contents(atPath: args[1]),
      let source = NSBitmapImageRep(data: data),
      let image = source.cgImage,
      let space = CGColorSpace(name: CGColorSpace.sRGB),
      let context = CGContext(data: nil, width: 1024, height: 1024, bitsPerComponent: 8,
                              bytesPerRow: 0, space: space,
                              bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)
else { fatalError("Icône source illisible") }

// Fond : la couleur de l'icône près du bord haut (les coins Android sont transparents)
var background = NSColor.black.cgColor
for y in 0..<source.pixelsHigh {
    if let color = source.colorAt(x: source.pixelsWide / 2, y: y), color.alphaComponent > 0.99 {
        let inside = source.colorAt(x: source.pixelsWide / 2, y: min(y + 3, source.pixelsHigh - 1)) ?? color
        background = inside.withAlphaComponent(1).cgColor
        break
    }
}

let rect = CGRect(x: 0, y: 0, width: 1024, height: 1024)
context.setFillColor(background)
context.fill(rect)
context.interpolationQuality = .high
context.draw(image, in: rect)

guard let result = context.makeImage(),
      let png = NSBitmapImageRep(cgImage: result).representation(using: .png, properties: [:])
else { fatalError("Icône non générée") }
try! png.write(to: URL(fileURLWithPath: args[2]))
