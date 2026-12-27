import Combine
import Foundation
import Security

/// Les identifiants sont gardés dans le trousseau sécurisé de l'iPhone.
enum AccountStore {
    private static let query: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "SamothTV",
        kSecAttrAccount as String: "compte"
    ]

    static func load() -> Account? {
        var q = query
        q[kSecReturnData as String] = true
        var out: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let data = out as? Data else { return nil }
        return try? JSONDecoder().decode(Account.self, from: data)
    }

    static func save(_ account: Account) {
        clear()
        guard let data = try? JSONEncoder().encode(account) else { return }
        var q = query
        q[kSecValueData as String] = data
        SecItemAdd(q as CFDictionary, nil)
    }

    static func clear() { SecItemDelete(query as CFDictionary) }
}

struct Library {
    var categories: [Category] = []
    var entries: [MediaEntry] = []
}

struct PlayRequest: Identifiable {
    let id = UUID()
    let title: String
    let url: URL
    let isLive: Bool
}

@MainActor
final class AppModel: ObservableObject {
    @Published var client: XtreamClient?
    @Published var libraries: [MediaKind: Library] = [:]
    @Published var errors: [MediaKind: String] = [:]
    @Published var connecting = false
    @Published var loginError: String?
    @Published var playing: PlayRequest?
    private var loading = Set<MediaKind>()

    init() {
        if let account = AccountStore.load() { client = XtreamClient(account: account) }
    }

    func connect(_ account: Account) async {
        connecting = true
        loginError = nil
        defer { connecting = false }
        let candidate = XtreamClient(account: account)
        do {
            try await candidate.login()
            AccountStore.save(account)
            client = candidate
        } catch {
            loginError = error.localizedDescription
        }
    }

    func logout() {
        AccountStore.clear()
        client = nil
        libraries = [:]
        errors = [:]
    }

    func load(_ kind: MediaKind, force: Bool = false) async {
        guard let client, !loading.contains(kind), force || libraries[kind] == nil else { return }
        loading.insert(kind)
        errors[kind] = nil
        defer { loading.remove(kind) }
        do {
            let categories = try await client.categories(kind)
            let entries = try await client.entries(kind)
            let library = await Task.detached { Self.filter(categories, entries, kind) }.value
            guard self.client === client else { return }
            libraries[kind] = library
        } catch {
            if self.client === client { errors[kind] = error.localizedDescription }
        }
    }

    /// Catégories adultes masquées, comme sur Android.
    nonisolated private static func filter(_ categories: [Category], _ entries: [MediaEntry], _ kind: MediaKind) -> Library {
        let words = ["adult", "xxx", "+18", "18+", "porn"]
        let hidden = Set(categories.filter { c in
            let name = c.name.lowercased()
            return words.contains { name.contains($0) }
        }.map(\.id))
        var visible = entries.filter { !hidden.contains($0.categoryId ?? "") }
        if kind != .live { visible.sort { $0.added > $1.added } }
        return Library(categories: categories.filter { !hidden.contains($0.id) }, entries: visible)
    }

    func play(_ title: String, _ url: URL?, live: Bool = false) {
        guard let url else { return }
        playing = PlayRequest(title: title, url: url, isLive: live)
    }
}
