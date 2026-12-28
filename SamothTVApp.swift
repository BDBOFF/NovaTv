import SwiftUI

enum Nova {
    static let bg = Color(red: 7 / 255, green: 7 / 255, blue: 10 / 255)
    static let surface = Color(red: 20 / 255, green: 20 / 255, blue: 27 / 255)
    static let accent = Color(red: 209 / 255, green: 10 / 255, blue: 32 / 255)
    static let muted = Color(red: 163 / 255, green: 163 / 255, blue: 178 / 255)
}

@main
struct SamothTVApp: App {
    @StateObject private var model = AppModel()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            Group {
                if model.client == nil { LoginView() } else { MainView() }
            }
            .tint(Nova.accent)
            .preferredColorScheme(.dark)
            // Le lecteur a besoin d'AppModel pour enregistrer la position : sans lui, l'appli plante.
            .fullScreenCover(item: $model.playing) { PlayerView(request: $0).environmentObject(model) }
            .alert("Reprendre la lecture ?", isPresented: Binding(get: { model.resumeChoice != nil }, set: { if !$0 { model.resumeChoice = nil } })) {
                // Choix gardé ici : la fermeture de l'alerte peut vider resumeChoice avant l'action du bouton.
                let choice = model.resumeChoice
                Button("Recommencer") { start(choice?.request, at: 0) }
                Button("Reprendre") { start(choice?.request, at: choice?.record.position ?? 0) }
            } message: {
                if let choice = model.resumeChoice {
                    Text("\(choice.request.title) · \(clockText(choice.record.position)) lus")
                }
            }
            .environmentObject(model)
            .onChange(of: scenePhase) { phase in
                if phase == .active { Task { await model.syncRemoteHistory() } }
            }
            .task { await model.syncRemoteHistory() }
        }
    }

    @MainActor
    private func start(_ request: PlayRequest?, at position: Double) {
        guard var request else { return }
        model.resumeChoice = nil
        request.startPosition = position
        model.playing = request
    }
}

struct LoginView: View {
    @EnvironmentObject var model: AppModel
    @State private var server = ""
    @State private var username = ""
    @State private var password = ""

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                Text("S-TV").font(.system(size: 54, weight: .black)).foregroundColor(Nova.accent)
                Text("SamothTV").font(.title2.bold())
                field { TextField("Serveur (http://…)", text: $server).keyboardType(.URL) }
                field { TextField("Nom d'utilisateur", text: $username) }
                field { SecureField("Mot de passe", text: $password) }
                if let error = model.loginError {
                    Text(error).font(.footnote).foregroundColor(.orange)
                }
                Button {
                    let account = Account(
                        server: server,
                        username: username.trimmingCharacters(in: .whitespaces),
                        password: password.trimmingCharacters(in: .whitespaces)
                    )
                    Task { await model.connect(account) }
                } label: {
                    Group {
                        if model.connecting { ProgressView() } else { Text("Se connecter").bold() }
                    }
                    .frame(maxWidth: .infinity).padding(.vertical, 8)
                }
                .buttonStyle(.borderedProminent)
                .disabled(model.connecting || server.isEmpty || username.isEmpty || password.isEmpty)
            }
            .padding(24).padding(.top, 50)
        }
        .background(Nova.bg.ignoresSafeArea())
    }

    private func field<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        content()
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .padding(14)
            .background(Nova.surface)
            .clipShape(RoundedRectangle(cornerRadius: 10))
    }
}

struct MainView: View {
    var body: some View {
        TabView {
            HomeView().tabItem { Label("Accueil", systemImage: "house.fill") }
            CatalogView(kind: .live, title: "TV Direct").tabItem { Label("TV Direct", systemImage: "tv") }
            CatalogView(kind: .movie, title: "Films").tabItem { Label("Films", systemImage: "film") }
            CatalogView(kind: .series, title: "Séries").tabItem { Label("Séries", systemImage: "rectangle.stack") }
        }
    }
}

struct HomeView: View {
    @EnvironmentObject var model: AppModel
    @State private var showingSyncDiagnostics = false

    private var syncStatus: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("Synchronisation de la reprise")
                .font(.caption.weight(.semibold)).foregroundColor(Nova.muted)
            Text("Dernière vérification : \(model.lastHistorySync.map { $0.formatted(date: .abbreviated, time: .shortened) } ?? "Jamais")")
            Text("Films reçus : \(model.filmsReceived) · Épisodes reçus : \(model.episodesReceived) · Entrées rejetées : \(model.historyEntriesRejected)")
            if let error = model.historySyncError {
                Text("Dernière erreur : \(error)").foregroundColor(.orange)
            }
        }
        .font(.caption2).foregroundColor(Nova.muted)
        .padding(10).frame(maxWidth: .infinity, alignment: .leading)
        .background(Nova.surface).clipShape(RoundedRectangle(cornerRadius: 10))
    }

    private var recentMovies: [MediaEntry] {
        Array((model.libraries[.movie]?.entries ?? []).sorted { $0.added > $1.added }.prefix(12))
    }

    private var recentSeries: [MediaEntry] {
        Array((model.libraries[.series]?.entries ?? []).sorted { $0.added > $1.added }.prefix(12))
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 28) {
                    HStack(spacing: 12) {
                        Text("S-TV")
                            .font(.system(size: 32, weight: .black, design: .rounded))
                            .foregroundColor(Nova.accent)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("SAMOTH TV").font(.title2.weight(.black))
                            Text("Votre divertissement, tout simplement")
                                .font(.caption).foregroundColor(Nova.muted)
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(18)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(LinearGradient(colors: [Nova.accent.opacity(0.24), Nova.surface], startPoint: .leading, endPoint: .trailing))
                    .clipShape(RoundedRectangle(cornerRadius: 16))

                    syncStatus
                    if !model.history().isEmpty {
                        VStack(alignment: .leading, spacing: 12) {
                            Text("Reprendre la lecture").font(.headline)
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(alignment: .top, spacing: 12) {
                                    ForEach(model.history()) { record in
                                        Button { model.resume(record) } label: {
                                            VStack(alignment: .leading, spacing: 6) {
                                                ZStack(alignment: .bottomLeading) {
                                                    AsyncImage(url: record.imageURL.flatMap(URL.init(string:))) { $0.resizable().scaledToFill() } placeholder: { Nova.surface }
                                                        .frame(width: 116, height: 174).clipped()
                                                    ProgressView(value: record.position, total: max(1, record.duration)).tint(Nova.accent).padding(6).background(.black.opacity(0.7))
                                                }
                                                Text(record.kind == "episode" ? "\(record.title) · \(record.subtitle)" : record.title)
                                                    .font(.caption).lineLimit(2).frame(width: 116, alignment: .leading)
                                            }.foregroundColor(.white)
                                        }.buttonStyle(.plain)
                                    }
                                }
                            }
                        }
                    }
                    recentRow(title: "Films récemment ajoutés", kind: .movie, entries: recentMovies)
                    recentRow(title: "Séries récemment mises à jour", kind: .series, entries: recentSeries)
                }
                .padding(16)
            }
            .background(Nova.bg.ignoresSafeArea())
            .navigationTitle("Accueil")
            .toolbar {
                Menu {
                    Button {
                        showingSyncDiagnostics = true
                    } label: {
                        Label("État de la synchro", systemImage: "arrow.triangle.2.circlepath")
                    }
                    Button("Se déconnecter", role: .destructive) { model.logout() }
                } label: { Image(systemName: "person.circle") }
            }
        }
        .sheet(isPresented: $showingSyncDiagnostics) {
            SyncDiagnosticView().environmentObject(model)
        }
        .alert("Reprise impossible", isPresented: Binding(
            get: { model.resumeError != nil },
            set: { if !$0 { model.resumeError = nil } }
        )) {
            Button("OK") { model.resumeError = nil }
        } message: {
            Text(model.resumeError ?? "Une erreur inconnue est survenue.")
        }
        .task {
            await model.load(.movie)
            await model.load(.series)
        }
    }

    @ViewBuilder
    private func recentRow(title: String, kind: MediaKind, entries: [MediaEntry]) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text(title).font(.headline)
                Spacer()
                NavigationLink(kind == .movie ? "Tout voir" : "Tout voir") {
                    CatalogView(kind: kind, title: kind == .movie ? "Films" : "Séries")
                }
                .font(.caption.weight(.semibold))
                .foregroundColor(Nova.accent)
            }

            if model.libraries[kind] != nil {
                if entries.isEmpty {
                    Text("Aucun contenu disponible.").font(.caption).foregroundColor(Nova.muted)
                } else {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(alignment: .top, spacing: 12) {
                            ForEach(entries) { entry in
                                NavigationLink { DetailView(entry: entry) } label: { HomePosterView(entry: entry) }
                                    .buttonStyle(.plain)
                            }
                        }
                        .padding(.vertical, 2)
                    }
                }
            } else if let error = model.errors[kind] {
                VStack(alignment: .leading, spacing: 8) {
                    Text(error).font(.caption).foregroundColor(.orange)
                    Button("Réessayer") { Task { await model.load(kind, force: true) } }
                        .font(.caption.weight(.semibold))
                }
            } else {
                ProgressView("Chargement…").font(.caption).tint(Nova.accent)
            }
        }
    }
}

private struct SyncDiagnosticView: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss

    private var versionText: String {
        let info = Bundle.main.infoDictionary ?? [:]
        let version = info["CFBundleShortVersionString"] as? String ?? "inconnue"
        let build = info["CFBundleVersion"] as? String ?? "inconnu"
        return "\(version) (\(build))"
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Synchronisation") {
                    LabeledContent("Dernière vérification") {
                        Text(model.lastHistorySync.map { $0.formatted(date: .abbreviated, time: .shortened) } ?? "Jamais")
                            .multilineTextAlignment(.trailing)
                    }
                    LabeledContent("Historique en ligne") {
                        Text(model.onlineHistoryFound ? "Trouvé" : "Non trouvé")
                    }
                    LabeledContent("Films reçus") { Text("\(model.filmsReceived)") }
                    LabeledContent("Épisodes reçus") { Text("\(model.episodesReceived)") }
                    LabeledContent("Entrées rejetées") { Text("\(model.historyEntriesRejected)") }
                    LabeledContent("Films dans Reprendre") { Text("\(model.localResumeFilmCount)") }
                    LabeledContent("Épisodes dans Reprendre") { Text("\(model.localResumeEpisodeCount)") }
                    LabeledContent("Version / build") { Text(versionText) }
                    if let error = model.historySyncError {
                        LabeledContent("Dernière erreur") {
                            Text(error).foregroundColor(.orange).multilineTextAlignment(.trailing)
                        }
                    }
                }
                Section {
                    Button {
                        Task { await model.syncRemoteHistory() }
                    } label: {
                        HStack {
                            Spacer()
                            Text("Synchroniser maintenant").fontWeight(.semibold)
                            Spacer()
                        }
                    }
                    .disabled(model.client == nil)
                }
            }
            .navigationTitle("État de la synchro")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Fermer") { dismiss() }
                }
            }
        }
    }
}

private struct HomePosterView: View {
    let entry: MediaEntry

    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            ZStack {
                RoundedRectangle(cornerRadius: 10).fill(Nova.surface)
                AsyncImage(url: entry.image) { image in
                    image.resizable().scaledToFill()
                } placeholder: {
                    Image(systemName: entry.kind == .movie ? "film" : "rectangle.stack")
                        .font(.title2).foregroundColor(Nova.muted)
                }
            }
            .frame(width: 116, height: 174)
            .clipped()
            .clipShape(RoundedRectangle(cornerRadius: 10))
            Text(entry.title)
                .font(.caption).lineLimit(2).foregroundColor(.white)
                .frame(width: 116, alignment: .leading)
        }
    }
}

struct CatalogView: View {
    @EnvironmentObject var model: AppModel
    let kind: MediaKind
    let title: String
    @State private var category = ""
    @State private var search = ""

    private var results: [MediaEntry] {
        (model.libraries[kind]?.entries ?? []).filter { e in
            (category.isEmpty || e.categoryId == category) &&
            (search.isEmpty || e.title.localizedStandardContains(search))
        }
    }

    var body: some View {
        NavigationStack {
            Group {
                if let library = model.libraries[kind] {
                    ScrollView {
                        Picker("Catégorie", selection: $category) {
                            Text("Toutes les catégories").tag("")
                            ForEach(library.categories) { Text($0.name).tag($0.id) }
                        }
                        .pickerStyle(.menu)
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 105), spacing: 12)], spacing: 16) {
                            ForEach(results) { entry in tile(entry) }
                        }
                        .padding(.horizontal, 16)
                    }
                    .refreshable { await model.load(kind, force: true) }
                } else if let error = model.errors[kind] {
                    VStack(spacing: 14) {
                        Text(error).multilineTextAlignment(.center)
                        Button("Réessayer") { Task { await model.load(kind) } }.buttonStyle(.borderedProminent)
                    }
                    .padding()
                } else {
                    ProgressView("Chargement…")
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Nova.bg.ignoresSafeArea())
            .navigationTitle(title)
            .searchable(text: $search, prompt: "Rechercher")
            .toolbar {
                Menu {
                    Button {
                        showingSyncDiagnostics = true
                    } label: {
                        Label("État de la synchro", systemImage: "arrow.triangle.2.circlepath")
                    }
                    Button("Se déconnecter", role: .destructive) { model.logout() }
                } label: { Image(systemName: "person.circle") }
            }
        }
        .task { await model.load(kind) }
    }

    @ViewBuilder private func tile(_ entry: MediaEntry) -> some View {
        if kind == .live {
            Button { model.play(entry.title, model.client?.liveURL(entry.id), live: true) } label: { TileView(entry: entry) }
                .buttonStyle(.plain)
        } else {
            NavigationLink { DetailView(entry: entry) } label: { TileView(entry: entry) }
                .buttonStyle(.plain)
        }
    }
}

struct TileView: View {
    let entry: MediaEntry

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            ZStack {
                Nova.surface
                AsyncImage(url: entry.image) { image in
                    image.resizable().scaledToFit()
                } placeholder: {
                    Image(systemName: entry.kind == .live ? "tv" : "film").foregroundColor(Nova.muted)
                }
                .padding(entry.kind == .live ? 12 : 0)
            }
            .aspectRatio(entry.kind == .live ? 1.4 : 0.667, contentMode: .fit)
            .clipShape(RoundedRectangle(cornerRadius: 10))
            Text(entry.title).font(.caption).lineLimit(2, reservesSpace: true)
        }
    }
}

struct DetailView: View {
    @EnvironmentObject var model: AppModel
    let entry: MediaEntry
    @State private var plot: String?
    @State private var episodes: [Episode] = []
    @State private var season = 1
    @State private var loading = true
    @State private var error: String?

    private var seasons: [Int] { Array(Set(episodes.map(\.season))).sorted() }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                AsyncImage(url: entry.image) { $0.resizable().scaledToFit() } placeholder: { Nova.surface }
                    .frame(maxWidth: .infinity).frame(height: 300)
                Text(entry.title).font(.title.bold())
                if entry.kind == .movie {
                    Button { model.play(entry.title, model.client?.movieURL(entry.id, ext: entry.ext), kind: "movie", mediaId: entry.id, imageURL: entry.image?.absoluteString, ext: entry.ext) } label: {
                        Label("Lire", systemImage: "play.fill").frame(maxWidth: .infinity).padding(.vertical, 6)
                    }
                    .buttonStyle(.borderedProminent)
                }
                if let text = plot ?? entry.plot { Text(text).foregroundColor(Nova.muted) }
                if loading { ProgressView().frame(maxWidth: .infinity) }
                if let error { Text(error).foregroundColor(.orange) }
                if !episodes.isEmpty {
                    Picker("Saison", selection: $season) {
                        ForEach(seasons, id: \.self) { Text("Saison \($0)").tag($0) }
                    }
                    ForEach(episodes.filter { $0.season == season }) { episode in
                        Button {
                            model.play(entry.title, model.client?.episodeURL(episode), kind: "episode", mediaId: episode.id, seriesId: entry.id, subtitle: "S\(episode.season) E\(episode.number) · \(episode.title)", imageURL: entry.image?.absoluteString, ext: episode.ext)
                        } label: {
                            HStack {
                                Image(systemName: "play.circle.fill").foregroundColor(Nova.accent)
                                Text("\(episode.number). \(episode.title)").multilineTextAlignment(.leading)
                                Spacer()
                            }
                            .padding(12).background(Nova.surface).clipShape(RoundedRectangle(cornerRadius: 10))
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            .padding(16)
        }
        .background(Nova.bg.ignoresSafeArea())
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
    }

    private func load() async {
        guard loading, let client = model.client else { return }
        defer { loading = false }
        do {
            if entry.kind == .series {
                episodes = try await client.episodes(series: entry.id)
                season = seasons.first ?? 1
                if episodes.isEmpty { error = "Aucun épisode disponible." }
            } else {
                plot = try? await client.plot(movie: entry.id)
            }
        } catch {
            self.error = error.localizedDescription
        }
    }
}

private func clockText(_ value: Double) -> String {
    let seconds = max(0, Int(value))
    return seconds >= 3600 ? String(format: "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60) : String(format: "%d:%02d", seconds / 60, seconds % 60)
}
