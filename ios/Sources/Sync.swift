import Foundation
import CryptoKit

/// Téléchargement uniquement des positions Android publiées dans Firebase Realtime Database.
/// Aucune méthode d’écriture n’existe ici : le client iOS est strictement en lecture seule.
enum FirebaseResumeSync {
    private static let database = "https://samothtv-default-rtdb.europe-west1.firebasedatabase.app"

    struct AndroidHistory {
        let kind: String
        let id: Int
        let title: String
        let subtitle: String
        let image: String?
        let seriesId: Int
        let ext: String
        let position: Int64
        let duration: Int64
        let updatedAt: Int64
        /// Série retirée de « Reprendre la lecture » sur Android.
        let hidden: Bool

        /// Parse chaque enfant indépendamment et tolère nombres stockés comme chaînes.
        init?(firebase value: Any) {
            guard let o = value as? [String: Any],
                  let kind = o["kind"] as? String,
                  let id = Self.integer(o["id"]), id > 0 else { return nil }
            self.kind = kind
            self.id = id
            self.title = Self.decodeEntities(o["title"] as? String ?? "")
            self.subtitle = Self.decodeEntities(o["subtitle"] as? String ?? "")
            self.image = o["image"] as? String
            self.seriesId = Self.integer(o["seriesId"]) ?? 0
            self.ext = o["ext"] as? String ?? ""
            self.position = Int64(Self.integer(o["position"]) ?? 0)
            self.duration = Int64(Self.integer(o["duration"]) ?? 0)
            self.updatedAt = Int64(Self.integer(o["updatedAt"]) ?? 0)
            self.hidden = (o["hidden"] as? NSNumber)?.boolValue ?? false
        }

        private static func integer(_ value: Any?) -> Int? {
            if let n = value as? NSNumber { return n.intValue }
            if let s = value as? String { return Int(s) }
            return nil
        }

        private static func decodeEntities(_ input: String) -> String {
            guard input.contains("&") else { return input }
            var result = input
            let named: [(String, String)] = [("&amp;", "&"), ("&quot;", "\""), ("&#39;", "'"), ("&#039;", "'"), ("&apos;", "'"), ("&lt;", "<"), ("&gt;", ">")]
            for (entity, character) in named { result = result.replacingOccurrences(of: entity, with: character, options: .caseInsensitive) }
            // Firebase/Xtream titles commonly use decimal or hexadecimal numeric entities.
            let pattern = "&#(x[0-9a-fA-F]+|[0-9]+);"
            guard let regex = try? NSRegularExpression(pattern: pattern) else { return result }
            let ns = result as NSString
            for match in regex.matches(in: result, range: NSRange(location: 0, length: ns.length)).reversed() {
                let token = ns.substring(with: match.range(at: 1))
                let scalar: UInt32?
                if token.lowercased().hasPrefix("x") { scalar = UInt32(token.dropFirst(), radix: 16) }
                else { scalar = UInt32(token, radix: 10) }
                if let scalar, let unicode = UnicodeScalar(scalar) {
                    result = (result as NSString).replacingCharacters(in: match.range, with: String(unicode))
                }
            }
            return result
        }
    }

    /// Identique à SyncManager.attach() pour les comptes Xtream Android.
    static func syncID(for account: Account) -> String {
        // Android: sha256("samoth|xtream|" + username.trim() + "|" + password.trim()).
        let input = "samoth|xtream|\(account.username.trimmingCharacters(in: .whitespacesAndNewlines))|\(account.password.trimmingCharacters(in: .whitespacesAndNewlines))"
        return SHA256.hash(data: Data(input.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    struct RemoteHistory {
        var items: [AndroidHistory] = []
        /// Suppressions faites sur Android (clé « movie_12 », « series_34 » ou « all ») et leur date en millisecondes.
        var removals: [String: Int64] = [:]
    }

    static func fetch(account: Account) async -> RemoteHistory {
        let urlString = "\(database)/sync/\(syncID(for: account)).json"
        guard let url = URL(string: urlString) else { return RemoteHistory() }
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.timeoutInterval = 12
        do {
            let (data, response) = try await URLSession.shared.data(for: request)
            guard (response as? HTTPURLResponse).map({ (200..<300).contains($0.statusCode) }) == true,
                  let root = try JSONSerialization.jsonObject(with: data) as? [String: Any] else { return RemoteHistory() }
            var result = RemoteHistory()
            for (key, value) in root["hx"] as? [String: Any] ?? [:] {
                if let date = value as? NSNumber { result.removals[key] = date.int64Value }
            }
            if let date = root["hclear"] as? NSNumber { result.removals["all"] = date.int64Value }
            let entries = (root["h"] as? [String: Any] ?? [:]).values.compactMap { AndroidHistory(firebase: $0) }
            for item in entries where item.hidden {
                let key = item.seriesId > 0 ? "series_\(item.seriesId)" : "\(item.kind)_\(item.id)"
                result.removals[key] = max(result.removals[key] ?? 0, item.updatedAt)
            }
            result.items = entries.filter { item in
                (item.kind == "movie" || item.kind == "episode")
                    && item.duration > 0 && item.position > 0
                    && Double(item.position) / Double(item.duration) < 0.95
                    && item.updatedAt > 0
            }
            return result
        } catch {
            // Synchronisation facultative : aucun message, journal, ni plantage hors ligne.
            return RemoteHistory()
        }
    }
}
