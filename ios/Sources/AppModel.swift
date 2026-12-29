import Foundation
import Combine
import Security
import CryptoKit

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

struct PlaybackRecord: Codable, Identifiable {
    var id: String { "\(accountKey)|\(kind)|\(mediaId)" }
    let accountKey: String
    let kind: String // movie ou episode
    let mediaId: Int
    let seriesId: Int
    let title: String
    let subtitle: String
    let imageURL: String?
    let ext: String
    var position: Double
    var duration: Double
    var updatedAt: Date
}

struct PlayRequest: Identifiable {
    let id = UUID()
    let title: String
    let url: URL
    let isLive: Bool
    var kind: String = ""
    var mediaId: Int = 0
    var seriesId: Int = 0
    var subtitle: String = ""
    var imageURL: String? = nil
    var ext: String = ""
    var startPosition: Double = 0
}

@MainActor
final class AppModel: ObservableObject {
    @Published var client: XtreamClient?
    @Published var libraries: [MediaKind: Library] = [:]
    @Published var errors: [MediaKind: String] = [:]
    @Published var connecting = false
    @Published var loginError: String?
    @Published var playing: PlayRequest?
    @Published var resumeChoice: (request: PlayRequest, record: PlaybackRecord)?
    @Published private(set) var playbackRecords: [PlaybackRecord] = []
    private let historyKey = "localPlaybackHistory.v1"
    /// Titres retirés de « Reprendre la lecture » : masqués tant qu'ils n'ont pas été relancés après cette date.
    @Published private var removals: [String: Date] = [:]
    private let removalsKey = "resumeRemovals.v1"
    private var loading = Set<MediaKind>()

    init() {
        playbackRecords = (try? JSONDecoder().decode([PlaybackRecord].self, from: UserDefaults.standard.data(forKey: historyKey) ?? Data())) ?? []
        removals = (try? JSONDecoder().decode([String: Date].self, from: UserDefaults.standard.data(forKey: removalsKey) ?? Data())) ?? [:]
        if let account = AccountStore.load() { client = XtreamClient(account: account) }
    }

    private var accountKey: String {
        guard let account = client?.account else { return "" }
        let normalized = XtreamClient.normalize(account.server).lowercased() + "|" + account.username.lowercased()
        return SHA256.hash(data: Data(normalized.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    func history(for kind: String? = nil) -> [PlaybackRecord] {
        playbackRecords.filter { $0.accountKey == accountKey && (kind == nil || $0.kind == kind!) && $0.duration > 0 && $0.position / $0.duration < 0.95 && !isRemoved($0) }
            .sorted { $0.updatedAt > $1.updatedAt }
    }

    private func isRemoved(_ record: PlaybackRecord) -> Bool {
        var keys = ["all", "\(record.kind)_\(record.mediaId)"]
        if record.kind == "episode" && record.seriesId > 0 { keys.append("series_\(record.seriesId)") }
        return keys.contains { key in
            guard let date = removals["\(record.accountKey)|\(key)"] else { return false }
            return record.updatedAt <= date
        }
    }

    private func saveRemovals() {
        if let data = try? JSONEncoder().encode(removals) { UserDefaults.standard.set(data, forKey: removalsKey) }
    }

    /// Appui long > « Supprimer des reprises ». Pour une série, tous ses épisodes en cours quittent la rangée.
    /// Le titre revient dès qu'il est relancé. Reste sur cet iPhone : la synchro iOS est en lecture seule.
    func removeFromResume(_ record: PlaybackRecord) {
        let isSeries = record.kind == "episode" && record.seriesId > 0
        let key = isSeries ? "series_\(record.seriesId)" : "\(record.kind)_\(record.mediaId)"
        removals["\(record.accountKey)|\(key)"] = max(Date(), record.updatedAt)
        saveRemovals()
    }

    func record(for request: PlayRequest) -> PlaybackRecord? {
        guard !request.isLive else { return nil }
        return playbackRecords.first { $0.accountKey == accountKey && $0.kind == request.kind && $0.mediaId == request.mediaId && !($0.kind == "movie" && isRemoved($0)) }
    }

    private func store(_ record: PlaybackRecord) {
        playbackRecords = ([record] + playbackRecords.filter { $0.id != record.id }).prefix(300).map { $0 }
        if let data = try? JSONEncoder().encode(playbackRecords) { UserDefaults.standard.set(data, forKey: historyKey) }
    }

    func saveProgress(_ request: PlayRequest, position: Double, duration: Double) {
        guard !request.isLive, duration > 0, !request.kind.isEmpty else { return }
        // Ignore transient VLC startup/teardown zeros before deciding completion;
        // otherwise an early 0 can erase the last valid resume point.
        guard position >= 5 else { return }
        let progress = position / duration
        if progress >= 0.95 {
            clearProgress(for: request)
            return
        }
        store(PlaybackRecord(accountKey: accountKey, kind: request.kind, mediaId: request.mediaId,
            seriesId: request.seriesId, title: request.title, subtitle: request.subtitle,
            imageURL: request.imageURL, ext: request.ext, position: position, duration: duration, updatedAt: Date()))
    }

    private func clearProgress(for request: PlayRequest) {
        let key = accountKey
        let recordID = "\(key)|\(request.kind)|\(request.mediaId)"
        playbackRecords.removeAll { $0.id == recordID }
        if let data = try? JSONEncoder().encode(playbackRecords) {
            UserDefaults.standard.set(data, forKey: historyKey)
        }
    }

    func play(_ request: PlayRequest, askToResume: Bool = true) {
        if askToResume, let record = record(for: request), record.duration > 0, record.position / record.duration < 0.95 {
            resumeChoice = (request, record)
        } else { playing = request }
    }

    func answerResume(_ resume: Bool) {
        guard let choice = resumeChoice else { return }
        resumeChoice = nil
        var request = choice.request
        request.startPosition = resume ? choice.record.position : 0
        playing = request
    }

    func resume(_ record: PlaybackRecord) {
        Task { await resumeResolved(record) }
    }

    private func resumeResolved(_ record: PlaybackRecord) async {
        guard let client else { return }
        let url: URL?
        var resolvedTitle = record.title
        var resolvedSubtitle = record.subtitle
        var resolvedImage = record.imageURL
        var resolvedExt = record.ext
        if record.kind == "movie" {
            await load(.movie)
            guard self.client === client,
                  let movie = libraries[.movie]?.entries.first(where: { $0.id == record.mediaId }) else { return }
            resolvedTitle = movie.title
            resolvedImage = movie.image?.absoluteString ?? resolvedImage
            if resolvedExt.isEmpty { resolvedExt = movie.ext }
            url = client.movieURL(record.mediaId, ext: resolvedExt)
        } else if record.kind == "episode" {
            await load(.series)
            // Don't require the series to be present in a loaded/filtered catalog: a
            // synced history item is independently resolvable through Xtream series_info.
            guard self.client === client, record.seriesId > 0,
                  let episodeList = try? await client.episodes(series: record.seriesId),
                  let episode = episodeList.first(where: { $0.id == record.mediaId }) else { return }
            if let series = libraries[.series]?.entries.first(where: { $0.id == record.seriesId }) {
                resolvedTitle = series.title
                resolvedImage = series.image?.absoluteString ?? resolvedImage
            }
            resolvedSubtitle = "S\(episode.season) E\(episode.number) · \(episode.title)"
            resolvedExt = episode.ext
            url = client.episodeURL(episode)
        } else { return }
        guard let url else { return }
        let request = PlayRequest(title: resolvedTitle, url: url, isLive: false, kind: record.kind,
            mediaId: record.mediaId, seriesId: record.seriesId, subtitle: resolvedSubtitle, imageURL: resolvedImage, ext: resolvedExt)
        play(request)
    }

    /// Fusion locale par date : une position Android plus ancienne ne remplace jamais l’iPhone.
    func syncRemoteHistory() async {
        guard let client else { return }
        let account = client.account
        let syncID = FirebaseResumeSync.syncID(for: account)
        let remote = await FirebaseResumeSync.fetch(account: account)
        guard self.client === client, FirebaseResumeSync.syncID(for: client.account) == syncID else { return }
        var newest = Dictionary(playbackRecords.filter { $0.accountKey == accountKey }.map { ($0.id, $0) }, uniquingKeysWith: { first, second in
            first.updatedAt >= second.updatedAt ? first : second
        })
        for (key, date) in remote.removals {
            let fullKey = "\(accountKey)|\(key)"
            let removedAt = Date(timeIntervalSince1970: Double(date) / 1000.0)
            if removedAt > removals[fullKey] ?? .distantPast { removals[fullKey] = removedAt }
        }
        saveRemovals()
        for item in remote.items {
            let record = PlaybackRecord(
                accountKey: accountKey, kind: item.kind, mediaId: item.id, seriesId: item.seriesId ?? 0,
                title: item.title, subtitle: item.subtitle ?? "", imageURL: item.image,
                ext: item.ext ?? "", position: Double(item.position) / 1000.0,
                duration: Double(item.duration) / 1000.0,
                updatedAt: Date(timeIntervalSince1970: Double(item.updatedAt) / 1000.0)
            )
            if let local = newest[record.id], local.updatedAt >= record.updatedAt { continue }
            newest[record.id] = record
        }
        let otherAccounts = playbackRecords.filter { $0.accountKey != accountKey }
        playbackRecords = (otherAccounts + newest.values).sorted { $0.updatedAt > $1.updatedAt }.prefix(300).map { $0 }
        if let data = try? JSONEncoder().encode(playbackRecords) { UserDefaults.standard.set(data, forKey: historyKey) }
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
            await syncRemoteHistory()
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

    func play(_ title: String, _ url: URL?, live: Bool = false, kind: String = "", mediaId: Int = 0,
              seriesId: Int = 0, subtitle: String = "", imageURL: String? = nil, ext: String = "") {
        guard let url else { return }
        play(PlayRequest(title: title, url: url, isLive: live, kind: kind, mediaId: mediaId,
                         seriesId: seriesId, subtitle: subtitle, imageURL: imageURL, ext: ext))
    }
}
