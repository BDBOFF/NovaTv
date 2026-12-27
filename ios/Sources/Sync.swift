import Foundation
import CryptoKit

/// Téléchargement uniquement des positions Android publiées dans Firebase Realtime Database.
/// Aucune méthode d’écriture n’existe ici : le client iOS est strictement en lecture seule.
enum FirebaseResumeSync {
    private static let database = "https://samothtv-default-rtdb.europe-west1.firebasedatabase.app"

    struct AndroidHistory: Decodable {
        let kind: String
        let id: Int
        let title: String
        let subtitle: String?
        let image: String?
        let seriesId: Int?
        let ext: String?
        let position: Int64
        let duration: Int64
        let updatedAt: Int64
    }

    /// Identique à SyncManager.attach() pour les comptes Xtream Android.
    static func syncID(for account: Account) -> String {
        // Android: sha256("samoth|xtream|" + username.trim() + "|" + password.trim()).
        let input = "samoth|xtream|\(account.username.trimmingCharacters(in: .whitespacesAndNewlines))|\(account.password.trimmingCharacters(in: .whitespacesAndNewlines))"
        return SHA256.hash(data: Data(input.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    static func fetch(account: Account) async -> [AndroidHistory] {
        let urlString = "\(database)/sync/\(syncID(for: account)).json"
        guard let url = URL(string: urlString) else { return [] }
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.timeoutInterval = 12
        do {
            let (data, response) = try await URLSession.shared.data(for: request)
            guard (response as? HTTPURLResponse).map({ (200..<300).contains($0.statusCode) }) == true,
                  let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let history = root["h"] as? [String: Any] else { return [] }
            return history.values.compactMap { value in
                guard let object = value as? [String: Any],
                      let objectData = try? JSONSerialization.data(withJSONObject: object),
                      let item = try? JSONDecoder().decode(AndroidHistory.self, from: objectData),
                      (item.kind == "movie" || item.kind == "episode"),
                      item.id > 0, item.duration > 0, item.position > 0,
                      Double(item.position) / Double(item.duration) < 0.95,
                      item.updatedAt > 0 else { return nil }
                return item
            }
        } catch {
            // Synchronisation facultative : aucun message, journal, ni plantage hors ligne.
            return []
        }
    }
}
