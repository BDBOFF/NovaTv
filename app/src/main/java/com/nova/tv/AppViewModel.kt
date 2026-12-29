package com.nova.tv

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nova.tv.data.Account
import com.nova.tv.data.AccountInfo
import com.nova.tv.data.Category
import com.nova.tv.data.Channel
import com.nova.tv.data.ContentType
import com.nova.tv.data.Details
import com.nova.tv.data.EpgProgram
import com.nova.tv.data.Episode
import com.nova.tv.data.Fav
import com.nova.tv.data.History
import com.nova.tv.data.Http
import com.nova.tv.data.Kind
import com.nova.tv.data.Movie
import com.nova.tv.data.PlayItem
import com.nova.tv.data.PlaySession
import com.nova.tv.data.Series
import com.nova.tv.data.SeriesContent
import com.nova.tv.data.Storage
import com.nova.tv.data.Titles
import com.nova.tv.data.Tmdb
import com.nova.tv.data.UpdateInfo
import com.nova.tv.data.Updater
import com.nova.tv.data.TmdbItem
import com.nova.tv.data.XtreamClient
import com.nova.tv.data.normalizeServer
import com.nova.tv.ui.FocusMemory
import com.nova.tv.ui.MainTab
import com.nova.tv.ui.Rail
import com.nova.tv.ui.RailStyle
import com.nova.tv.ui.Route
import com.nova.tv.ui.Scope
import com.nova.tv.ui.SeeAll
import com.nova.tv.ui.Special
import com.nova.tv.ui.Tile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.UUID

class AppViewModel(app: Application) : AndroidViewModel(app) {

    val storage = Storage(app)
    val license = com.nova.tv.data.LicenseManager(app)
    var showLicense by mutableStateOf(false)
    val sync = com.nova.tv.data.SyncManager(storage, viewModelScope)
    val focus = FocusMemory()

    // ------------------------------------------------------------- Navigation
    val backStack = mutableStateListOf<Route>(Route.Splash)
    var tab by mutableStateOf(MainTab.HOME)
    var initialFocusDone = false
    var focusTabsRequest by mutableIntStateOf(0)
    var tabBarFocused = false
    val selection = mutableStateMapOf<ContentType, String>()

    // ------------------------------------------------------------- Session
    var client by mutableStateOf<com.nova.tv.data.Source?>(null)
        private set
    var info by mutableStateOf<AccountInfo?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var loadingText by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)

    // ------------------------------------------------------------- Catalogue
    var liveCategories by mutableStateOf<List<Category>>(emptyList())
        private set
    var channels by mutableStateOf<List<Channel>>(emptyList())
        private set
    var movieCategories by mutableStateOf<List<Category>>(emptyList())
        private set
    var movies by mutableStateOf<List<Movie>>(emptyList())
        private set
    var seriesCategories by mutableStateOf<List<Category>>(emptyList())
        private set
    var series by mutableStateOf<List<Series>>(emptyList())
        private set

    var moviesById: Map<Int, Movie> = emptyMap()
        private set
    var seriesById: Map<Int, Series> = emptyMap()
        private set
    var channelsById: Map<Int, Channel> = emptyMap()
        private set
    var counts: Map<String, Int> = emptyMap()
        private set

    var trendMovies by mutableStateOf<List<TmdbItem>>(emptyList())
        private set
    var trendSeries by mutableStateOf<List<TmdbItem>>(emptyList())
        private set
    var nowPlaying by mutableStateOf<List<TmdbItem>>(emptyList())
        private set

    // ------------------------------------------------------------- Caches
    val epg = mutableStateMapOf<Int, List<EpgProgram>>()
    private val epgTime = HashMap<Int, Long>()
    private val epgFull = HashSet<Int>()
    private val epgLoading = HashSet<Int>()
    private val epgSem = Semaphore(4)
    private val details = HashMap<String, Details>()
    private val contents = HashMap<Int, SeriesContent>()
    private var tmdbInstance: Tmdb? = null

    val account: Account? get() = storage.accounts.find { it.id == storage.activeId }
    private val accId: String get() = storage.activeId ?: ""

    init {
        Http.userAgent = storage.userAgent
        viewModelScope.launch {
            delay(150)
            val acc = account
            when {
                acc == null && storage.accounts.isEmpty() -> replaceAll(Route.Login)
                storage.accounts.size >= 2 || acc?.pin?.isNotEmpty() == true -> replaceAll(Route.Profiles)
                acc == null -> replaceAll(Route.Profiles)
                connect(acc) != null -> replaceAll(Route.Login)
            }
        }
    }

    // ============================================================= Mise à jour

    var update by mutableStateOf<UpdateInfo?>(null)
        private set
    var updateProgress by mutableStateOf<Float?>(null)
        private set
    var updateMessage by mutableStateOf<String?>(null)
        private set
    private var downloaded: java.io.File? = null

    fun checkUpdate() {
        viewModelScope.launch { update = Updater.check() }
    }

    fun installUpdate() {
        val info = update ?: return
        val ctx = getApplication<Application>()
        downloaded?.takeIf { it.exists() }?.let { f ->
            if (!Updater.install(ctx, f)) updateMessage = "Autorisez SamothTV à installer des applications, puis réessayez."
            return
        }
        if (updateProgress != null) return
        viewModelScope.launch {
            updateMessage = null
            updateProgress = 0f
            try {
                val f = Updater.download(ctx, info) { p -> updateProgress = p }
                downloaded = f
                if (!Updater.install(ctx, f)) updateMessage = "Autorisez SamothTV à installer des applications, puis réessayez."
            } catch (e: Exception) {
                updateMessage = "Échec du téléchargement : ${e.message}"
            } finally {
                updateProgress = null
            }
        }
    }

    // ============================================================= Navigation

    val route: Route get() = backStack.last()

    fun navigate(r: Route) {
        backStack.add(r)
    }

    fun back(): Boolean {
        if (backStack.size <= 1) return false
        backStack.removeAt(backStack.lastIndex)
        focus.pending.addAll(focus.last.keys)
        return true
    }

    fun replaceAll(r: Route) {
        backStack.clear()
        backStack.add(r)
    }

    fun openSeeAll(target: SeeAll) {
        when (target.tab) {
            MainTab.MOVIES -> {
                selection[ContentType.MOVIE] = target.category
                navigate(Route.Catalog(ContentType.MOVIE))
            }
            MainTab.SERIES -> {
                selection[ContentType.SERIES] = target.category
                navigate(Route.Catalog(ContentType.SERIES))
            }
            MainTab.LIVE -> {
                selection[ContentType.LIVE] = target.category
                navigate(Route.LiveGrid)
            }
            else -> tab = target.tab
        }
    }

    // ------------------------------------------------------------- Matchs du jour

    var matches by mutableStateOf<List<Tile>>(emptyList())
        private set
    private var matchesLoadedAt = 0L
    private var matchesLoading = false

    /** Repère les matchs du jour dans le programme des chaînes sport. */
    fun loadMatches(force: Boolean = false) {
        val c = client ?: return
        val now = System.currentTimeMillis()
        if (matchesLoading || (!force && now - matchesLoadedAt < 10 * 60 * 1000)) return
        matchesLoading = true
        viewModelScope.launch {
            try {
                val sportCats = liveCategories.filter { com.nova.tv.data.Explore.isSportCategory(it.name) }.map { it.id }.toSet()
                val quality = mapOf("FHD" to 0, "HD" to 1, "4K" to 2, "SD" to 3, "LOW" to 4)
                val favIds = (favorites(Kind.LIVE).map { it.id } + history(Kind.LIVE).map { it.id }).toSet()
                val candidates = visibleChannels().filter { it.categoryId in sportCats }
                    .groupBy { Titles.normalize(it.displayName) }
                    .map { (_, list) -> list.minByOrNull { quality[it.quality] ?: 5 }!! }
                    .sortedByDescending { it.id in favIds }
                    .take(60)
                val sem = Semaphore(5)
                val found = coroutineScope {
                    candidates.map { ch ->
                        async {
                            sem.withPermit {
                                val progs = runCatching { c.shortEpg(ch.id, 16) }.getOrDefault(emptyList())
                                if (progs.isNotEmpty()) epg[ch.id] = progs
                                progs.map { ch to it }
                            }
                        }
                    }.flatMap { it.await() }
                }
                val horizon = now + 14L * 3600 * 1000
                val list = found
                    .filter { (_, p) -> p.end > now && p.start < horizon && com.nova.tv.data.Explore.looksLikeMatch(p.title) }
                    .sortedWith(compareBy<Pair<Channel, EpgProgram>> { !it.second.isNow(now) }.thenBy { it.second.start })
                    .distinctBy { (_, p) -> Titles.normalize(p.title) + p.start }
                    .take(30)
                matches = list.map { (ch, p) ->
                    Tile(
                        key = "match_${ch.id}_${p.start}", kind = Kind.MATCH, id = ch.id, title = p.title,
                        image = ch.logo, subtitle = ch.displayName, channel = ch, program = p,
                    )
                }
                matchesLoadedAt = System.currentTimeMillis()
            } finally {
                matchesLoading = false
            }
        }
    }

    /** Rangées de la page TV Direct. */
    fun buildLiveRails(): List<Rail> {
        val rails = ArrayList<Rail>()
        if (matches.isNotEmpty()) rails += Rail("l_matches", "Matchs du jour", RailStyle.MATCH, matches)
        val fav = favorites(Kind.LIVE).mapNotNull { channelsById[it.id] }
        if (fav.isNotEmpty()) rails += Rail("l_fav", "Favoris", RailStyle.CHANNEL, fav.map { channelTile(it) }, SeeAll(MainTab.LIVE, Special.FAV))
        val recent = history(Kind.LIVE).mapNotNull { channelsById[it.id] }.take(20)
        if (recent.isNotEmpty()) rails += Rail("l_recent", "Récemment regardées", RailStyle.CHANNEL, recent.map { channelTile(it) }, SeeAll(MainTab.LIVE, Special.HISTORY))
        val byCat = visibleChannels().groupBy { it.categoryId }
        categoriesOf(ContentType.LIVE).filter { (byCat[it.id]?.size ?: 0) > 0 }.take(30).forEach { cat ->
            rails += Rail(
                "l_${cat.id}", cat.name, RailStyle.CHANNEL,
                byCat[cat.id].orEmpty().take(30).map { channelTile(it) },
                SeeAll(MainTab.LIVE, cat.id),
            )
        }
        return rails
    }

    // ============================================================= Connexion

    suspend fun addAccount(name: String, server: String, user: String, pass: String): String? {
        val acc = Account(
            avatar = storage.accounts.size % 6,
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { hostOf(server) },
            server = normalizeServer(server),
            username = user.trim(),
            password = pass.trim(),
        )
        return connect(acc)
    }

    /** Ajoute une playlist M3U (si c'est un lien Xtream déguisé, on passe en mode Xtream, plus complet). */
    suspend fun addM3u(name: String, url: String, epg: String): String? {
        val u = url.trim()
        if (u.contains("username=") && u.contains("password=") && (u.contains("get.php") || u.contains("player_api.php"))) {
            val q = u.substringAfter('?').split('&').associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
            val user = q["username"].orEmpty()
            val pass = q["password"].orEmpty()
            if (user.isNotBlank() && pass.isNotBlank()) return addAccount(name, u, user, pass)
        }
        val acc = Account(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { u.substringAfter("://").substringBefore('/').substringBefore(':') },
            server = u,
            username = "",
            password = "",
            type = "m3u",
            avatar = storage.accounts.size % 6,
            epgUrl = epg.trim(),
        )
        return connect(acc)
    }

    private fun hostOf(server: String): String =
        normalizeServer(server).substringAfter("://").substringBefore(":").substringBefore("/")

    /** Se connecte, charge tout le catalogue et ouvre l'accueil. Renvoie un message d'erreur ou null. */
    suspend fun connect(acc: Account, force: Boolean = false): String? {
        loading = true
        error = null
        loadingText = "Connexion au serveur…"
        catalogSavedAt = 0L
        snapRef = null
        try {
            val app = getApplication<Application>()
            val c: com.nova.tv.data.Source =
                if (acc.type == "m3u") com.nova.tv.data.M3uClient(acc, app.cacheDir)
                else XtreamClient(acc, app.cacheDir)
            if (force) c.clearCache()
            val snap = if (acc.type != "m3u") com.nova.tv.data.CatalogSnapshot(app.cacheDir, acc) else null
            if (force) snap?.delete()

            // Démarrage rapide : catalogue déjà connu -> accueil immédiat, mise à jour en arrière-plan
            val saved = if (snap != null && !force) withContext(Dispatchers.IO) { snap.read() } else null
            if (snap != null && saved != null && (saved.movies.isNotEmpty() || saved.series.isNotEmpty() || saved.channels.isNotEmpty())) {
                loadingText = "Préparation de l'interface…"
                client = c
                info = null
                storage.upsertAccount(acc)
                storage.setActive(acc.id)
                applyCatalog(saved)
                catalogSavedAt = saved.savedAt
                snapRef = snap
                buildIndexes()
                enterMain(acc)
                viewModelScope.launch {
                    if (System.currentTimeMillis() - saved.savedAt >= XtreamClient.CATALOG_TTL) refreshCatalog()
                    else runCatching { c.login() }.getOrNull()?.let { if (client === c) info = it }
                }
                return null
            }

            val inf = c.login()
            storage.upsertAccount(acc)
            storage.setActive(acc.id)
            client = c
            info = inf
            loadingText = "Chargement des chaînes, films et séries…"
            val d = loadCatalog(c, force)
            applyCatalog(d)
            catalogSavedAt = d.savedAt
            snapRef = snap
            loadingText = "Préparation de l'interface…"
            buildIndexes()
            enterMain(acc)
            if (snap != null) viewModelScope.launch(Dispatchers.IO) { snap.write(d) }
            return null
        } catch (e: Exception) {
            val msg = when {
                e is java.net.UnknownHostException -> "Serveur introuvable. Vérifiez l'adresse."
                e is java.net.SocketTimeoutException -> "Le serveur ne répond pas (délai dépassé)."
                e is java.net.ConnectException -> "Connexion au serveur impossible."
                else -> e.message ?: "Erreur de connexion"
            }
            error = msg
            return msg
        } finally {
            loading = false
        }
    }

    private suspend fun loadCatalog(c: com.nova.tv.data.Source, force: Boolean): com.nova.tv.data.CatalogSnapshot.Data =
        coroutineScope {
            val lc = async { runCatching { c.liveCategories(force) }.getOrDefault(emptyList()) }
            val ls = async { runCatching { c.liveStreams(force) }.getOrDefault(emptyList()) }
            val mc = async { runCatching { c.vodCategories(force) }.getOrDefault(emptyList()) }
            val ms = async { runCatching { c.vodStreams(force) }.getOrDefault(emptyList()) }
            val sc = async { runCatching { c.seriesCategories(force) }.getOrDefault(emptyList()) }
            val ss = async { runCatching { c.series(force) }.getOrDefault(emptyList()) }
            com.nova.tv.data.CatalogSnapshot.Data(
                System.currentTimeMillis(), lc.await(), mc.await(), sc.await(), ls.await(), ms.await(), ss.await(),
            )
        }

    private fun applyCatalog(d: com.nova.tv.data.CatalogSnapshot.Data) {
        liveCategories = d.liveCategories
        channels = d.channels
        movieCategories = d.vodCategories
        movies = d.movies
        seriesCategories = d.seriesCategories
        series = d.series
    }

    private fun enterMain(acc: Account) {
        epg.clear(); epgTime.clear(); epgFull.clear()
        details.clear(); contents.clear()
        trendMovies = emptyList(); trendSeries = emptyList(); nowPlaying = emptyList()
        focus.last.clear(); focus.pending.clear()
        initialFocusDone = false
        selection.clear()
        tab = MainTab.HOME
        replaceAll(Route.Main)
        viewModelScope.launch { loadTrending() }
        checkUpdate()
        sync.attach(acc)
        viewModelScope.launch { license.revalidateIfNeeded() }
    }

    /** Date du catalogue affiché (0 = inconnue) et copie binaire associée. */
    var catalogSavedAt by mutableStateOf(0L)
        private set
    var catalogRefreshing by mutableStateOf(false)
        private set
    private var snapRef: com.nova.tv.data.CatalogSnapshot? = null

    private fun currentCatalog() = com.nova.tv.data.CatalogSnapshot.Data(
        catalogSavedAt, liveCategories, movieCategories, seriesCategories, channels, movies, series,
    )

    /** Au retour au premier plan : relance la mise à jour si le catalogue a plus de 6 h. */
    fun refreshCatalogIfStale() {
        if (client !is XtreamClient || catalogRefreshing || catalogSavedAt == 0L) return
        if (System.currentTimeMillis() - catalogSavedAt < XtreamClient.CATALOG_TTL) return
        viewModelScope.launch { refreshCatalog() }
    }

    /**
     * Retélécharge tout le catalogue en arrière-plan (films, séries, chaînes) sans bloquer l'écran.
     * La date n'avance que si tout a vraiment été téléchargé : en cas d'échec, on réessaiera.
     * Renvoie un message d'erreur, ou null si c'est bon.
     */
    suspend fun refreshCatalog(): String? {
        val c = client as? XtreamClient ?: return "Pour une playlist M3U, utilisez « Recharger » dans le menu du profil."
        val snap = snapRef ?: return "Chargement du catalogue en cours, réessayez dans un instant."
        if (catalogRefreshing) return null
        catalogRefreshing = true
        try {
            try {
                val inf = c.login()
                if (client !== c) return null
                info = inf
            } catch (e: Exception) {
                return "Serveur injoignable pour le moment. Le catalogue actuel est conservé."
            }
            c.usedStaleCache = false
            val d = try { loadCatalog(c, true) } catch (e: Exception) { return "Téléchargement impossible. Réessayez plus tard." }
            if (client !== c) return null
            val old = currentCatalog()
            val lost = (old.movies.isNotEmpty() && d.movies.isEmpty()) ||
                (old.series.isNotEmpty() && d.series.isEmpty()) ||
                (old.channels.isNotEmpty() && d.channels.isEmpty()) ||
                (old.liveCategories.isNotEmpty() && d.liveCategories.isEmpty()) ||
                (old.vodCategories.isNotEmpty() && d.vodCategories.isEmpty()) ||
                (old.seriesCategories.isNotEmpty() && d.seriesCategories.isEmpty())
            if (c.usedStaleCache || lost || (d.movies.isEmpty() && d.series.isEmpty() && d.channels.isEmpty())) {
                return "Le serveur n'a pas tout envoyé (connexion trop lente ?). Le catalogue actuel est conservé, nouvel essai plus tard."
            }
            fun print(x: com.nova.tv.data.CatalogSnapshot.Data): List<Long> = listOf(
                x.movies.size.toLong(), x.series.size.toLong(), x.channels.size.toLong(),
                x.movies.sumOf { it.id.toLong() }, x.series.sumOf { it.id.toLong() + it.lastModified }, x.channels.sumOf { it.id.toLong() },
                (x.liveCategories.size + x.vodCategories.size + x.seriesCategories.size).toLong(),
            )
            val changed = withContext(Dispatchers.Default) { print(d) != print(old) }
            if (changed) {
                applyCatalog(d)
                buildIndexes()
            }
            catalogSavedAt = d.savedAt
            withContext(Dispatchers.IO) { snap.write(d) }
            return null
        } finally {
            catalogRefreshing = false
        }
    }

    private suspend fun buildIndexes() = withContext(Dispatchers.Default) {
        moviesById = movies.associateBy { it.id }
        seriesById = series.associateBy { it.id }
        channelsById = channels.associateBy { it.id }
        val map = HashMap<String, Int>()
        channels.forEach { val k = "L:${it.categoryId}"; map[k] = (map[k] ?: 0) + 1 }
        movies.forEach { val k = "M:${it.categoryId}"; map[k] = (map[k] ?: 0) + 1 }
        series.forEach { val k = "S:${it.categoryId}"; map[k] = (map[k] ?: 0) + 1 }
        counts = map
        moviesByTmdb = movies.mapNotNull { m -> m.tmdbId?.takeIf { it != "0" }?.let { it to m } }.toMap()
        moviesByNorm = movies.groupBy { Titles.normalize(it.title) }
        seriesByTmdb = series.mapNotNull { x -> x.tmdbId?.takeIf { it != "0" }?.let { it to x } }.toMap()
        seriesByNorm = series.groupBy { Titles.normalize(it.title) }
        railsCache.clear()
        vis() // prépare tout de suite les listes triées et l'index de recherche
    }

    fun refresh() {
        val acc = account ?: return
        viewModelScope.launch {
            replaceAll(Route.Splash)
            if (connect(acc, force = true) != null) replaceAll(Route.Login)
        }
    }

    fun switchAccount(acc: Account, force: Boolean = false) {
        viewModelScope.launch {
            replaceAll(Route.Splash)
            if (connect(acc, force) != null) replaceAll(if (storage.accounts.size >= 2) Route.Profiles else Route.Login)
        }
    }

    // ------------------------------------------------------------- Gestion des profils

    fun updateAccount(acc: Account) {
        storage.upsertAccount(acc)
    }

    /** Enregistre un profil modifié ; s'il est en cours d'utilisation, on recharge avec les nouveaux codes. */
    fun saveEditedAccount(acc: Account, credentialsChanged: Boolean) {
        storage.upsertAccount(acc)
        if (credentialsChanged && acc.id == storage.activeId) switchAccount(acc, force = true) else back()
    }

    fun deleteAccount(acc: Account) {
        val wasActive = acc.id == storage.activeId
        storage.removeAccount(acc.id)
        if (wasActive) {
            client = null
            info = null
        }
        replaceAll(if (storage.accounts.isEmpty()) Route.Login else Route.Profiles)
    }

    fun logout() {
        storage.activeId?.let { storage.removeAccount(it) }
        client = null
        info = null
        movies = emptyList(); series = emptyList(); channels = emptyList()
        replaceAll(Route.Login)
    }

    fun clearImageAndDataCache() {
        client?.clearCache()
        getApplication<Application>().cacheDir.resolve("img").deleteRecursively()
        details.clear()
        contents.clear()
    }

    // ============================================================= Catégories

    private val adultRx = Regex("(?i)(adult|xxx|\\+18|18\\+|porn|hot)")

    fun isAdult(c: Category) = adultRx.containsMatchIn(c.name)

    fun categoriesOf(type: ContentType): List<Category> {
        val list = when (type) {
            ContentType.LIVE -> liveCategories
            ContentType.MOVIE -> movieCategories
            ContentType.SERIES -> seriesCategories
        }
        val prefix = prefixOf(type)
        return list.filter { (counts["$prefix:${it.id}"] ?: 0) > 0 && (storage.showAdult || !isAdult(it)) }
    }

    private fun hiddenCategoryIds(type: ContentType): Set<String> {
        if (storage.showAdult) return emptySet()
        val list = when (type) {
            ContentType.LIVE -> liveCategories
            ContentType.MOVIE -> movieCategories
            ContentType.SERIES -> seriesCategories
        }
        return list.filter { isAdult(it) }.map { it.id }.toSet()
    }

    /**
     * Listes visibles pré-calculées une seule fois (triées, groupées, index de recherche),
     * pour que la navigation et la recherche soient instantanées même sur une petite box.
     */
    class Vis(
        val key: List<Any>,
        val movies: List<Movie>,
        val series: List<Series>,
        val channels: List<Channel>,
        val moviesByAdded: List<Movie>,
        val seriesByModified: List<Series>,
        val moviesByCat: Map<String?, List<Movie>>,
        val seriesByCat: Map<String?, List<Series>>,
        val movieNorm: Array<String>,
        val seriesNorm: Array<String>,
        val channelNorm: Array<String>,
    ) {
        val extra = java.util.concurrent.ConcurrentHashMap<String, Any>()
    }

    @Volatile
    private var visCache: Vis? = null

    fun vis(): Vis {
        val m = movies
        val se = series
        val ch = channels
        val adult = storage.showAdult
        val key = listOf(System.identityHashCode(m), System.identityHashCode(se), System.identityHashCode(ch), adult)
        visCache?.takeIf { it.key == key }?.let { return it }
        synchronized(this) {
            visCache?.takeIf { it.key == key }?.let { return it }
            val hm = if (adult) emptySet() else movieCategories.filter { isAdult(it) }.map { it.id }.toSet()
            val hs = if (adult) emptySet() else seriesCategories.filter { isAdult(it) }.map { it.id }.toSet()
            val hl = if (adult) emptySet() else liveCategories.filter { isAdult(it) }.map { it.id }.toSet()
            val vm = if (hm.isEmpty()) m else m.filter { it.categoryId !in hm }
            val vs = if (hs.isEmpty()) se else se.filter { it.categoryId !in hs }
            val vc = if (hl.isEmpty()) ch else ch.filter { it.categoryId !in hl }
            val byAdded = vm.sortedByDescending { it.added }
            val byMod = vs.sortedByDescending { it.lastModified }
            val v = Vis(
                key, vm, vs, vc, byAdded, byMod,
                byAdded.groupBy { it.categoryId }, byMod.groupBy { it.categoryId },
                Array(vm.size) { Titles.normalize(vm[it].title) },
                Array(vs.size) { Titles.normalize(vs[it].title) },
                Array(vc.size) { Titles.normalize(vc[it].displayName) },
            )
            visCache = v
            return v
        }
    }

    fun visibleMovies(): List<Movie> = vis().movies
    fun visibleSeries(): List<Series> = vis().series
    fun visibleChannels(): List<Channel> = vis().channels

    /** Rangées déjà calculées par page : le changement d'onglet est immédiat. */
    val railsCache = java.util.concurrent.ConcurrentHashMap<Scope, List<Rail>>()

    suspend fun railsFor(scope: Scope): List<Rail> = withContext(Dispatchers.Default) {
        buildRails(scope).also { railsCache[scope] = it }
    }

    fun count(type: ContentType, catId: String) = counts["${prefixOf(type)}:$catId"] ?: 0

    private fun prefixOf(type: ContentType) = when (type) {
        ContentType.LIVE -> "L"
        ContentType.MOVIE -> "M"
        ContentType.SERIES -> "S"
    }

    // ============================================================= Favoris / historique

    fun isFav(kind: String, id: Int) = storage.isFav(accId, kind, id)

    fun toggleFav(kind: String, id: Int, title: String, image: String?, year: String? = null) {
        storage.toggleFav(Fav(accId, kind, id, title, image, System.currentTimeMillis(), year))
    }

    /** Ajoute/retire une tuile des favoris (appui long). Renvoie le message à afficher. */
    fun toggleFavTile(t: Tile): String? {
        val kind = when (t.kind) {
            Kind.MOVIE, Kind.SERIES, Kind.LIVE, Kind.TMDB_MOVIE, Kind.TMDB_TV -> t.kind
            else -> return null
        }
        val image = when (kind) {
            Kind.MOVIE -> moviesById[t.id]?.poster
            Kind.SERIES -> seriesById[t.id]?.cover
            Kind.LIVE -> channelsById[t.id]?.logo
            else -> t.image
        } ?: t.image
        val year = if (kind == Kind.TMDB_MOVIE || kind == Kind.TMDB_TV) t.subtitle else null
        toggleFav(kind, t.id, t.title, image, year)
        return if (isFav(kind, t.id)) "« ${t.title} » ajouté aux favoris" else "« ${t.title} » retiré des favoris"
    }

    fun favorites(kind: String): List<Fav> = storage.favorites.filter { it.accountId == accId && it.kind == kind }

    fun history(kind: String? = null): List<History> =
        storage.history.filter { it.accountId == accId && (kind == null || it.kind == kind) }

    fun resumeOf(kind: String, id: Int): History? =
        storage.history.firstOrNull { it.accountId == accId && it.kind == kind && it.id == id }

    fun lastEpisodeOf(seriesId: Int): History? =
        storage.history.firstOrNull { it.accountId == accId && it.kind == Kind.EPISODE && it.seriesId == seriesId }

    fun continueWatching(): List<History> {
        val seen = HashSet<Int>()
        return history().filter { h ->
            when (h.kind) {
                Kind.MOVIE -> h.progress in 0.02f..0.94f
                Kind.EPISODE -> seen.add(h.seriesId) && !h.hidden && (h.progress in 0.02f..0.94f || h.progress > 0.94f)
                else -> false
            }
        }.take(20)
    }

    /** Menu d'appui long sur un titre de « Reprendre la lecture » (nextKey : tuile voisine à sélectionner ensuite). */
    data class ResumeMenu(val history: History, val tileKey: String, val nextKey: String?)

    var resumeMenu by mutableStateOf<ResumeMenu?>(null)

    fun openResumeMenu(t: Tile, neighbours: List<Tile>? = null) {
        val h = t.history ?: return
        val scope = when (tab) {
            MainTab.MOVIES -> Scope.MOVIES
            MainTab.SERIES -> Scope.SERIES
            else -> Scope.ALL
        }
        val row = neighbours ?: railsCache[scope]?.firstOrNull { it.key == "resume" }?.tiles.orEmpty()
        val i = row.indexOfFirst { it.key == t.key }
        val next = if (i < 0) null else row.getOrNull(i + 1) ?: row.getOrNull(i - 1)
        resumeMenu = ResumeMenu(h, t.key, next?.key)
    }

    /** Sélectionne une tuile après la fermeture du menu ; on abandonne si elle n'est pas à l'écran. */
    fun focusTile(key: String) {
        focus.target = key
        viewModelScope.launch {
            kotlinx.coroutines.delay(1500)
            if (focus.target == key) focus.target = null
        }
    }

    /**
     * Retire un titre de « Reprendre la lecture », sur tous les appareils (synchro).
     * Film : la position est oubliée. Série : seule la vignette est masquée, les épisodes vus restent marqués.
     */
    fun removeFromResume(h: History) {
        if (h.kind == Kind.EPISODE) {
            val last = (if (h.seriesId > 0) lastEpisodeOf(h.seriesId) else null) ?: h
            storage.saveHistory(last.copy(hidden = true, updatedAt = System.currentTimeMillis()))
        } else storage.removeHistory(accId, h.kind, h.id)
    }

    // ============================================================= TMDB / fiches

    fun tmdb(): Tmdb? {
        val k = storage.tmdbKey.trim()
        if (k.isBlank()) return null
        if (tmdbInstance?.key != k) tmdbInstance = Tmdb(k)
        return tmdbInstance
    }

    fun cachedDetails(kind: String, id: Int): Details? = details["$kind:$id"]

    suspend fun movieDetails(m: Movie): Details {
        details["${Kind.MOVIE}:${m.id}"]?.let { return it }
        val c = client
        val x = c?.let { runCatching { it.vodInfo(m.id) }.getOrNull() }
        val t = tmdb()?.let { runCatching { it.movie(x?.tmdbId ?: m.tmdbId, m.title, m.year ?: x?.year) }.getOrNull() }
        val d = Details(
            title = m.title,
            logo = t?.logo,
            plot = t?.plot?.takeIf { it.isNotBlank() } ?: x?.plot,
            backdrop = t?.backdrop ?: x?.backdrop,
            poster = m.poster ?: t?.poster ?: x?.poster,
            year = m.year ?: x?.year ?: t?.year,
            genres = t?.genres?.takeIf { it.isNotEmpty() } ?: splitGenres(x?.genre),
            rating = t?.rating ?: x?.rating ?: m.rating,
            runtimeMin = t?.runtimeMin ?: x?.durationSec?.let { sec -> (sec / 60).takeIf { m -> m > 0 } },
            director = t?.director ?: x?.director,
            cast = t?.cast?.takeIf { it.isNotEmpty() } ?: splitCast(x?.cast),
            trailer = t?.trailer ?: x?.trailer,
        )
        details["${Kind.MOVIE}:${m.id}"] = d
        return d
    }

    suspend fun seriesContent(s: Series): SeriesContent {
        contents[s.id]?.let { return it }
        val c = client ?: return SeriesContent(emptyList(), emptyMap())
        val info = c.seriesInfo(s.id)
        contents[s.id] = info.content
        return info.content
    }

    suspend fun seriesDetails(s: Series): Details {
        details["${Kind.SERIES}:${s.id}"]?.let { return it }
        val x = client?.let { runCatching { it.seriesInfo(s.id) }.getOrNull() }
        x?.let { contents[s.id] = it.content }
        val meta = x?.meta
        val t = tmdb()?.let { runCatching { it.tv(meta?.tmdbId ?: s.tmdbId, s.title, s.year) }.getOrNull() }
        val d = Details(
            title = s.title,
            logo = t?.logo,
            plot = t?.plot?.takeIf { it.isNotBlank() } ?: s.plot ?: meta?.plot,
            backdrop = t?.backdrop ?: s.backdrop ?: meta?.backdrop,
            poster = s.cover ?: t?.poster,
            year = s.year ?: t?.year,
            genres = t?.genres?.takeIf { it.isNotEmpty() } ?: splitGenres(s.genre ?: meta?.genre),
            rating = t?.rating ?: s.rating,
            runtimeMin = t?.runtimeMin,
            director = t?.director ?: meta?.director,
            cast = t?.cast?.takeIf { it.isNotEmpty() } ?: splitCast(meta?.cast),
            trailer = t?.trailer ?: meta?.trailer,
            tmdbId = t?.tmdbId,
        )
        details["${Kind.SERIES}:${s.id}"] = d
        return d
    }

    private val episodeMetaCache = java.util.concurrent.ConcurrentHashMap<String, Map<Int, com.nova.tv.data.EpisodeMeta>>()

    fun cachedEpisodeMeta(seriesId: Int, season: Int) = episodeMetaCache["$seriesId:$season"]

    /** Résumés d'épisodes d'une saison (TMDB), pour la fiche série et le lecteur. */
    suspend fun episodeMeta(s: Series, season: Int): Map<Int, com.nova.tv.data.EpisodeMeta> {
        episodeMetaCache["${s.id}:$season"]?.let { return it }
        val t = tmdb() ?: return emptyMap()
        val tvId = runCatching { seriesDetails(s).tmdbId }.getOrNull() ?: return emptyMap()
        val map = runCatching { t.season(tvId, season) }.getOrDefault(emptyMap())
        if (map.isNotEmpty()) episodeMetaCache["${s.id}:$season"] = map
        return map
    }

    /** Fiche légère pour l'aperçu de l'accueil. */
    suspend fun previewDetails(tile: Tile): Details? = when (tile.kind) {
        Kind.MOVIE -> moviesById[tile.id]?.let { movieDetails(it) }
        Kind.SERIES -> seriesById[tile.id]?.let { seriesDetails(it) }
        Kind.EPISODE -> tile.history?.seriesId?.let { seriesById[it] }?.let { seriesDetails(it) }
        Kind.TMDB_MOVIE, Kind.TMDB_TV -> tmdbDetails(tile.kind, tile.id)
        else -> null
    }

    fun cachedPreview(tile: Tile): Details? = when (tile.kind) {
        Kind.MOVIE -> cachedDetails(Kind.MOVIE, tile.id)
        Kind.SERIES -> cachedDetails(Kind.SERIES, tile.id)
        Kind.EPISODE -> tile.history?.seriesId?.let { cachedDetails(Kind.SERIES, it) }
        Kind.TMDB_MOVIE, Kind.TMDB_TV -> details["${tile.kind}:${tile.id}"]
        else -> null
    }

    private fun splitGenres(s: String?): List<String> =
        s?.split(',', '/', '|')?.map { it.trim() }?.filter { it.isNotEmpty() }?.take(3) ?: emptyList()

    private fun splitCast(s: String?) =
        s?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.take(12)
            ?.map { com.nova.tv.data.CastMember(it, null, null) } ?: emptyList()

    // ============================================================= TMDB ↔ catalogue

    private var moviesByTmdb: Map<String, Movie> = emptyMap()
    private var moviesByNorm: Map<String, List<Movie>> = emptyMap()
    private var seriesByTmdb: Map<String, Series> = emptyMap()
    private var seriesByNorm: Map<String, List<Series>> = emptyMap()
    private val tmdbItems = java.util.concurrent.ConcurrentHashMap<String, TmdbItem>()

    fun tmdbItem(kind: String, id: Int): TmdbItem? = tmdbItems["$kind:$id"]

    fun matchMovie(tmdbId: Int?, title: String, original: String?, year: String?): Movie? {
        val hidden = hiddenCategoryIds(ContentType.MOVIE)
        if (tmdbId != null) moviesByTmdb[tmdbId.toString()]?.takeIf { it.categoryId !in hidden }?.let { return it }
        val cands = (moviesByNorm[Titles.normalize(title)].orEmpty() +
            (original?.let { moviesByNorm[Titles.normalize(it)] }.orEmpty()))
            .filter { it.categoryId !in hidden }
        if (cands.isEmpty()) return null
        if (year == null) return cands.first()
        return cands.firstOrNull { it.year == year } ?: cands.firstOrNull { it.year == null }
    }

    fun matchSeries(tmdbId: Int?, title: String, original: String?): Series? {
        val hidden = hiddenCategoryIds(ContentType.SERIES)
        if (tmdbId != null) seriesByTmdb[tmdbId.toString()]?.takeIf { it.categoryId !in hidden }?.let { return it }
        val cands = (seriesByNorm[Titles.normalize(title)].orEmpty() +
            (original?.let { seriesByNorm[Titles.normalize(it)] }.orEmpty()))
            .filter { it.categoryId !in hidden }
        return cands.maxByOrNull { it.lastModified }
    }

    /** Si un titre TMDB est arrivé dans le catalogue, renvoie la tuile du catalogue. */
    fun resolveTmdb(kind: String, id: Int, title: String, year: String?): Tile? {
        val original = tmdbItem(kind, id)?.originalTitle
        return if (kind == Kind.TMDB_MOVIE) matchMovie(id, title, original, year)?.let { movieTile(it) }
        else matchSeries(id, title, original)?.let { seriesTile(it) }
    }

    fun tmdbTile(item: TmdbItem): Tile {
        val kind = if (item.type == "movie") Kind.TMDB_MOVIE else Kind.TMDB_TV
        tmdbItems["$kind:${item.id}"] = item
        val inCatalog = if (item.type == "movie") matchMovie(item.id, item.title, item.originalTitle, item.year)?.let { movieTile(it) }
        else matchSeries(item.id, item.title, item.originalTitle)?.let { seriesTile(it) }
        return inCatalog ?: Tile(
            key = "t$kind${item.id}", kind = kind, id = item.id, title = item.title,
            image = item.poster, subtitle = item.year, badge = "BIENTÔT",
        )
    }

    suspend fun tmdbDetails(kind: String, id: Int): Details? {
        details["$kind:$id"]?.let { return it }
        val t = tmdb() ?: return null
        val d = runCatching { t.detailsById(if (kind == Kind.TMDB_MOVIE) "movie" else "tv", id) }.getOrNull() ?: return null
        details["$kind:$id"] = d
        return d
    }

    private suspend fun loadTrending() {
        val t = tmdb() ?: return
        coroutineScope {
            val m = async { runCatching { t.trending("movie") }.getOrDefault(emptyList()) }
            val s = async { runCatching { t.trending("tv") }.getOrDefault(emptyList()) }
            val c = async { runCatching { t.nowPlaying() }.getOrDefault(emptyList()) }
            trendMovies = m.await()
            trendSeries = s.await()
            nowPlaying = c.await()
        }
        loadSagas()
    }

    // ============================================================= Sagas, genres, années

    /** Incrémenté quand des données d'exploration arrivent (sert à rafraîchir les rangées). */
    var exploreVersion by mutableIntStateOf(0)
        private set
    var sagas by mutableStateOf<List<com.nova.tv.data.Saga>>(emptyList())
        private set
    private val genreCovers = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val genreLoading: MutableSet<String> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private val genreResults = HashMap<String, List<Tile>>()

    private suspend fun loadSagas() {
        val t = tmdb() ?: return
        val file = java.io.File(getApplication<Application>().cacheDir, "sagas_v1.json")
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val cached: List<com.nova.tv.data.Saga>? = withContext(Dispatchers.IO) {
            if (file.exists() && System.currentTimeMillis() - file.lastModified() < 7L * 24 * 3600 * 1000) {
                runCatching { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(com.nova.tv.data.Saga.serializer()), file.readText()) }.getOrNull()
            } else null
        }
        val all = cached ?: run {
            val sem = Semaphore(4)
            val found = coroutineScope {
                com.nova.tv.data.Explore.sagaQueries.map { q ->
                    async {
                        sem.withPermit {
                            runCatching { t.searchCollection(q)?.let { id -> t.collection(id) } }.getOrNull()
                        }
                    }
                }.map { it.await() }
            }.filterNotNull().distinctBy { it.id }
            withContext(Dispatchers.IO) {
                runCatching {
                    file.writeText(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(com.nova.tv.data.Saga.serializer()), found))
                }
            }
            found
        }
        sagas = all
        exploreVersion++
    }

    /** Nombre de films d'une saga présents dans le catalogue. */
    fun sagaAvailable(s: com.nova.tv.data.Saga): Int =
        s.parts.count { matchMovie(it.id, it.title, it.originalTitle, it.year) != null }

    fun sagaById(id: Int) = sagas.firstOrNull { it.id == id }

    fun sagaTiles(s: com.nova.tv.data.Saga): List<Tile> = s.parts.map { tmdbTile(it) }

    private fun sagaRail(): Rail? {
        val list = sagas.map { it to sagaAvailable(it) }.filter { it.second >= 2 }
            .sortedByDescending { it.second }
        if (list.isEmpty()) return null
        return Rail("sagas", "Sagas", RailStyle.WIDE, list.map { (sg, n) ->
            Tile(
                key = "saga${sg.id}", kind = Kind.SAGA, id = sg.id, title = sg.name, image = sg.backdrop ?: sg.poster,
                subtitle = "$n film${if (n > 1) "s" else ""} sur ${sg.parts.size}",
            )
        })
    }

    private fun genreKey(scope: Scope, g: com.nova.tv.data.Genre) = "${scope.name}:${g.key}"

    private fun genreRail(scope: Scope): Rail {
        val genres = com.nova.tv.data.Explore.genres.filter {
            when (scope) {
                Scope.MOVIES -> it.movieId != null
                Scope.SERIES -> it.tvId != null
                Scope.ALL -> true
            }
        }
        genres.forEach { ensureGenreCover(scope, it) }
        return Rail("genres", "Explorer par genre", RailStyle.WIDE, genres.map { g ->
            Tile(key = "genre_${g.key}", kind = Kind.GENRE, id = 0, title = g.name, image = genreCovers[genreKey(scope, g)])
        })
    }

    private fun ensureGenreCover(scope: Scope, g: com.nova.tv.data.Genre) {
        val key = genreKey(scope, g)
        if (genreCovers.containsKey(key) || key in genreLoading) return
        val t = tmdb() ?: return
        genreLoading.add(key)
        viewModelScope.launch {
            val type = if (scope == Scope.SERIES || g.movieId == null) "tv" else "movie"
            val id = if (type == "tv") g.tvId else g.movieId
            val img = id?.let { runCatching { t.discover(type, it, 1) }.getOrNull() }
                ?.firstOrNull { it.backdrop != null }?.backdrop
            if (img != null) {
                genreCovers[key] = img
                exploreVersion++
            }
        }
    }

    private fun yearRail(scope: Scope): Rail? =
        (vis().extra.getOrPut("years_$scope") { computeYearRail(scope) ?: Unit } as? Rail)

    private fun computeYearRail(scope: Scope): Rail? {
        val years = HashMap<Int, MutableList<Pair<String?, Double>>>()
        if (scope != Scope.SERIES) visibleMovies().forEach { m ->
            m.year?.toIntOrNull()?.let { y -> years.getOrPut(y) { ArrayList() }.add(m.poster to (m.rating ?: 0.0)) }
        }
        if (scope != Scope.MOVIES) visibleSeries().forEach { x ->
            x.year?.toIntOrNull()?.let { y -> years.getOrPut(y) { ArrayList() }.add(x.cover to (x.rating ?: 0.0)) }
        }
        val list = years.filter { it.value.size >= 5 && it.key <= currentYear() + 1 }.keys.sortedDescending().take(15)
        if (list.isEmpty()) return null
        return Rail("years", "Explorer par année", RailStyle.WIDE, list.map { y ->
            val cover = years[y].orEmpty().filter { it.first != null }.maxByOrNull { it.second }?.first
            Tile(key = "year_$y", kind = Kind.YEAR, id = y, title = "$y", image = cover, subtitle = "${years[y]?.size ?: 0} titres")
        })
    }

    /** Tuiles d'une grille "année". */
    fun yearTiles(scope: Scope, year: Int): List<Tile> {
        val y = year.toString()
        val m = if (scope != Scope.SERIES) visibleMovies().filter { it.year == y }
            .sortedWith(compareByDescending<Movie> { it.rating ?: 0.0 }.thenByDescending { it.added }).map { movieTile(it) } else emptyList()
        val s = if (scope != Scope.MOVIES) visibleSeries().filter { it.year == y }
            .sortedWith(compareByDescending<Series> { it.rating ?: 0.0 }.thenByDescending { it.lastModified }).map { seriesTile(it) } else emptyList()
        return if (scope == Scope.ALL) interleave(m, s) else m + s
    }

    /** Tuiles d'une grille "genre" : TMDB (populaires du genre) croisé avec le catalogue + genres Xtream des séries. */
    suspend fun genreTiles(scope: Scope, genreKey: String): List<Tile> {
        val g = com.nova.tv.data.Explore.genres.firstOrNull { it.key == genreKey } ?: return emptyList()
        val cacheKey = genreKey(scope, g)
        genreResults[cacheKey]?.let { return it }
        val t = tmdb()
        val movies = ArrayList<Tile>()
        val series = ArrayList<Tile>()
        if (t != null) coroutineScope {
            val mJobs = if (scope != Scope.SERIES && g.movieId != null) (1..6).map { p ->
                async { runCatching { t.discover("movie", g.movieId, p) }.getOrDefault(emptyList()) }
            } else emptyList()
            val sJobs = if (scope != Scope.MOVIES && g.tvId != null) (1..6).map { p ->
                async { runCatching { t.discover("tv", g.tvId, p) }.getOrDefault(emptyList()) }
            } else emptyList()
            mJobs.flatMap { it.await() }.forEach { it2 ->
                matchMovie(it2.id, it2.title, it2.originalTitle, it2.year)?.let { m -> movies += movieTile(m) }
            }
            sJobs.flatMap { it.await() }.forEach { it2 ->
                matchSeries(it2.id, it2.title, it2.originalTitle)?.let { x -> series += seriesTile(x) }
            }
        }
        if (scope != Scope.MOVIES) {
            visibleSeries().filter { it.genre?.let { gs -> g.match.containsMatchIn(gs) } == true }
                .sortedByDescending { it.lastModified }.take(150).forEach { series += seriesTile(it) }
        }
        val result = withContext(Dispatchers.Default) {
            val m = movies.distinctBy { it.key }
            val s = series.distinctBy { it.key }
            if (scope == Scope.ALL) interleave(m, s) else m + s
        }
        genreResults[cacheKey] = result
        return result
    }

    private fun currentYear() = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)

    @Suppress("UNCHECKED_CAST")
    private fun topRatedMovies(n: Int): List<Movie> = vis().extra.getOrPut("topM$n") { computeTopMovies(n) } as List<Movie>

    @Suppress("UNCHECKED_CAST")
    private fun topRatedSeries(n: Int): List<Series> = vis().extra.getOrPut("topS$n") { computeTopSeries(n) } as List<Series>

    private fun computeTopMovies(n: Int): List<Movie> {
        val pool = visibleMovies().filter { (it.rating ?: 0.0) in 5.0..9.6 }
        val recent = pool.filter { (it.year?.toIntOrNull() ?: 0) >= currentYear() - 4 }
        val src = if (recent.size >= n) recent else pool
        return src.sortedWith(compareByDescending<Movie> { it.rating ?: 0.0 }.thenByDescending { it.added })
            .distinctBy { Titles.normalize(it.title) }.take(n)
    }

    private fun computeTopSeries(n: Int): List<Series> {
        val pool = visibleSeries().filter { (it.rating ?: 0.0) in 5.0..9.6 }
        val recent = pool.filter { (it.year?.toIntOrNull() ?: 0) >= currentYear() - 4 }
        val src = if (recent.size >= n) recent else pool
        return src.sortedWith(compareByDescending<Series> { it.rating ?: 0.0 }.thenByDescending { it.lastModified })
            .distinctBy { Titles.normalize(it.title) }.take(n)
    }

    private fun <T> interleave(a: List<T>, b: List<T>): List<T> {
        val out = ArrayList<T>(a.size + b.size)
        for (i in 0 until maxOf(a.size, b.size)) {
            if (i < a.size) out += a[i]
            if (i < b.size) out += b[i]
        }
        return out
    }

    // ============================================================= Tuiles & rangées

    private val week = 7L * 24 * 3600

    fun movieTile(m: Movie, rank: Int? = null): Tile {
        val now = System.currentTimeMillis() / 1000
        val isNew = m.added > 0 && now - m.added < week
        return Tile(
            key = "m${m.id}", kind = Kind.MOVIE, id = m.id, title = m.title, image = m.poster,
            subtitle = m.year, badge = if (isNew) "NOUVEAU" else null, rank = rank,
        )
    }

    fun seriesTile(s: Series, rank: Int? = null): Tile {
        val now = System.currentTimeMillis() / 1000
        val isNew = s.lastModified > 0 && now - s.lastModified < week
        return Tile(
            key = "s${s.id}", kind = Kind.SERIES, id = s.id, title = s.title, image = s.cover,
            subtitle = s.year, badge = if (isNew) "NOUVEAUX ÉPISODES" else null, rank = rank,
        )
    }

    fun channelTile(c: Channel) = Tile(
        key = "c${c.id}", kind = Kind.LIVE, id = c.id, title = c.displayName, image = c.logo,
        badge = c.quality, channel = c,
    )

    private fun historyTile(h: History): Tile {
        val finished = h.kind == Kind.EPISODE && h.progress > 0.94f
        return Tile(
            key = "h${h.kind}${h.id}", kind = if (h.kind == Kind.EPISODE) Kind.EPISODE else h.kind, id = h.id,
            title = h.title, image = h.image,
            subtitle = if (finished) "Épisode suivant" else h.subtitle,
            progress = if (finished) null else h.progress, history = h,
        )
    }

    private fun pendingFavTile(f: Fav): Tile {
        val resolved = resolveTmdb(f.kind, f.id, f.title, f.year)
        return resolved?.copy(badge = "DISPONIBLE") ?: Tile(
            key = "t${f.kind}${f.id}", kind = f.kind, id = f.id, title = f.title,
            image = f.image, subtitle = f.year, badge = "BIENTÔT",
        )
    }

    fun favoriteTiles(scope: Scope): List<Tile> =
        storage.favorites.filter { it.accountId == accId }.mapNotNull { f ->
            when (f.kind) {
                Kind.MOVIE -> if (scope == Scope.SERIES) null else moviesById[f.id]?.let { movieTile(it) }
                Kind.SERIES -> if (scope == Scope.MOVIES) null else seriesById[f.id]?.let { seriesTile(it) }
                Kind.TMDB_MOVIE -> if (scope == Scope.SERIES) null else pendingFavTile(f)
                Kind.TMDB_TV -> if (scope == Scope.MOVIES) null else pendingFavTile(f)
                else -> null
            }
        }.distinctBy { it.key }

    /** Rangées d'une page (Accueil, Films ou Séries), dans l'ordre voulu. */
    fun buildRails(scope: Scope): List<Rail> {
        val rails = ArrayList<Rail>()
        val vm = visibleMovies()
        val vs = visibleSeries()
        val wantM = scope != Scope.SERIES
        val wantS = scope != Scope.MOVIES

        // 1. Tendances de la semaine (TMDB) — Top 10, y compris les titres pas encore disponibles
        val trend = when (scope) {
            Scope.ALL -> interleave(trendMovies.map { tmdbTile(it) }, trendSeries.map { tmdbTile(it) })
            Scope.MOVIES -> trendMovies.map { tmdbTile(it) }
            Scope.SERIES -> trendSeries.map { tmdbTile(it) }
        }.distinctBy { it.key }.take(20).mapIndexed { i, t -> t.copy(rank = i + 1, key = "trend_${t.key}") }
        if (trend.isNotEmpty()) rails += Rail("trend", "Tendances de la semaine", RailStyle.RANK, trend)

        // 2. Les mieux notés (films et séries mélangés sur l'accueil)
        val top = when (scope) {
            Scope.ALL -> interleave(topRatedMovies(10).map { movieTile(it) }, topRatedSeries(10).map { seriesTile(it) }).take(10)
            Scope.MOVIES -> topRatedMovies(10).map { movieTile(it) }
            Scope.SERIES -> topRatedSeries(10).map { seriesTile(it) }
        }.mapIndexed { i, t -> t.copy(rank = i + 1, key = "top_${t.key}") }
        if (top.isNotEmpty()) rails += Rail("top", "Les mieux notés", RailStyle.RANK, top)

        if (scope == Scope.MOVIES && nowPlaying.isNotEmpty()) {
            rails += Rail(
                "cinema", "Actuellement au cinéma", RailStyle.POSTER,
                nowPlaying.map { tmdbTile(it) }.distinctBy { it.key }.map { it.copy(key = "cine_${it.key}") },
            )
        }

        // 3. Reprendre la lecture
        val resume = continueWatching().filter {
            when (scope) {
                Scope.ALL -> true
                Scope.MOVIES -> it.kind == Kind.MOVIE
                Scope.SERIES -> it.kind == Kind.EPISODE
            }
        }
        if (resume.isNotEmpty()) {
            rails += Rail("resume", "Reprendre la lecture", RailStyle.LANDSCAPE, resume.map { historyTile(it) })
        }

        // 4. Favoris
        val favs = favoriteTiles(scope)
        if (favs.isNotEmpty()) rails += Rail("favs", "Favoris", RailStyle.POSTER, favs)

        // 5. Explorer : sagas, genres, années
        if (scope == Scope.MOVIES) sagaRail()?.let { rails += it }
        if (tmdb() != null || scope != Scope.MOVIES) rails += genreRail(scope)
        if (scope != Scope.ALL) yearRail(scope)?.let { rails += it }

        // 5. Nouveautés
        if (wantM && vm.isNotEmpty()) {
            rails += Rail(
                "recent_m", "Films récemment ajoutés", RailStyle.POSTER,
                vis().moviesByAdded.take(24).map { movieTile(it) },
                SeeAll(MainTab.MOVIES, Special.RECENT),
            )
        }
        if (wantS && vs.isNotEmpty()) {
            rails += Rail(
                "recent_s", "Séries mises à jour", RailStyle.POSTER,
                vis().seriesByModified.take(24).map { seriesTile(it) },
                SeeAll(MainTab.SERIES, Special.RECENT),
            )
        }
        if (scope == Scope.ALL) {
            val liveFav = favorites(Kind.LIVE).mapNotNull { channelsById[it.id] }
            val liveRecent = history(Kind.LIVE).mapNotNull { channelsById[it.id] }
            val liveRow = (liveFav + liveRecent).distinctBy { it.id }.take(20)
            if (liveRow.isNotEmpty()) rails += Rail("live", "Vos chaînes", RailStyle.CHANNEL, liveRow.map { channelTile(it) })
        }

        // 6. Catégories
        val catLimit = if (scope == Scope.ALL) 4 else 40
        if (wantM) {
            val byCat = vis().moviesByCat
            categoriesOf(ContentType.MOVIE).filter { (byCat[it.id]?.size ?: 0) >= 4 }.take(catLimit).forEach { cat ->
                rails += Rail(
                    "mc_${cat.id}", cat.name, RailStyle.POSTER,
                    byCat[cat.id].orEmpty().take(20).map { movieTile(it) },
                    SeeAll(MainTab.MOVIES, cat.id),
                )
            }
        }
        if (wantS) {
            val byCat = vis().seriesByCat
            categoriesOf(ContentType.SERIES).filter { (byCat[it.id]?.size ?: 0) >= 4 }.take(if (scope == Scope.ALL) 3 else 40).forEach { cat ->
                rails += Rail(
                    "sc_${cat.id}", cat.name, RailStyle.POSTER,
                    byCat[cat.id].orEmpty().take(20).map { seriesTile(it) },
                    SeeAll(MainTab.SERIES, cat.id),
                )
            }
        }
        return rails
    }

    // ============================================================= Guide TV

    fun ensureEpg(ch: Channel, full: Boolean = false) {
        val c = client ?: return
        val now = System.currentTimeMillis()
        if (ch.id in epgLoading) return
        val t = epgTime[ch.id]
        val fresh = t != null && now - t < 20 * 60 * 1000 && (epg[ch.id]?.lastOrNull()?.end ?: now) > now + 30 * 60 * 1000
        val fullOk = !full || ch.id in epgFull
        if (fresh && fullOk) return
        if (t != null && now - t < 2 * 60 * 1000 && epg[ch.id].isNullOrEmpty() && fullOk) return
        epgLoading.add(ch.id)
        viewModelScope.launch {
            try {
                epgSem.withPermit {
                    val list = if (full) c.fullEpg(ch.id).ifEmpty { c.shortEpg(ch.id, 20) } else c.shortEpg(ch.id, 12)
                    epg[ch.id] = list
                    if (full) epgFull.add(ch.id)
                }
            } catch (e: Exception) {
                if (epg[ch.id] == null) epg[ch.id] = emptyList()
            } finally {
                epgTime[ch.id] = System.currentTimeMillis()
                epgLoading.remove(ch.id)
            }
        }
    }

    fun nowPlaying(chId: Int, now: Long): EpgProgram? = epg[chId]?.firstOrNull { it.isNow(now) }
    fun nextProgram(chId: Int, now: Long): EpgProgram? = epg[chId]?.firstOrNull { it.start >= now }

    // ============================================================= Lecture

    private fun liveItem(ch: Channel): PlayItem? {
        val c = client ?: return null
        return PlayItem(
            kind = Kind.LIVE, id = ch.id, url = c.liveUrl(ch, storage.liveFormat),
            title = ch.displayName, image = ch.logo, channel = ch,
        )
    }

    // ------------------------------------------------------------- Une seule lecture par abonnement

    /** Lecture en attente de confirmation (abonnement déjà utilisé ailleurs). */
    var busyWarning by mutableStateOf<Route.Player?>(null)
    private var lastPlayEnd = 0L

    fun onPlayerClosed() {
        lastPlayEnd = System.currentTimeMillis()
    }

    /**
     * Avant de lancer une lecture, on demande au fournisseur combien de connexions sont ouvertes.
     * Si l'abonnement est déjà utilisé sur un autre appareil, on prévient au lieu de risquer une suspension.
     */
    private fun guardedPlay(route: Route.Player) {
        val c = client
        val recentlyHere = System.currentTimeMillis() - lastPlayEnd < 90_000
        if (c !is XtreamClient || recentlyHere) {
            navigate(route); return
        }
        viewModelScope.launch {
            val inf = kotlinx.coroutines.withTimeoutOrNull(2500) { runCatching { c.login() }.getOrNull() }
            val max = inf?.maxConnections ?: 0
            val active = inf?.activeConnections ?: 0
            if (inf != null && max > 0 && active >= max) busyWarning = route else navigate(route)
        }
    }

    fun confirmBusyPlay() {
        busyWarning?.let { navigate(it) }
        busyWarning = null
    }

    fun liveUrl(ch: Channel): String? = client?.liveUrl(ch, storage.liveFormat)

    fun playChannel(ch: Channel, list: List<Channel>) {
        val items = list.ifEmpty { listOf(ch) }.mapNotNull { liveItem(it) }
        val idx = items.indexOfFirst { it.id == ch.id }.coerceAtLeast(0)
        if (items.isEmpty()) return
        guardedPlay(Route.Player(PlaySession(items, idx)))
    }

    fun playCatchup(ch: Channel, p: EpgProgram) {
        val c = client ?: return
        val item = PlayItem(
            kind = Kind.MOVIE, id = -ch.id, url = c.catchupUrl(ch, p), title = p.title,
            subtitle = "Replay · ${ch.displayName}", image = ch.logo, catchup = p,
        )
        guardedPlay(Route.Player(PlaySession(listOf(item), 0)))
    }

    /** Question "Reprendre ou recommencer ?" en attente. */
    data class ResumeAsk(val title: String, val position: Long, val duration: Long, val resume: Route.Player, val start: Route.Player)

    var resumeAsk by mutableStateOf<ResumeAsk?>(null)

    fun answerResume(fromStart: Boolean) {
        val a = resumeAsk ?: return
        resumeAsk = null
        guardedPlay(if (fromStart) a.start else a.resume)
    }

    private fun playOrAsk(session: PlaySession, title: String, ask: Boolean, duration: Long) {
        if (ask && session.startPosition > 0) {
            resumeAsk = ResumeAsk(
                title, session.startPosition, duration,
                Route.Player(session), Route.Player(session.copy(startPosition = 0)),
            )
        } else guardedPlay(Route.Player(session))
    }

    fun playMovie(m: Movie, fromStart: Boolean = false, ask: Boolean = true) {
        val c = client ?: return
        val d = cachedDetails(Kind.MOVIE, m.id)
        val item = PlayItem(
            kind = Kind.MOVIE, id = m.id, url = c.movieUrl(m), title = m.title,
            subtitle = listOfNotNull(m.year, d?.genres?.firstOrNull()).joinToString(" · "),
            image = d?.backdrop ?: m.poster, ext = m.ext,
        )
        val h = if (fromStart) null else resumeOf(Kind.MOVIE, m.id)?.takeIf { it.progress < 0.95f }
        playOrAsk(PlaySession(listOf(item), 0, h?.position ?: 0L), m.title, ask, h?.duration ?: 0L)
    }

    fun playEpisode(s: Series, content: SeriesContent, ep: Episode, fromStart: Boolean = false, ask: Boolean = true) {
        val c = client ?: return
        val backdrop = cachedDetails(Kind.SERIES, s.id)?.backdrop
        val all = content.all
        val items = all.map { e ->
            PlayItem(
                kind = Kind.EPISODE, id = e.id, url = c.episodeUrl(e.id, e.ext), title = s.title,
                subtitle = "S${e.season} · É${e.number} · ${cachedEpisodeMeta(s.id, e.season)?.get(e.number)?.name?.takeIf { e.title.startsWith("Épisode") } ?: e.title}",
                image = e.image ?: cachedEpisodeMeta(s.id, e.season)?.get(e.number)?.still ?: backdrop ?: s.cover,
                seriesId = s.id, ext = e.ext,
                plot = cachedEpisodeMeta(s.id, e.season)?.get(e.number)?.overview?.takeIf { it.isNotBlank() } ?: e.plot,
            )
        }
        val idx = items.indexOfFirst { it.id == ep.id }.coerceAtLeast(0)
        val h = if (fromStart) null else resumeOf(Kind.EPISODE, ep.id)?.takeIf { it.progress < 0.95f }
        if (items.isEmpty()) return
        playOrAsk(PlaySession(items, idx, h?.position ?: 0L), "${s.title} · S${ep.season} É${ep.number}", ask, h?.duration ?: 0L)
    }

    /** Lance la reprise depuis une tuile "Reprendre la lecture". */
    fun resume(h: History) {
        when (h.kind) {
            Kind.MOVIE -> moviesById[h.id]?.let { playMovie(it) }
            Kind.LIVE -> channelsById[h.id]?.let { ch -> playChannel(ch, channels.filter { it.categoryId == ch.categoryId }) }
            Kind.EPISODE -> {
                val s = seriesById[h.seriesId] ?: return
                viewModelScope.launch {
                    val content = runCatching { seriesContent(s) }.getOrNull() ?: return@launch
                    val all = content.all
                    val idx = all.indexOfFirst { it.id == h.id }
                    if (idx < 0) {
                        navigate(Route.SeriesDetail(s.id)); return@launch
                    }
                    val target = if (h.progress > 0.94f) all.getOrNull(idx + 1) else all[idx]
                    if (target == null) navigate(Route.SeriesDetail(s.id))
                    else playEpisode(s, content, target, fromStart = target.id != h.id)
                }
            }
        }
    }

    fun saveProgress(item: PlayItem, position: Long, duration: Long) {
        if (item.catchup != null) return
        if (item.kind == Kind.LIVE) {
            storage.saveHistory(
                History(accId, Kind.LIVE, item.id, item.title, image = item.image, updatedAt = System.currentTimeMillis())
            )
            return
        }
        if (duration <= 0 || position < 5000) return
        storage.saveHistory(
            History(
                accountId = accId, kind = item.kind, id = item.id, title = item.title, subtitle = item.subtitle,
                image = item.image, seriesId = item.seriesId, ext = item.ext,
                position = position, duration = duration, updatedAt = System.currentTimeMillis(),
            )
        )
    }

    // ============================================================= Recherche

    data class SearchResult(val movies: List<Movie>, val series: List<Series>, val channels: List<Channel>)

    suspend fun search(query: String): SearchResult = withContext(Dispatchers.Default) {
        val q = Titles.normalize(query)
        if (q.length < 2) return@withContext SearchResult(emptyList(), emptyList(), emptyList())
        val v = vis()
        fun <T> find(items: List<T>, norm: Array<String>, rank: (T) -> Long, limit: Int): List<T> {
            val starts = ArrayList<Int>()
            val contains = ArrayList<Int>()
            for (i in norm.indices) {
                val n = norm[i]
                if (n.startsWith(q)) starts += i else if (n.contains(q)) contains += i
            }
            val pick = starts.sortedByDescending { rank(items[it]) } + contains.sortedByDescending { rank(items[it]) }
            return pick.take(limit).map { items[it] }
        }
        SearchResult(
            find(v.movies, v.movieNorm, { it.added }, 60),
            find(v.series, v.seriesNorm, { it.lastModified }, 60),
            find(v.channels, v.channelNorm, { 0L }, 60),
        )
    }
}
