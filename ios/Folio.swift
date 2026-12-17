import UIKit
import PDFKit
import CryptoKit
import UniformTypeIdentifiers
import FolioShared

private struct Document: Codable {
    let identifier: String
    let title: String
    let pages: [String]
}

// Store only extracted text and local preferences. Never retain an external file grant.
private final class LocalStore: NSObject, ReaderStore, UIDocumentPickerDelegate {
    private let directory: URL
    private let lock = NSLock()
    private var preferences: [String: String]
    weak var reader: AppleReader?
    weak var host: UIViewController?

    init(directory: URL) throws {
        self.directory = directory
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let url = directory.appendingPathComponent("preferences.json")
        if FileManager.default.fileExists(atPath: url.path) {
            preferences = try JSONDecoder().decode([String: String].self, from: Data(contentsOf: url))
        } else { preferences = [:] }
        super.init()
    }

    func value(key: String) -> String? {
        lock.lock()
        defer { lock.unlock() }
        return preferences[key]
    }

    private func update(_ change: (inout [String: String]) -> Void) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        var next = preferences
        change(&next)
        do {
            try JSONEncoder().encode(next).write(to: directory.appendingPathComponent("preferences.json"),
                                                options: [.atomic, .completeFileProtection])
            preferences = next
            return true
        } catch { return false }
    }

    func persist(entries: [String: String]) -> Bool {
        update { $0.merge(entries) { _, new in new } }
    }
    func clearOffsets() -> Bool { update { $0 = $0.filter { !$0.key.hasPrefix("offset-") } } }
    func discard(identifier: String) -> Bool {
        guard identifier.range(of: "^doc-[0-9a-f]{64}$", options: .regularExpression) != nil else { return false }
        do {
            try FileManager.default.removeItem(at: directory.appendingPathComponent(identifier + ".json"))
            return true
        } catch { return false }
    }

    func choosePdf() {
        DispatchQueue.main.async {
            let picker = UIDocumentPickerViewController(forOpeningContentTypes: [.pdf], asCopy: false)
            picker.delegate = self
            self.host?.present(picker, animated: true)
        }
    }

    private func alert(_ message: String) {
        let sheet = UIAlertController(title: "Folio", message: message, preferredStyle: .alert)
        sheet.addAction(UIAlertAction(title: "OK", style: .default))
        host?.present(sheet, animated: true)
    }

    func restore() {
        guard let files = try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil)
        else { alert("Couldn’t read the local library."); return }
        var failed = 0
        for file in files where file.lastPathComponent.hasPrefix("doc-") {
            guard let document = try? JSONDecoder().decode(Document.self, from: Data(contentsOf: file)),
                  file.lastPathComponent == document.identifier + ".json",
                  reader?.register(identifier: document.identifier, title: document.title, pages: document.pages) == true
            else { failed += 1; continue }
        }
        if failed > 0 { alert("Some saved documents couldn’t be opened. The files were retained.") }
    }

    private static func extract(_ url: URL) throws -> Document {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let invalid = CocoaError(.fileReadCorruptFile)
        guard let size = try url.resourceValues(forKeys: [.fileSizeKey]).fileSize,
              size <= 32_000_000 else { throw invalid }
        let data = try Data(contentsOf: url, options: .mappedIfSafe)
        guard data.count <= 32_000_000, let pdf = PDFDocument(data: data), !pdf.isLocked,
              pdf.allowsCopying, (1...500).contains(pdf.pageCount) else { throw invalid }
        var pages: [String] = []
        var total = 0
        for i in 0..<pdf.pageCount {
            let text = autoreleasepool { pdf.page(at: i)?.string ?? "" }
            total += text.utf16.count
            guard total <= 2_000_000, text.utf16.count <= 65536 else { throw invalid }
            pages.append(text)
        }
        guard pages.contains(where: { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty })
        else { throw invalid }
        let digest = SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
        return Document(identifier: "doc-" + digest, title: url.deletingPathExtension().lastPathComponent, pages: pages)
    }

    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        guard let url = urls.first else { return }
        DispatchQueue.global(qos: .userInitiated).async {
            do {
                let document = try Self.extract(url)
                let path = self.directory.appendingPathComponent(document.identifier + ".json")
                try JSONEncoder().encode(document).write(to: path, options: [.atomic, .completeFileProtection])
                DispatchQueue.main.async {
                    if self.reader?.register(identifier: document.identifier, title: document.title, pages: document.pages) != true {
                        self.alert("Couldn’t open the extracted text.")
                    }
                }
            } catch {
                DispatchQueue.main.async {
                    self.alert("Choose a readable PDF with selectable text and copying allowed, up to 32 MB and 500 pages.")
                }
            }
        }
    }
}

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    private var reader: AppleReader?
    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        let window = UIWindow(frame: UIScreen.main.bounds)
        self.window = window
        do {
            let directory = try FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                                        appropriateFor: nil, create: true)
            let store = try LocalStore(directory: directory.appendingPathComponent("Folio"))
            let reader = AppleReader(store: store)
            self.reader = reader
            store.reader = reader
            let host = reader.controller()
            store.host = host
            window.rootViewController = host
            window.makeKeyAndVisible()
            store.restore()
        } catch {
            let host = UIViewController()
            window.rootViewController = host
            window.makeKeyAndVisible()
            let alert = UIAlertController(title: "Library unavailable", message: "Unlock your device and reopen Folio. Your files have been retained.", preferredStyle: .alert)
            host.present(alert, animated: false)
        }
        return true
    }
}
