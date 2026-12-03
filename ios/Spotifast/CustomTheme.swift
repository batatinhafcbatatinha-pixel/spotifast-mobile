import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// Why a theme file could not be read, in the phone's language.
struct ThemeError: Error {
    let message: String
}

/// A theme someone wrote as a small JSON file (see THEMES.md):
///
/// ```json
/// { "name": "Solarized", "dark": true, "accent": "#B58900", "background": "#002B36" }
/// ```
///
/// Only `name` is required. Colours left out come from Spotifast's own
/// Dark or Light palette, whichever `dark` picks.
struct CustomTheme: Identifiable, Equatable {
    let name: String
    let dark: Bool
    /// Each colour as `#RRGGBB` or `#RRGGBBAA`, by its key in the file.
    let colours: [String: String]
    /// `default`, `monospace` or `serif`.
    let font: String

    var id: String { name }

    /// The longest theme file accepted; real ones are a few hundred bytes.
    static let maxBytes = 16 * 1024
    /// The longest theme name accepted.
    static let maxName = 40
    static let keys = ["accent", "background", "surface", "raised", "track", "muted", "text"]

    private static let darkColours: [String: String] = [
        "accent": "#1ED760", "background": "#0F1114", "surface": "#181B20", "raised": "#2A2F36",
        "track": "#4A5059", "muted": "#A5ADBA", "text": "#E8EAED",
    ]
    private static let lightColours: [String: String] = [
        "accent": "#128A3E", "background": "#F7F8FA", "surface": "#ECEEF2", "raised": "#E1E4EA",
        "track": "#C5CAD3", "muted": "#5F6670", "text": "#15181C",
    ]

    /// Reads a theme, or throws a `ThemeError` saying what is wrong.
    static func parse(_ text: String) throws -> CustomTheme {
        if text.utf8.count > maxBytes { throw ThemeError(message: String(localized: "That theme is too large.")) }
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let json = (try? JSONSerialization.jsonObject(with: Data(trimmed.utf8))) as? [String: Any] else {
            throw ThemeError(message: String(localized: "That is not a theme file (it is not JSON)."))
        }
        let name = ((json["name"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if name.isEmpty { throw ThemeError(message: String(localized: "The theme needs a \"name\".")) }
        if name.count > maxName { throw ThemeError(message: String(localized: "The theme's name is longer than 40 characters.")) }
        let dark = (json["dark"] as? Bool) ?? true
        let base = dark ? darkColours : lightColours
        var colours: [String: String] = [:]
        for key in keys {
            guard let value = json[key] else {
                colours[key] = base[key] ?? "#000000"
                continue
            }
            guard let text = value as? String, let hex = normalizedColour(text) else {
                throw ThemeError(message: String(localized: "\"\(key)\" must be a colour like #1ED760."))
            }
            colours[key] = hex
        }
        let font: String
        let asked = ((json["font"] as? String) ?? "default").lowercased()
        switch asked {
        case "default", "sans", "": font = "default"
        case "monospace", "mono": font = "monospace"
        case "serif": font = "serif"
        default: throw ThemeError(message: String(localized: "\"font\" must be default, monospace or serif, not \"\(asked)\"."))
        }
        return CustomTheme(name: name, dark: dark, colours: colours, font: font)
    }

    /// The theme as its file, so it can be stored or shared.
    var json: [String: Any] {
        var o: [String: Any] = ["name": name, "dark": dark]
        for key in Self.keys { o[key] = colours[key] }
        if font != "default" { o["font"] = font }
        return o
    }

    var palette: Palette {
        func colour(_ key: String) -> Color { colourOf(colours[key] ?? "#000000") }
        let accentHex = colours["accent"] ?? "#1ED760"
        return Palette(
            accent: colour("accent"), background: colour("background"), surface: colour("surface"),
            raised: colour("raised"), track: colour("track"), muted: colour("muted"), text: colour("text"),
            dark: dark,
            design: font == "monospace" ? .monospaced : (font == "serif" ? .serif : .default),
            accentIsLight: hexLuminance(accentHex) > 0.4
        )
    }

    /// The themes kept on the phone, skipping any that no longer read.
    static func listFrom(_ stored: String?) -> [CustomTheme] {
        guard let stored, let array = (try? JSONSerialization.jsonObject(with: Data(stored.utf8))) as? [Any] else { return [] }
        return array.compactMap { item in
            guard let object = item as? [String: Any],
                  let data = try? JSONSerialization.data(withJSONObject: object) else { return nil }
            return try? parse(String(decoding: data, as: UTF8.self))
        }
    }

    static func store(_ themes: [CustomTheme]) -> String {
        let data = (try? JSONSerialization.data(withJSONObject: themes.map(\.json))) ?? Data("[]".utf8)
        return String(decoding: data, as: UTF8.self)
    }

    static func == (a: CustomTheme, b: CustomTheme) -> Bool {
        a.name == b.name && a.dark == b.dark && a.colours == b.colours && a.font == b.font
    }
}

/// `#RRGGBB` or `#RRGGBBAA` in capitals, or nil when `value` is neither.
private func normalizedColour(_ value: String) -> String? {
    var hex = value.trimmingCharacters(in: .whitespaces)
    if hex.hasPrefix("#") { hex.removeFirst() }
    guard hex.count == 6 || hex.count == 8, hex.allSatisfy(\.isHexDigit) else { return nil }
    return "#" + hex.uppercased()
}

private func colourOf(_ hex: String) -> Color {
    let digits = String(hex.dropFirst())
    let rgb = UInt32(digits.prefix(6), radix: 16) ?? 0
    var color = Color(hex: rgb)
    if digits.count == 8, let alpha = UInt32(digits.suffix(2), radix: 16) {
        color = color.opacity(Double(alpha) / 255)
    }
    return color
}

private func hexLuminance(_ hex: String) -> Double {
    let rgb = UInt32(String(hex.dropFirst()).prefix(6), radix: 16) ?? 0
    let r = Double((rgb >> 16) & 0xFF) / 255, g = Double((rgb >> 8) & 0xFF) / 255, b = Double(rgb & 0xFF) / 255
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

private func hexOf(_ color: Color) -> String {
    var (r, g, b, a): (CGFloat, CGFloat, CGFloat, CGFloat) = (0, 0, 0, 0)
    UIColor(color).getRed(&r, green: &g, blue: &b, alpha: &a)
    func byte(_ v: CGFloat) -> Int { Int((min(max(v, 0), 1) * 255).rounded()) }
    let rgb = String(format: "#%02X%02X%02X", byte(r), byte(g), byte(b))
    return a < 0.999 ? rgb + String(format: "%02X", byte(a)) : rgb
}

/// A palette as a theme file, so any theme can be the start of a new one.
func themeJSON(_ p: Palette, name: String) -> String {
    var o: [String: Any] = [
        "name": name, "dark": p.dark,
        "accent": hexOf(p.accent), "background": hexOf(p.background), "surface": hexOf(p.surface),
        "raised": hexOf(p.raised), "track": hexOf(p.track), "muted": hexOf(p.muted), "text": hexOf(p.text),
    ]
    if p.design == .monospaced { o["font"] = "monospace" }
    if p.design == .serif { o["font"] = "serif" }
    let data = (try? JSONSerialization.data(withJSONObject: o, options: [.prettyPrinted, .sortedKeys])) ?? Data()
    return String(decoding: data, as: UTF8.self)
}

// ----- Themes people make -----

extension AppModel {
    /// The imported theme in use, when the appearance is Custom.
    var customTheme: CustomTheme? {
        guard appearance == .custom else { return nil }
        return customThemes.first { $0.name == customThemeName }
    }

    /// The colours of the custom theme in use, for `makePalette`.
    var customPalette: Palette? { customTheme?.palette }

    /// Adds a theme from its JSON and switches to it. One with the same name
    /// replaces the old one, so editing a theme and importing it again works.
    /// Returns why it could not be read, or nil.
    func importTheme(_ text: String) -> String? {
        let theme: CustomTheme
        do {
            theme = try CustomTheme.parse(text)
        } catch let problem as ThemeError {
            return problem.message
        } catch {
            return error.localizedDescription
        }
        customThemes = customThemes.filter { $0.name != theme.name } + [theme]
        useCustomTheme(theme)
        return nil
    }

    func useCustomTheme(_ theme: CustomTheme) {
        customThemeName = theme.name
        appearance = .custom
    }

    func removeTheme(_ theme: CustomTheme) {
        customThemes.removeAll { $0.name == theme.name }
        if appearance == .custom && customTheme == nil { appearance = .system }
    }

    /// The name a copy of the theme in use starts with.
    var themeCopyName: String {
        if let customTheme { return customTheme.name }
        let name = String(localized: "My \(appearance.label)")
        return String(name.prefix(CustomTheme.maxName))
    }
}

/// The custom themes part of the Theme sheet: the imported themes, and
/// importing, pasting or copying one.
struct CustomThemesSection: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @State private var importing = false
    @State private var message: String?

    var body: some View {
        if !app.customThemes.isEmpty {
            Section("Your themes") {
                ForEach(app.customThemes) { theme in
                    Button {
                        app.useCustomTheme(theme)
                    } label: {
                        HStack {
                            Circle().fill(theme.palette.accent).frame(width: 18, height: 18)
                            Text(theme.name).foregroundStyle(p.text)
                            Spacer()
                            if app.customTheme == theme {
                                Image(systemName: "checkmark").foregroundStyle(p.accent)
                            }
                        }
                    }
                    .swipeActions {
                        Button(role: .destructive) { app.removeTheme(theme) } label: { Text("Remove") }
                    }
                    .contextMenu {
                        Button(role: .destructive) { app.removeTheme(theme) } label: { Text("Remove") }
                    }
                }
            }
        }
        Section {
            Button("Import file") { importing = true }
                .fileImporter(isPresented: $importing, allowedContentTypes: [.json, .plainText, .text]) { result in
                    read(result)
                }
                .alert("Theme", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) {
                    Button("OK", role: .cancel) { message = nil }
                } message: {
                    Text(message ?? "")
                }
            Button("Paste") {
                guard let text = UIPasteboard.general.string, !text.isEmpty else {
                    message = String(localized: "That is not a theme file (it is not JSON).")
                    return
                }
                message = app.importTheme(text) ?? String(localized: "Theme added.")
            }
            Button("Copy this theme") {
                UIPasteboard.general.string = themeJSON(p, name: app.themeCopyName)
                message = String(localized: "Copied this theme as JSON.")
            }
        } header: {
            Text("Make your own")
        } footer: {
            Text("Import a theme file, paste one you copied, or copy this theme to start from it. THEMES.md on GitHub explains the format.")
        }
    }

    private func read(_ result: Result<URL, Error>) {
        switch result {
        case .success(let url):
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            guard let data = try? Data(contentsOf: url), data.count <= CustomTheme.maxBytes * 4 else {
                message = String(localized: "Could not read that file.")
                return
            }
            message = app.importTheme(String(decoding: data, as: UTF8.self)) ?? String(localized: "Theme added.")
        case .failure:
            message = String(localized: "Could not read that file.")
        }
    }
}
