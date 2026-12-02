package com.potflix.presentation.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.potflix.domain.model.Category
import com.potflix.domain.model.Movie
import com.potflix.domain.repository.MovieRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import com.potflix.data.repository.WatchlistRepository
import com.potflix.data.local.entity.LocalMovieEntity
import com.potflix.data.local.entity.toLocalMovieEntity

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repository: MovieRepository,
    private val watchlistRepository: WatchlistRepository,
    private val application: android.app.Application,
    private val db: com.potflix.data.local.PotFlixDatabase,
    private val movieDao: com.potflix.data.local.dao.MovieDao,
    private val communityCorrections: com.potflix.data.remote.CommunityCorrections,
    private val firebaseSyncManager: com.potflix.data.remote.FirebaseSyncManager,
    private val cloudRestore: com.potflix.data.repository.CloudRestore
) : ViewModel() {

    /** Newer release found by the automatic daily check (shown as a dialog on Home). */
    private val _updateAvailable = MutableStateFlow<com.potflix.presentation.settings.AppUpdate?>(null)
    val updateAvailable = _updateAvailable.asStateFlow()

    fun dismissUpdate() {
        _updateAvailable.value = null
    }

    private fun checkForUpdateDaily() {
        val prefs = application.getSharedPreferences("potflix_prefs", android.content.Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("last_update_check", 0L) < 24 * 60 * 60 * 1000L) return
        viewModelScope.launch {
            val update = com.potflix.util.UpdateChecker.check()
            prefs.edit().putLong("last_update_check", now).apply()
            if (update != null) _updateAvailable.value = update
        }
    }

    /** Old email/password users get asked to move to Google sign-in. */
    private val _needsGoogleMigration = MutableStateFlow(firebaseSyncManager.needsGoogleMigration)
    val needsGoogleMigration = _needsGoogleMigration.asStateFlow()

    fun refreshMigrationState() {
        _needsGoogleMigration.value = firebaseSyncManager.needsGoogleMigration
    }

    fun dismissGoogleMigration() {
        _needsGoogleMigration.value = false
    }

    fun migrateToGoogle(activityContext: android.content.Context) {
        viewModelScope.launch {
            val token = com.potflix.util.GoogleSignInHelper.getIdToken(activityContext)
            token.onSuccess { idToken ->
                firebaseSyncManager.signInWithGoogle(idToken)
                    .onSuccess {
                        try { cloudRestore.restore() } catch (e: Exception) { /* not fatal */ }
                        _needsGoogleMigration.value = false
                        _toastMessage.value = "Your account now uses Google sign-in"
                    }
                    .onFailure { _toastMessage.value = it.localizedMessage ?: "Google sign-in failed" }
            }.onFailure {
                if (it !is com.potflix.util.GoogleSignInHelper.CancelledException) {
                    _toastMessage.value = it.localizedMessage ?: "Google sign-in failed"
                }
            }
        }
    }

    private val _categories = MutableStateFlow<List<Category>>(emptyList())
    val categories = _categories.asStateFlow()

    private val _trendingMovies = MutableStateFlow<List<Movie>>(emptyList())
    val trendingMovies = _trendingMovies.asStateFlow()

    private val _categoryMovies = MutableStateFlow<Map<String, List<Movie>>>(emptyMap())
    val categoryMovies = _categoryMovies.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading = _isLoading.asStateFlow()
    
    private val _isHeroInWatchlist = MutableStateFlow(false)
    val isHeroInWatchlist = _isHeroInWatchlist.asStateFlow()

    /** Watchlist URLs, so every slide of the trending slideshow shows its own My List state. */
    val watchlistUrls = watchlistRepository.getWatchlist()
        .map { list -> list.map { it.url }.toSet() }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000), emptySet())

    fun toggleWatchlist(movie: com.potflix.domain.model.Movie) {
        viewModelScope.launch {
            val entity = movie.toLocalMovieEntity()
            if (movie.url in watchlistUrls.value) watchlistRepository.removeFromWatchlist(entity)
            else watchlistRepository.addToWatchlist(entity)
        }
    }
    
    val isSyncing = MutableStateFlow(false)
    val syncProgress = MutableStateFlow("Syncing Database...")
    /** Banner title, 0-100 progress (null = unknown), and a short "done" message afterwards. */
    val syncTitle = MutableStateFlow("Updating your library")
    val syncPercent = MutableStateFlow<Float?>(null)
    val syncDoneMessage = MutableStateFlow<String?>(null)
    private var manualRunning = false
    private var circleRunning = false

    private fun publishSyncState() {
        isSyncing.value = manualRunning || circleRunning
    }

    private fun flashSyncDone(message: String) {
        syncDoneMessage.value = message
        viewModelScope.launch {
            kotlinx.coroutines.delay(4000)
            if (syncDoneMessage.value == message) syncDoneMessage.value = null
        }
    }
    private var reloadedForQuickStart = false
    private var reloadedAfterCircle = false

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage = _toastMessage.asStateFlow()

    val watchHistory = repository.getWatchHistoryFlow()

    fun clearToastMessage() {
        _toastMessage.value = null
    }

    fun toggleHeroWatchlist() {
        val heroMovie = _trendingMovies.value.firstOrNull() ?: return
        viewModelScope.launch {
            val entity = heroMovie.toLocalMovieEntity()
            if (_isHeroInWatchlist.value) {
                watchlistRepository.removeFromWatchlist(entity)
            } else {
                watchlistRepository.addToWatchlist(entity)
            }
        }
    }

        init {
        val prefs = application.getSharedPreferences("potflix_prefs", android.content.Context.MODE_PRIVATE)
        val lastSync = prefs.getLong("last_sync_time", 0L)
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastSync > 24 * 60 * 60 * 1000L && lastSync != 0L) {
            _toastMessage.value = "It's been 24 hours. Consider manually syncing the database in Settings!"
        }
        
        loadHomeData()
        checkForUpdateDaily()
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try { cloudRestore.restore() } catch (e: Exception) { /* offline or guest */ }
            repository.repairWatchHistory()
            // Cheap library fixes for existing installs + community TMDB fixes (throttled).
            val cleaned = com.potflix.worker.LibraryMaintenance.cleanNumberedTitles(db, movieDao)
            com.potflix.worker.DhakaFlixSync.fixCategories(movieDao)
            val applied = try { communityCorrections.pullAndApply() } catch (e: Exception) { 0 }
            if (cleaned > 0 || applied > 0) loadHomeData()
        }

        // Circle FTP catalog: refreshed automatically in the background (the worker skips it if
        // it ran in the last 12 hours or Circle isn't reachable), rows reload when it finishes.
        androidx.work.WorkManager.getInstance(application).enqueueUniqueWork(
            "CircleSync",
            androidx.work.ExistingWorkPolicy.KEEP,
            androidx.work.OneTimeWorkRequestBuilder<com.potflix.worker.SyncWorker>()
                .setInputData(androidx.work.workDataOf("circleOnly" to true, "isInitialLoad" to false))
                .build()
        )
        androidx.work.WorkManager.getInstance(application)
            .getWorkInfosForUniqueWorkLiveData("CircleSync")
            .observeForever { infos ->
                val info = infos?.firstOrNull() ?: return@observeForever
                // Only show the banner when it's really importing (a skipped run reports nothing)
                val msg = info.progress.getString("progress_msg")
                val running = info.state == androidx.work.WorkInfo.State.RUNNING && msg != null
                if (running) {
                    syncTitle.value = "Adding Circle FTP titles"
                    syncProgress.value = msg!!
                    syncPercent.value = info.progress.getFloat("progress_pct", -1f).takeIf { it >= 0f }
                }
                val wasRunning = circleRunning
                circleRunning = running
                publishSyncState()
                if (info.state == androidx.work.WorkInfo.State.SUCCEEDED && !reloadedAfterCircle) {
                    reloadedAfterCircle = true
                    loadHomeData()
                    if (wasRunning) flashSyncDone("Circle FTP titles added to your library")
                }
            }

        androidx.work.WorkManager.getInstance(application)
            .getWorkInfosForUniqueWorkLiveData("ManualSync")
            .observeForever { workInfos ->
                if (workInfos.isNullOrEmpty()) return@observeForever
                val workInfo = workInfos[0]
                
                val currentlySyncing = workInfo.state == androidx.work.WorkInfo.State.RUNNING || 
                                       workInfo.state == androidx.work.WorkInfo.State.ENQUEUED
                                       
                val wasSyncing = manualRunning
                manualRunning = currentlySyncing
                if (currentlySyncing) {
                    syncTitle.value = "Updating your library"
                    if (workInfo.state == androidx.work.WorkInfo.State.ENQUEUED) syncProgress.value = "Starting…"
                }
                publishSyncState()

                if (workInfo.state == androidx.work.WorkInfo.State.RUNNING) {
                    workInfo.progress.getString("progress_msg")?.let { syncProgress.value = it }
                    syncPercent.value = workInfo.progress.getFloat("progress_pct", -1f).takeIf { it >= 0f }
                    // Background import: show the quick-start titles as soon as they exist.
                    val quickReady = workInfo.progress.getBoolean(com.potflix.worker.SyncWorker.KEY_QUICK_READY, false)
                    if (quickReady && !reloadedForQuickStart) {
                        reloadedForQuickStart = true
                        loadHomeData()
                    }
                }

                if (wasSyncing && !currentlySyncing) {
                    // Sync just finished, reload data
                    flashSyncDone(if (workInfo.state == androidx.work.WorkInfo.State.FAILED) "Library update failed. Try Sync in Settings." else "Library is up to date")
                    loadHomeData()
                    viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { repository.repairWatchHistory() }
                }
            }
    }

    private var loadDataJob: kotlinx.coroutines.Job? = null
    private var heroWatchlistJob: kotlinx.coroutines.Job? = null

    fun refresh() {
        loadHomeData()
    }

    fun removeFromWatchHistory(movie: Movie) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            repository.removeFromWatchHistory(movie.url)
        }
    }

    private fun loadHomeData() {
        loadDataJob?.cancel()
        loadDataJob = viewModelScope.launch {
            _isLoading.value = true
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    // 1. Get Trending Banner (Top 10 mixed movies/series)
                    val trendingRes = repository.getTrendingSuggestions("all")
                    val top10 = trendingRes.getOrDefault(emptyList()).take(10)
                    _trendingMovies.value = top10
                    // Title logo artwork for each slide (cached; text stays when there's none)
                    viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        val withLogos = top10.map { m ->
                            val id = m.tmdbId
                            if (id != null && m.logoUrl == null) m.copy(logoUrl = repository.getLogoUrl(id, if (m.type == "tv") "tv" else "movie")) else m
                        }
                        // keep any enrichment that happened meanwhile, just add the logos
                        val current = _trendingMovies.value
                        _trendingMovies.value = current.map { c -> withLogos.firstOrNull { it.url == c.url }?.logoUrl?.let { c.copy(logoUrl = it) } ?: c }
                    }
                    
                    val hero = top10.firstOrNull()
                    if (hero != null) {
                        heroWatchlistJob?.cancel()
                        heroWatchlistJob = viewModelScope.launch {
                            watchlistRepository.isInWatchlist(hero.url).collectLatest { inWatchlist ->
                                _isHeroInWatchlist.value = inWatchlist
                            }
                        }
                        // Enrich hero poster/backdrop if missing
                        if (hero.backdrop == null || hero.poster == null) {
                            repository.getMovieDetails(hero).onSuccess { detailedHero ->
                                val currentList = _trendingMovies.value.toMutableList()
                                if (currentList.isNotEmpty()) {
                                    currentList[0] = detailedHero
                                    _trendingMovies.value = currentList
                                }
                            }
                        }
                    }

                    // 2. Load all actual categories from the database off the main thread
                    repository.getCategories().onSuccess { dbCategories ->
                        val dynamicCategories = mutableListOf<Category>()
                        val dynamicCategoryMovies = mutableMapOf<String, List<Movie>>()
                        
                        dbCategories.forEach { category ->
                            repository.getLatestMovies(category.id).onSuccess { moviesInCat ->
                                if (moviesInCat.isNotEmpty()) {
                                    dynamicCategories.add(category)
                                    dynamicCategoryMovies[category.id] = moviesInCat.take(15)
                                }
                            }
                        }
                        
                        _categories.value = dynamicCategories
                        _categoryMovies.value = dynamicCategoryMovies
                    }
                }
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException) {
                    android.util.Log.e("HomeViewModel", "Error loading home data", e)
                }
            } finally {
                kotlinx.coroutines.delay(500)
                _isLoading.value = false
            }
        }
    }
}
