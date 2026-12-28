import Foundation
import CryptoKit

/// Téléchargement uniquement des positions Android publiées dans Firebase Realtime Database.
/// Aucune méthode d’écriture n’existe ici : le client iOS est strictement en lecture seule.
enum FirebaseResumeSync {
    struct FetchResult {
        let items: [AndroidHistory]
        let filmsReceived: Int
        let episodesReceived: Int
        let entriesRejected: Int
        let lastError: String?
        let onlineHistoryFound: Bool
    }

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

    static func candidateIDs(for account: Account, canonical: (username: String, password: String)?) -> [String] {
        let typedUsername = account.username.trimmingCharacters(in: .whitespacesAndNewlines)
        let typedPassword = account.password.trimmingCharacters(in: .whitespacesAndNewlines)
        var credentials: [(String, String)] = [(typedUsername, typedPassword)]
        if let canonical {
            credentials.append((canonical.username.trimmingCharacters(in: .whitespacesAndNewlines),
                                canonical.password.trimmingCharacters(in: .whitespacesAndNewlines)))
        }
        credentials.append((typedUsername.uppercased(), typedPassword))
        credentials.append((typedUsername.lowercased(), typedPassword))
        var seen = Set<String>()
        return credentials.map { pair in
            let candidate = Account(server: account.server, username: pair.0, password: pair.1)
            return syncID(for: candidate)
        }.filter { seen.insert($0).inserted }
    }

    static func fetch(account: Account, canonical: (username: String, password: String)?) async -> FetchResult {
        var lastError: String?
        for candidateID in candidateIDs(for: account, canonical: canonical) {
            let urlString = "\(database)/sync/\(candidateID).json"
            guard let url = URL(string: urlString) else {
                lastError = "Adresse de synchronisation invalide"
                continue
            }
            var request = URLRequest(url: url)
            request.httpMethod = "GET"
            request.timeoutInterval = 12
            do {
                let (data, response) = try await URLSession.shared.data(for: request)
                guard let http = response as? HTTPURLResponse else {
                    lastError = "Réponse serveur invalide"
                    continue
                }
                guard (200..<300).contains(http.statusCode) else {
                    lastError = "Erreur serveur (HTTP \(http.statusCode))"
                    continue
                }
                guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                    lastError = "Réponse de synchronisation illisible"
                    continue
                }
                guard let history = root["h"] as? [String: Any], !history.isEmpty else { continue }
                let clearTimestamp = Self.integer(root["hclear"]) ?? 0
                let deleted = root["hx"] as? [String: Any] ?? [:]
                var accepted: [AndroidHistory] = []
                var films = 0
                var episodes = 0
                var rejected = 0
                for value in history.values {
                    guard let item = AndroidHistory(firebase: value) else {
                        rejected += 1
                        continue
                    }
                    guard item.kind == "movie" || item.kind == "episode" else {
                        rejected += 1
                        continue
                    }
                    if item.kind == "movie" { films += 1 } else { episodes += 1 }
                    guard item.duration > 0, item.position > 0, item.updatedAt > 0 else {
                        rejected += 1
                        continue
                    }
                    if item.updatedAt <= clearTimestamp || item.updatedAt <= (Self.integer(deleted["\(item.kind)_\(item.id)"]) ?? 0) {
                        continue
                    }
                    let ratio = Double(item.position) / Double(item.duration)
                    guard ratio.isFinite, ratio > 0 else {
                        rejected += 1
                        continue
                    }
                    if item.kind == "movie" && !(ratio >= 0.02 && ratio <= 0.94) {
                        rejected += 1
                        continue
                    }
                    accepted.append(item)
                }
                return FetchResult(items: accepted, filmsReceived: films, episodesReceived: episodes,
                                   entriesRejected: rejected, lastError: nil, onlineHistoryFound: true)
            } catch {
                // Message neutre: ne pas exposer URL ni détails pouvant contenir des données privées.
                lastError = "Erreur réseau pendant la synchronisation"
            }
        }
        return FetchResult(items: [], filmsReceived: 0, episodesReceived: 0, entriesRejected: 0,
                           lastError: lastError, onlineHistoryFound: false)
    }

    private static func integer(_ value: Any?) -> Int64? {
        if let number = value as? NSNumber { return number.int64Value }
        if let string = value as? String { return Int64(string) }
        return nil
    }
}
