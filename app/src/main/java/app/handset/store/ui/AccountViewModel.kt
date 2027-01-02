package app.handset.store.ui

import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.Serializable
import app.handset.store.data.repo.EasyAccount
import app.handset.store.data.repo.LoginVault
import app.handset.store.data.repo.SavedLogin
import app.handset.store.data.repo.Notices
import app.handset.store.data.remote.Notice
import app.handset.store.data.remote.DevPanel
import app.handset.store.data.remote.Crowd
import app.handset.store.BuildConfig
import android.os.SystemClock
import app.handset.store.ui.screens.shrinkPicture
import android.net.Uri
import app.handset.store.data.remote.friendlyError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.coroutines.ensureActive
import app.handset.store.data.remote.RequestComment
import app.handset.store.data.repo.phoneId
import app.handset.store.data.remote.CommunityRequest
import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.handset.store.data.cards.ShareCard
import app.handset.store.data.cards.ShareCards
import app.handset.store.data.remote.ApiException
import app.handset.store.data.remote.CommunityPost
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.repo.CommunityLists
import app.handset.store.data.repo.NewsBoard
import app.handset.store.data.remote.MyRequests
import app.handset.store.data.remote.PageDetails
import app.handset.store.data.remote.Profile
import app.handset.store.data.remote.Session
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

data class AccountUiState(
    val username: String = "",
    val profile: Profile? = null,
    val posts: List<CommunityPost> = emptyList(),
    /** Cards created or saved on this phone. */
    val localCards: List<ShareCard> = emptyList(),
    val openCard: ShareCard? = null,
    val requests: List<CommunityRequest> = emptyList(),
    val mine: MyRequests = MyRequests(),
    val loading: Boolean = false,
    val communityError: String = "",
    /** Shown once after sign-up or recovery. */
    val newLogin: SavedLogin? = null,
    /** The sign-in details kept on this phone, for accounts made here. */
    val savedLogin: SavedLogin? = null,
    /** True until someone without an account has been asked once whether they want one. */
    val offerAccount: Boolean = false,
    val busy: Boolean = false,
    val message: String = "",
    /** Why the last sign-in did not work. Kept apart from [message], which the app shows as a toast and clears. */
    val authError: String = "",
    /** What everyone has said about apps. Null until it has been read, or when the server does not have it. */
    val crowd: Crowd? = null,
    /** What this phone wrote, by app. */
    val myReviews: Map<String, MyReview> = emptyMap(),
    /** Apps voted for without an account. */
    val phoneVotes: Set<String> = emptySet(),
    val notices: List<Notice> = emptyList(),
) {
    val signedIn: Boolean get() = username.isNotBlank()
    val votes: Set<String> get() = if (signedIn) profile?.votes.orEmpty().toSet() else phoneVotes
}

/** Kept on the phone, so the page can show it at once and change it later. */
@Serializable
data class MyReview(val stars: Int, val body: String = "")

/** How long this person's own votes, likes and profile are trusted before the server is asked again. */
private const val OWN_THINGS_MS = 24 * 60 * 60_000L

/** Optional account, community posts and share cards. Nothing else in the app depends on it. */
class AccountViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("handset_account", Context.MODE_PRIVATE)
    private val cardList = ListSerializer(ShareCard.serializer())
    private val reviewMap = MapSerializer(String.serializer(), MyReview.serializer())
    private val myNotices = Notices(application)
    private var token: String = prefs.getString("token", "").orEmpty()

    private val _state = MutableStateFlow(
        AccountUiState(
            username = prefs.getString("username", "").orEmpty(),
            localCards = runCatching {
                Json.decodeFromString(cardList, prefs.getString("cards", "[]").orEmpty())
            }.getOrDefault(emptyList()),
            myReviews = runCatching {
                Json.decodeFromString(reviewMap, prefs.getString("reviews", "{}").orEmpty())
            }.getOrDefault(emptyMap()),
            phoneVotes = prefs.getStringSet("app_votes", emptySet()).orEmpty().toSet(),
            offerAccount = HandsetApi.configured && token.isBlank() && !prefs.getBoolean("offered", false),
        ),
    )
    val state = _state.asStateFlow()

    private val vault = LoginVault(application)

    init {
        viewModelScope.launch {
            val login = withContext(Dispatchers.IO) { vault.read() }
            _state.update { it.copy(savedLogin = it.savedLogin ?: login) }
        }
    }

    /** A random id for this phone, so signed-out votes and reports count once. */
    private val device: String = prefs.phoneId()
    private var communityJob: Job? = null
    private val voting = mutableSetOf<Long>()
    private val liking = mutableSetOf<Long>()

    /** The last lists the server sent, so the page has something to show before it answers. */
    private val saved = application.getSharedPreferences("handset_community", Context.MODE_PRIVATE)
    private val postList = ListSerializer(CommunityPost.serializer())
    private val requestList = ListSerializer(CommunityRequest.serializer())
    private var communityAt = 0L
    private val newsBoard = NewsBoard.get(application)

    private fun mineKey() = "mine:${_state.value.username}"

    private fun profileKey() = "profile:${_state.value.username}"

    // When this account's lists last came from the server or were changed here. Older public copies are ignored.
    private fun touchedKey() = "touched:${_state.value.username}"

    private fun fullKey() = "full:${_state.value.username}"

    private fun touched() = saved.edit().putLong(touchedKey(), System.currentTimeMillis()).apply()

    private fun showProfile(profile: Profile) {
        _state.update { it.copy(profile = profile) }
        keep(profileKey(), ListSerializer(Profile.serializer()), listOf(profile))
    }

    private fun showMine(mine: MyRequests) {
        _state.update { it.copy(mine = mine) }
        keep(mineKey(), ListSerializer(MyRequests.serializer()), listOf(mine))
        // The background check says when one of these is listed.
        prefs.edit()
            .putStringSet("sent", mine.submitted.map { it.id.toString() }.toSet())
            .putStringSet("voted", mine.voted.map { it.id.toString() }.toSet())
            .apply()
    }

    private fun remember(key: String, id: Long, keep: Boolean) {
        val ids = prefs.getStringSet(key, emptySet()).orEmpty()
        prefs.edit().putStringSet(key, if (keep) ids + id.toString() else ids - id.toString()).apply()
    }
    private val seenComments = mutableMapOf<Long, List<RequestComment>>()

    // "Voted" and "liked" differ per account, so each keeps its own copy.
    private fun postsKey() = "posts:${_state.value.username}"

    private fun requestsKey() = "requests:${_state.value.username}"

    private fun <T> keep(key: String, serializer: KSerializer<List<T>>, list: List<T>) =
        saved.edit().putString(key, Json.encodeToString(serializer, list)).apply()

    private fun <T> kept(key: String, serializer: KSerializer<List<T>>): List<T> =
        runCatching { Json.decodeFromString(serializer, saved.getString(key, "[]").orEmpty()) }.getOrDefault(emptyList())

    /** Puts the saved lists on screen. Votes and likes are read from them, so other loading waits for it. */
    private val restored: Job = viewModelScope.launch {
        val (posts, requests) = withContext(Dispatchers.IO) {
            kept(postsKey(), postList) to kept(requestsKey(), requestList)
        }
        val mine = kept(mineKey(), ListSerializer(MyRequests.serializer())).firstOrNull()
        val profile = kept(profileKey(), ListSerializer(Profile.serializer())).firstOrNull()
        _state.update {
            it.copy(
                posts = it.posts.ifEmpty { posts },
                requests = it.requests.ifEmpty { requests },
                mine = if (it.mine == MyRequests() && mine != null) mine else it.mine,
                profile = it.profile ?: profile,
            )
        }
        visitCommunity()
    }

    private fun action(success: String = "", block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = "") }
            runCatching { block() }
                .onSuccess { _state.update { it.copy(busy = false, message = success.ifBlank { it.message }) } }
                .onFailure { error ->
                    if (error is ApiException && error.status == 401 && token.isNotBlank()) forgetSession()
                    _state.update { it.copy(busy = false, message = friendlyError(error, "Something went wrong")) }
                }
        }
    }

    suspend fun loadPost(id: Long): CommunityPost = HandsetApi.post(token, id)

    suspend fun uploadPicture(webp: ByteArray): String = HandsetApi.uploadPicture(token, webp)

    fun seenComments(requestId: Long): List<RequestComment>? = seenComments[requestId]

    suspend fun comments(requestId: Long): List<RequestComment> =
        HandsetApi.comments(requestId).also { seenComments[requestId] = it }

    suspend fun addComment(requestId: Long, text: String) = HandsetApi.addComment(token, requestId, text)

    suspend fun deleteComment(id: Long) = HandsetApi.deleteComment(token, id)

    suspend fun savePost(id: Long?, title: String, body: String, appIds: List<String>) {
        val status = HandsetApi.savePost(token, id, title, body, appIds)
        say(if (status == "approved") "Published" else "Sent. It shows up once it has been checked.")
        loadCommunity()
    }

    private suspend fun adopt(session: Session) {
        token = session.token
        // Someone who has had an account knows about them, so the offer is not made after signing out.
        prefs.edit().putString("token", session.token).putString("username", session.username).putBoolean("offered", true).apply()
        _state.update { it.copy(username = session.username, offerAccount = false) }
        // The server moved this phone's votes to the account.
        prefs.edit().remove("app_votes").apply()
        _state.update { it.copy(phoneVotes = emptySet()) }
        // Brings the profile too. "Voted" follows the account.
        loadCommunity()
    }

    private fun forgetSession() {
        token = ""
        saved.edit().remove(profileKey()).remove(mineKey()).remove(fullKey()).apply()
        prefs.edit().remove("token").remove("username").remove("sent").remove("voted").putBoolean("offered", true).apply()
        _state.update { it.copy(username = "", profile = null, mine = MyRequests()) }
        loadCommunity()
    }

    private fun signIn(password: String, block: suspend () -> Session) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, authError = "") }
            runCatching {
                val session = block()
                keepLogin(session, password)
                adopt(session)
            }
                .onFailure { error -> _state.update { it.copy(authError = friendlyError(error, "Couldn't reach the server")) } }
            _state.update { it.copy(busy = false) }
        }
    }

    /** Keeps what was made on this phone. Signing in to an account from elsewhere keeps nothing. */
    private suspend fun keepLogin(session: Session, password: String) {
        val isNew = session.recoveryKey.isNotBlank()
        val before = _state.value.savedLogin?.takeIf { it.username == session.username }
        if (!isNew && (before == null || before.password == password)) return
        val login = SavedLogin(session.username, password, session.recoveryKey.ifBlank { before?.recoveryKey.orEmpty() })
        val kept = withContext(Dispatchers.IO) { vault.keep(login) }
        _state.update { it.copy(savedLogin = login.takeIf { kept }, newLogin = login.takeIf { isNew }) }
    }

    fun loginShown() = _state.update { it.copy(newLogin = null) }

    fun signInSaved() {
        _state.value.savedLogin?.let { login(it.username, it.password) }
    }

    fun offerAnswered() {
        prefs.edit().putBoolean("offered", true).apply()
        _state.update { it.copy(offerAccount = false) }
    }

    fun clearAuthError() = _state.update { it.copy(authError = "") }

    /** A [suggested] name that is taken is swapped for another one, since the person did not pick it. */
    fun register(username: String, password: String, suggested: Boolean = false) = signIn(password) {
        try {
            HandsetApi.register(username, password, device)
        } catch (error: ApiException) {
            if (!suggested || error.status != 409) throw error
            HandsetApi.register(EasyAccount.username(longer = true), password, device)
        }
    }

    fun login(username: String, password: String) = signIn(password) { HandsetApi.login(username, password, device) }

    fun recover(username: String, key: String, password: String) =
        signIn(password) { HandsetApi.recover(username, key, password, device) }

    /** The sign-in details stay, so coming back takes one tap, unless [forget] is set. */
    fun logout(forget: Boolean = false) = action {
        if (forget) {
            withContext(Dispatchers.IO) { vault.forget() }
            _state.update { it.copy(savedLogin = null) }
        }
        runCatching { HandsetApi.logout(token) }
        forgetSession()
    }

    fun submitApp(
        name: String,
        url: String,
        pkg: String,
        category: String,
        note: String,
        description: String,
        screenshots: List<String>,
        icon: String,
        pickedIcon: Uri?,
        pictures: List<Uri>,
        /** They made it, so it goes to their developer panel too. */
        mine: Boolean,
        /** With the number the server gave it. */
        onSent: (Long) -> Unit,
    ) = action {
        suspend fun upload(uri: Uri, longest: Int): String {
            val webp = withContext(Dispatchers.IO) { shrinkPicture(getApplication(), uri, longest) }
            return HandsetApi.uploadShot(device, checkNotNull(webp) { "That picture can't be read" })
        }
        val shownIcon = pickedIcon?.let { upload(it, 512) } ?: icon
        val uploaded = pictures.map { upload(it, 1600) }
        val id = HandsetApi.submitApp(token, device, name, url, pkg, category, note, description, screenshots + uploaded, shownIcon)
        // So this phone is not told about its own request.
        if (id > 0) remember("sent", id, keep = true)
        if (mine && id > 0) runCatching { HandsetApi.claimApp(token, requestId = id) }
        loadCommunity()
        onSent(id)
    }

    fun say(text: String) = _state.update { it.copy(message = text) }

    /** For opening a page, which people do many times in a row. */
    fun visitCommunity() {
        if (communityAt != 0L && SystemClock.elapsedRealtime() - communityAt <= 15_000) return
        // The public copy has everything but this person's own things, which rarely change anywhere but here.
        val sinceFull = System.currentTimeMillis() - saved.getLong(fullKey(), 0)
        if (newsBoard == null || sinceFull !in 0 until OWN_THINGS_MS) return loadCommunity()
        communityAt = SystemClock.elapsedRealtime()
        communityJob?.cancel()
        viewModelScope.launch { refreshCrowd() }
        communityJob = viewModelScope.launch {
            restored.join()
            _state.update { it.copy(loading = false) }
            if (!loadPublicCopy()) loadCommunity()
        }
    }

    /** For the card on Home. Only the public copies are read, so opening the app costs the server nothing. */
    suspend fun peek() {
        restored.join()
        refreshCrowd()
        loadPublicCopy()
    }

    private suspend fun publicLists(): CommunityLists? =
        runCatching { newsBoard?.file("community")?.let { HttpClientProvider.json.decodeFromJsonElement(CommunityLists.serializer(), it) } }.getOrNull()

    /** Fills the lists without asking the server. False when there is no public copy to be had. */
    private suspend fun loadPublicCopy(): Boolean {
        val lists = publicLists() ?: return false
        if (lists.at <= saved.getLong(touchedKey(), 0)) return true
        val hidden = saved.getStringSet("hidden", emptySet()).orEmpty()
        _state.update { state ->
            val marked = lists.markedLike(state.posts, state.requests, hidden)
            state.copy(posts = marked.posts, requests = marked.requests, communityError = "")
        }
        keep(postsKey(), postList, _state.value.posts)
        keep(requestsKey(), requestList, _state.value.requests)
        return true
    }

    fun loadCommunity() {
        if (!HandsetApi.configured) return
        communityAt = SystemClock.elapsedRealtime()
        // An older load still in flight must not put back the last account's data.
        communityJob?.cancel()
        communityJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, communityError = "") }
            // All asked at once, and each goes up as it arrives, so a slow one does not hold the others.
            val failures = coroutineScope {
                listOf(
                    async {
                        runCatching {
                            val posts = HandsetApi.posts(token, device)
                            _state.update { it.copy(posts = posts) }
                            keep(postsKey(), postList, posts)
                        }
                    },
                    async {
                        runCatching {
                            val requests = HandsetApi.requests(token, device)
                            _state.update { it.copy(requests = requests) }
                            keep(requestsKey(), requestList, requests)
                        }
                    },
                    // Only a person's own pages need these two, so a failure here says nothing about the connection.
                    async {
                        runCatching {
                            showMine(HandsetApi.mine(token, device))
                        }.recoverCatching { if (it is ApiException && it.status == 401) throw it }
                    },
                    async {
                        runCatching {
                            if (token.isNotBlank()) showProfile(HandsetApi.profile(token))
                        }.recoverCatching { if (it is ApiException && it.status == 401) throw it }
                    },
                ).awaitAll().mapNotNull { it.exceptionOrNull() }
            }
            ensureActive()
            if (failures.isNotEmpty()) communityAt = 0L
            if (failures.any { it is ApiException && it.status == 401 }) {
                forgetSession()
                return@launch
            }
            if (failures.isEmpty()) {
                touched()
                saved.edit().putLong(fullKey(), System.currentTimeMillis()).apply()
            }
            // With the server down there is still something to read.
            val readable = failures.isEmpty() || loadPublicCopy()
            _state.update {
                it.copy(
                    loading = false,
                    communityError = if (readable) "" else "Couldn't reach the server. Check your connection.",
                )
            }
        }
    }

    private fun replaceRequest(request: CommunityRequest) =
        _state.update { state -> state.copy(requests = state.requests.map { if (it.id == request.id) request else it }) }

    fun voteRequest(request: CommunityRequest) {
        // One vote on its way at a time, so replies cannot land out of order.
        if (!voting.add(request.id)) return
        val up = !request.voted
        // Shown straight away, and put back if the server says no.
        replaceRequest(request.copy(voted = up, votes = request.votes + if (up) 1 else -1))
        viewModelScope.launch {
            runCatching { HandsetApi.voteRequest(token, device, request.id, up) }
                .onSuccess { votes ->
                    replaceRequest(request.copy(voted = up, votes = votes))
                    keep(requestsKey(), requestList, _state.value.requests)
                    remember("voted", request.id, keep = up)
                    touched()
                }
                .onFailure {
                    replaceRequest(request)
                    if (it is ApiException && it.status == 401) forgetSession()
                    say(friendlyError(it, "Couldn't save your vote"))
                }
            voting.remove(request.id)
        }
    }

    private fun replacePost(post: CommunityPost) =
        _state.update { state -> state.copy(posts = state.posts.map { if (it.id == post.id) post else it }) }

    fun likePost(post: CommunityPost) {
        if (!liking.add(post.id)) return
        val up = !post.liked
        // Shown straight away, and put back if the server says no.
        replacePost(post.copy(liked = up, likes = post.likes + if (up) 1 else -1))
        viewModelScope.launch {
            runCatching { HandsetApi.likePost(token, device, post.id, up) }
                .onSuccess { likes ->
                    replacePost(post.copy(liked = up, likes = likes))
                    touched()
                    keep(postsKey(), postList, _state.value.posts)
                }
                .onFailure {
                    replacePost(post)
                    if (it is ApiException && it.status == 401) forgetSession()
                    say(friendlyError(it, "Couldn't save your like"))
                }
            liking.remove(post.id)
        }
    }

    fun reportRequest(request: CommunityRequest) = action("Thanks. It will be looked at.") {
        HandsetApi.reportRequest(device, request.id)
        saved.edit().putStringSet("hidden", saved.getStringSet("hidden", emptySet()).orEmpty() + request.id.toString()).apply()
        _state.update { state -> state.copy(requests = state.requests.filterNot { it.id == request.id }) }
        keep(requestsKey(), requestList, _state.value.requests)
    }

    fun withdraw(id: Long) = action("Taken down") {
        HandsetApi.withdraw(token, device, id)
        _state.update { state ->
            state.copy(
                requests = state.requests.filterNot { it.id == id },
                mine = state.mine.copy(submitted = state.mine.submitted.filterNot { it.id == id }),
            )
        }
        keep(requestsKey(), requestList, _state.value.requests)
        showMine(_state.value.mine)
        touched()
    }

    fun deletePost(id: Long) = action("Post deleted") {
        HandsetApi.deletePost(token, id)
        loadCommunity()
    }

    /** [picture] is a new profile picture, or null to keep the current one. */
    fun saveProfile(name: String, bio: String, link: String, picture: ByteArray?) = action("Profile saved") {
        val avatar = picture?.let { HandsetApi.uploadPicture(token, it) } ?: _state.value.profile?.avatar.orEmpty()
        HandsetApi.saveProfile(token, name.trim(), bio.trim(), link.trim(), avatar)
        showProfile(HandsetApi.profile(token))
    }

    fun toggleVote(appId: String) {
        val up = appId !in _state.value.votes
        fun show(on: Boolean) = _state.update { state ->
            fun Collection<String>.with() = if (on) this + appId else this - appId
            if (state.signedIn) {
                state.copy(profile = state.profile?.let { it.copy(votes = it.votes.with().toList()) })
            } else {
                state.copy(phoneVotes = state.phoneVotes.with().toSet())
            }
        }
        // Shown straight away, and put back if the server says no.
        show(up)
        viewModelScope.launch {
            runCatching { HandsetApi.vote(token, device, appId, up) }
                .onSuccess {
                    val state = _state.value
                    if (state.signedIn) state.profile?.let(::showProfile) else prefs.edit().putStringSet("app_votes", state.phoneVotes).apply()
                }
                .onFailure {
                    show(!up)
                    say(friendlyError(it, "Couldn't save your vote"))
                }
        }
    }

    /** At most two minutes old, and free to ask: it is read from the public copy. */
    suspend fun refreshCrowd() {
        val found = runCatching {
            newsBoard?.file("reviews")?.let { HttpClientProvider.json.decodeFromJsonElement(Crowd.serializer(), it) }
        }.getOrNull() ?: return
        _state.update { it.copy(crowd = found) }
    }

    private fun keepReview(appId: String, review: MyReview?) {
        val all = if (review == null) _state.value.myReviews - appId else _state.value.myReviews + (appId to review)
        prefs.edit().putString("reviews", Json.encodeToString(reviewMap, all)).apply()
        _state.update { it.copy(myReviews = all) }
    }

    /** True once it is saved. The stars show at once and go back when the server says no. */
    suspend fun review(appId: String, stars: Int, words: String, version: String): Boolean {
        val before = _state.value.myReviews[appId]
        keepReview(appId, MyReview(stars, words))
        return runCatching { HandsetApi.writeReview(token, device, appId, stars, words, version) }
            .onSuccess {
                myNotices.wrote(it.tag)
                if (it.goalReached) say("That's this week's goal reached. Thank you!")
                if (token.isNotBlank()) runCatching { showProfile(HandsetApi.profile(token)) }
            }
            .onFailure {
                keepReview(appId, before)
                say(friendlyError(it, "Couldn't save your review"))
            }.isSuccess
    }

    fun deleteReview(appId: String) = action("Review deleted") {
        HandsetApi.deleteReview(token, device, appId)
        keepReview(appId, null)
    }

    fun reportReview(id: Long) = action("Thanks. It will be looked at.") { HandsetApi.reportReview(device, id) }

    fun loadNotices() {
        viewModelScope.launch {
            runCatching { myNotices.read() }.onSuccess { found -> _state.update { it.copy(notices = found) } }
        }
    }

    fun showOnBoard(show: Boolean) = action {
        HandsetApi.showOnBoard(token, show)
        _state.value.profile?.let { showProfile(it.copy(onBoard = show)) }
    }

    suspend fun postComments(postId: Long) = HandsetApi.postComments(postId)

    suspend fun addPostComment(postId: Long, text: String) = HandsetApi.addPostComment(token, postId, text)

    suspend fun deletePostComment(id: Long) = HandsetApi.deletePostComment(token, id)

    suspend fun devPanel(): DevPanel = HandsetApi.devPanel(token)

    suspend fun claimApp(appId: String) {
        HandsetApi.claimApp(token, appId)
        showProfile(HandsetApi.profile(token))
    }

    /** Pictures still on this phone are sent first, so a page never points at one that failed to go up. */
    suspend fun savePage(appId: String, page: PageDetails) {
        suspend fun link(picture: String, longest: Int): String {
            if (picture.startsWith("https://")) return picture
            val webp = withContext(Dispatchers.IO) { shrinkPicture(getApplication(), Uri.parse(picture), longest) }
            return HandsetApi.uploadPicture(token, checkNotNull(webp) { "That picture can't be read" })
        }
        HandsetApi.savePage(token, appId, page.copy(icon = link(page.icon, 512), screenshots = page.screenshots.map { link(it, 1600) }))
    }

    suspend fun undoPage(appId: String) = HandsetApi.undoPage(token, appId)

    suspend fun checkClaim(url: String) = HandsetApi.checkClaim(token, url)

    suspend fun dropClaim(url: String) {
        HandsetApi.dropClaim(token, url)
        showProfile(HandsetApi.profile(token))
    }

    suspend fun replyToReview(id: Long, words: String) = HandsetApi.replyToReview(token, id, words)

    suspend fun reportBroken(appId: String, text: String) = HandsetApi.reportBroken(token, appId, text, BuildConfig.VERSION_NAME)

    private fun storeCards(cards: List<ShareCard>) {
        prefs.edit().putString("cards", Json.encodeToString(cardList, cards)).apply()
        _state.update { it.copy(localCards = cards) }
    }

    fun saveCard(card: ShareCard) {
        storeCards(listOf(card) + _state.value.localCards.filterNot { it.title == card.title })
    }

    fun deleteCard(card: ShareCard) = storeCards(_state.value.localCards - card)

    fun publishCard(card: ShareCard, onLink: (String) -> Unit) = action {
        onLink(HandsetApi.cardLink(HandsetApi.publishCard(token, card)))
        showProfile(HandsetApi.profile(token))
    }

    fun showCard(card: ShareCard?) = _state.update { it.copy(openCard = card) }

    /** Opens a published card from a `handset://card/<id>` link or a typed id. */
    fun openCardById(id: String) = action {
        val card = HandsetApi.card(id.trim().substringAfterLast('/'))
        showCard(ShareCards.parse(ShareCards.encode(card)))
    }

    fun importCard(text: String) = action("Card imported") {
        val card = ShareCards.parse(text)
        saveCard(card)
        showCard(card)
    }

    fun clearMessage() = _state.update { it.copy(message = "") }
}
