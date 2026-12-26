package app.handset.store.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.coroutines.ensureActive
import app.handset.store.data.remote.RequestComment
import java.util.UUID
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
import app.handset.store.data.remote.MyRequests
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
    val recoveryKey: String = "",
    val busy: Boolean = false,
    val message: String = "",
    /** Why the last sign-in did not work. Kept apart from [message], which the app shows as a toast and clears. */
    val authError: String = "",
) {
    val signedIn: Boolean get() = username.isNotBlank()
    val votes: Set<String> get() = profile?.votes.orEmpty().toSet()
}

/** Optional account, community posts and share cards. Nothing else in the app depends on it. */
class AccountViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("handset_account", Context.MODE_PRIVATE)
    private val cardList = ListSerializer(ShareCard.serializer())
    private var token: String = prefs.getString("token", "").orEmpty()

    private val _state = MutableStateFlow(
        AccountUiState(
            username = prefs.getString("username", "").orEmpty(),
            localCards = runCatching {
                Json.decodeFromString(cardList, prefs.getString("cards", "[]").orEmpty())
            }.getOrDefault(emptyList()),
        ),
    )
    val state = _state.asStateFlow()

    /** A random id for this phone, so signed-out votes and reports count once. */
    private val device: String = prefs.getString("device", "").orEmpty().ifBlank {
        UUID.randomUUID().toString().also { prefs.edit().putString("device", it).apply() }
    }
    private var communityJob: Job? = null
    private val voting = mutableSetOf<Long>()
    private val liking = mutableSetOf<Long>()

    /** The last lists the server sent, so the page has something to show before it answers. */
    private val saved = application.getSharedPreferences("handset_community", Context.MODE_PRIVATE)
    private val postList = ListSerializer(CommunityPost.serializer())
    private val requestList = ListSerializer(CommunityRequest.serializer())
    private val seenComments = mutableMapOf<Long, List<RequestComment>>()

    // "Voted" and "liked" differ per account, so each keeps its own copy.
    private fun postsKey() = "posts:${_state.value.username}"

    private fun requestsKey() = "requests:${_state.value.username}"

    private fun <T> keep(key: String, serializer: KSerializer<List<T>>, list: List<T>) =
        saved.edit().putString(key, Json.encodeToString(serializer, list)).apply()

    private fun <T> kept(key: String, serializer: KSerializer<List<T>>): List<T> =
        runCatching { Json.decodeFromString(serializer, saved.getString(key, "[]").orEmpty()) }.getOrDefault(emptyList())

    init {
        viewModelScope.launch {
            val (posts, requests) = withContext(Dispatchers.IO) {
                kept(postsKey(), postList) to kept(requestsKey(), requestList)
            }
            _state.update { it.copy(posts = it.posts.ifEmpty { posts }, requests = it.requests.ifEmpty { requests }) }
        }
        loadCommunity()
    }

    private fun action(success: String = "", block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = "") }
            runCatching { block() }
                .onSuccess { _state.update { it.copy(busy = false, message = success.ifBlank { it.message }) } }
                .onFailure { error ->
                    if (error is ApiException && error.status == 401 && token.isNotBlank()) forgetSession()
                    _state.update { it.copy(busy = false, message = error.message ?: "Something went wrong") }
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
        prefs.edit().putString("token", session.token).putString("username", session.username).apply()
        _state.update { it.copy(username = session.username, recoveryKey = session.recoveryKey) }
        val profile = HandsetApi.profile(session.token)
        _state.update { it.copy(profile = profile) }
        // "Voted" follows the account.
        loadCommunity()
    }

    private fun forgetSession() {
        token = ""
        prefs.edit().remove("token").remove("username").apply()
        _state.update { it.copy(username = "", profile = null, mine = MyRequests()) }
        loadCommunity()
    }

    private fun signIn(block: suspend () -> Session) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, authError = "") }
            runCatching { adopt(block()) }
                .onFailure { error -> _state.update { it.copy(authError = error.message ?: "Couldn't reach the server") } }
            _state.update { it.copy(busy = false) }
        }
    }

    fun clearAuthError() = _state.update { it.copy(authError = "") }

    fun register(username: String, password: String) = signIn { HandsetApi.register(username, password, device) }

    fun login(username: String, password: String) = signIn { HandsetApi.login(username, password, device) }

    fun recover(username: String, key: String, password: String) =
        signIn { HandsetApi.recover(username, key, password, device) }

    fun logout() = action {
        runCatching { HandsetApi.logout(token) }
        forgetSession()
    }

    fun recoveryKeySaved() = _state.update { it.copy(recoveryKey = "") }

    fun submitApp(
        name: String,
        url: String,
        pkg: String,
        category: String,
        note: String,
        description: String,
        screenshots: List<String>,
        icon: String,
        onSent: () -> Unit,
    ) = action("Sent. You'll find it in Community, under Requests.") {
        HandsetApi.submitApp(token, device, name, url, pkg, category, note, description, screenshots, icon)
        loadCommunity()
        onSent()
    }

    fun say(text: String) = _state.update { it.copy(message = text) }

    fun loadCommunity() {
        if (!HandsetApi.configured) return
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
                    // Only My apps and My votes need this, so a failure here says nothing about the connection.
                    async {
                        runCatching {
                            val mine = HandsetApi.mine(token, device)
                            _state.update { it.copy(mine = mine) }
                        }.recoverCatching { if (it is ApiException && it.status == 401) throw it }
                    },
                    async {
                        runCatching {
                            if (token.isNotBlank()) {
                                val profile = HandsetApi.profile(token)
                                _state.update { it.copy(profile = profile) }
                            }
                        }
                    },
                ).awaitAll().mapNotNull { it.exceptionOrNull() }
            }
            ensureActive()
            if (failures.any { it is ApiException && it.status == 401 }) {
                forgetSession()
                return@launch
            }
            _state.update {
                it.copy(
                    loading = false,
                    communityError = if (failures.isEmpty()) "" else "Couldn't reach the server. Check your connection.",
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
                .onSuccess { votes -> replaceRequest(request.copy(voted = up, votes = votes)) }
                .onFailure {
                    replaceRequest(request)
                    if (it is ApiException && it.status == 401) forgetSession()
                    say(it.message ?: "Couldn't save your vote")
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
                    keep(postsKey(), postList, _state.value.posts)
                }
                .onFailure {
                    replacePost(post)
                    if (it is ApiException && it.status == 401) forgetSession()
                    say(it.message ?: "Couldn't save your like")
                }
            liking.remove(post.id)
        }
    }

    fun reportRequest(request: CommunityRequest) = action("Thanks. It will be looked at.") {
        HandsetApi.reportRequest(device, request.id)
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
    }

    fun deletePost(id: Long) = action("Post deleted") {
        HandsetApi.deletePost(token, id)
        loadCommunity()
    }

    /** [picture] is a new profile picture, or null to keep the current one. */
    fun saveProfile(name: String, bio: String, link: String, picture: ByteArray?) = action("Profile saved") {
        val avatar = picture?.let { HandsetApi.uploadPicture(token, it) } ?: _state.value.profile?.avatar.orEmpty()
        HandsetApi.saveProfile(token, name.trim(), bio.trim(), link.trim(), avatar)
        val profile = HandsetApi.profile(token)
        _state.update { it.copy(profile = profile) }
    }

    fun toggleVote(appId: String) {
        if (token.isBlank()) {
            _state.update { it.copy(message = "Sign in on the Profile tab to vote") }
            return
        }
        action {
            HandsetApi.vote(token, appId, appId !in _state.value.votes)
            _state.update { it.copy(profile = HandsetApi.profile(token)) }
        }
    }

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
        _state.update { it.copy(profile = HandsetApi.profile(token)) }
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
