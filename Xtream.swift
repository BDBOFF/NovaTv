import Foundation

struct Account: Codable, Equatable {
    var server: String
    var username: String
    var password: String
}

struct Category: Identifiable, Hashable {
    let id: String
    let name: String
}

enum MediaKind { case live, movie, series }

struct MediaEntry: Identifiable {
    let id: Int
    let kind: MediaKind
    let title: String
    let image: URL?
    let categoryId: String?
    let ext: String
    let plot: String?
    let added: Int
}

struct Episode: Identifiable {
    let id: Int
    let season: Int
    let number: Int
    let title: String
    let ext: String
}

struct XtreamError: LocalizedError {
    let message: String
    var errorDescription: String? { message }
}

typealias JSONObject = [String: Any]

/// Les serveurs Xtream renvoient tantôt du texte, tantôt des nombres.
extension Dictionary where Key == String, Value == Any {
    func str(_ key: String) -> String? {
        let raw: String
        if let s = self[key] as? String { raw = s }
        else if let n = self[key] as? NSNumber { raw = n.stringValue }
        else { return nil }
        let t = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        return t.isEmpty || t == "null" ? nil : t
    }

    func int(_ key: String) -> Int? {
        guard let s = str(key), let d = Double(s) else { return nil }
        return Int(exactly: d.rounded(.towardZero))
    }
}

enum Titles {
    static func clean(_ raw: String) -> String {
        var s = raw
        let patterns = [
            "^\\s*(\\|?\\s*[A-Z0-9]{2,4}\\s*\\|\\s*|\\[[^\\]]{1,12}\\]\\s*|[A-Z]{2,3}\\s*[:\\-–]\\s+)+",
            "[\\(\\[]\\s*(19|20)\\d{2}\\s*[\\)\\]]"
        ]
        for p in patterns {
            s = s.replacingOccurrences(of: p, with: "", options: .regularExpression)
        }
        s = s.trimmingCharacters(in: CharacterSet(charactersIn: " -|–:"))
        return s.isEmpty ? raw : s
    }
}

final class XtreamClient {
    static let userAgent = "SamothTV/1.0 (Linux; Android TV)"
    let account: Account
    let base: String
    private let session: URLSession

    init(account: Account) {
        self.account = account
        base = Self.normalize(account.server)
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 60
        config.httpAdditionalHeaders = ["User-Agent": Self.userAgent]
        session = URLSession(configuration: config)
    }

    static func normalize(_ input: String) -> String {
        var s = input.trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = s.lowercased()
        if !lower.hasPrefix("http://") && !lower.hasPrefix("https://") { s = "http://" + s }
        for part in ["/player_api.php", "/get.php", "/xmltv.php"] {
            if let r = s.range(of: part) { s = String(s[..<r.lowerBound]) }
        }
        while s.hasSuffix("/") { s.removeLast() }
        return s
    }

    private func enc(_ s: String) -> String {
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-._~")
        return s.addingPercentEncoding(withAllowedCharacters: allowed) ?? s
    }

    private func fetch(_ action: String? = nil, extra: String = "") async throws -> Any {
        var s = "\(base)/player_api.php?username=\(enc(account.username))&password=\(enc(account.password))"
        if let action { s += "&action=\(action)" }
        s += extra
        guard let url = URL(string: s) else { throw XtreamError(message: "Adresse du serveur incorrecte") }
        let (data, response) = try await session.data(from: url)
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(code) else { throw XtreamError(message: "Erreur serveur (HTTP \(code))") }
        do {
            return try JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed])
        } catch {
            throw XtreamError(message: "Le serveur ne répond pas comme un serveur Xtream Codes")
        }
    }

    private func items(_ any: Any?) -> [JSONObject] {
        if let a = any as? [Any] { return a.compactMap { $0 as? JSONObject } }
        if let o = any as? JSONObject { return o.values.compactMap { $0 as? JSONObject } }
        return []
    }

    /// Credentials normalisées éventuellement renvoyées par user_info (certains serveurs les omettent).
    func canonicalCredentials() async -> (username: String, password: String)? {
        guard let root = try? await fetch() as? JSONObject,
              let user = root["user_info"] as? JSONObject,
              let username = user.str("username"),
              let password = user.str("password") else { return nil }
        return (username, password)
    }

    func login() async throws {
        guard let root = try await fetch() as? JSONObject,
              let user = root["user_info"] as? JSONObject else {
            throw XtreamError(message: "Identifiants refusés par le serveur")
        }
        if user.int("auth") == 0 { throw XtreamError(message: "Nom d'utilisateur ou mot de passe incorrect") }
        switch user.str("status")?.lowercased() {
        case "expired": throw XtreamError(message: "Votre abonnement a expiré")
        case "banned": throw XtreamError(message: "Ce compte a été suspendu")
        case "disabled": throw XtreamError(message: "Ce compte est désactivé")
        default: break
        }
    }

    func categories(_ kind: MediaKind) async throws -> [Category] {
        let action: String
        switch kind {
        case .live: action = "get_live_categories"
        case .movie: action = "get_vod_categories"
        case .series: action = "get_series_categories"
        }
        return items(try await fetch(action)).compactMap { o in
            guard let id = o.str("category_id") else { return nil }
            return Category(id: id, name: o.str("category_name") ?? "Sans nom")
        }
    }

    func entries(_ kind: MediaKind) async throws -> [MediaEntry] {
        let action: String
        switch kind {
        case .live: action = "get_live_streams"
        case .movie: action = "get_vod_streams"
        case .series: action = "get_series"
        }
        let idKey = kind == .series ? "series_id" : "stream_id"
        let imageKey = kind == .series ? "cover" : "stream_icon"
        let dateKey = kind == .series ? "last_modified" : "added"
        var seen = Set<Int>()
        return items(try await fetch(action)).compactMap { o in
            guard let id = o.int(idKey), let name = o.str("name"), seen.insert(id).inserted else { return nil }
            return MediaEntry(
                id: id, kind: kind, title: Titles.clean(name),
                image: o.str(imageKey).flatMap { $0.hasPrefix("http") ? URL(string: $0) : nil },
                categoryId: o.str("category_id"), ext: o.str("container_extension") ?? "mp4",
                plot: o.str("plot"), added: o.int(dateKey) ?? 0
            )
        }
    }

    func plot(movie id: Int) async throws -> String? {
        let root = try await fetch("get_vod_info", extra: "&vod_id=\(id)") as? JSONObject
        let info = root?["info"] as? JSONObject
        return info?.str("plot") ?? info?.str("description")
    }

    func episodes(series id: Int) async throws -> [Episode] {
        let root = try await fetch("get_series_info", extra: "&series_id=\(id)") as? JSONObject
        var groups: [(Int?, Any)] = []
        if let o = root?["episodes"] as? JSONObject { groups = o.map { (Int($0.key), $0.value) } }
        else if let a = root?["episodes"] as? [Any] { groups = a.map { (nil, $0) } }
        var result: [Episode] = []
        for (key, group) in groups {
            for o in items(group) {
                guard let episodeId = o.int("id") else { continue }
                let number = o.int("episode_num") ?? 0
                result.append(Episode(
                    id: episodeId, season: o.int("season") ?? key ?? 1, number: number,
                    title: o.str("title").map(Titles.clean) ?? "Épisode \(number)",
                    ext: o.str("container_extension") ?? "mp4"
                ))
            }
        }
        return result.sorted { ($0.season, $0.number) < ($1.season, $1.number) }
    }

    private func streamURL(_ folder: String, _ file: String) -> URL? {
        URL(string: "\(base)/\(folder)/\(enc(account.username))/\(enc(account.password))/\(file)")
    }

    func liveURL(_ id: Int) -> URL? { streamURL("live", "\(id).ts") }
    func movieURL(_ id: Int, ext: String) -> URL? { streamURL("movie", "\(id).\(ext)") }
    func episodeURL(_ e: Episode) -> URL? { streamURL("series", "\(e.id).\(e.ext)") }
}
