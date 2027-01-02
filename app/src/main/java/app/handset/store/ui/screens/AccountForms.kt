package app.handset.store.ui.screens

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.handset.store.data.repo.EasyAccount
import app.handset.store.data.repo.SavedLogin
import app.handset.store.ui.AccountUiState
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.components.IosSegmentedControl
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

private const val SIGN_IN = 0
private const val CREATE = 1

/** Android shows copied text on screen for a moment. [secret] asks it to hide this one. */
internal fun copyText(context: Context, label: String, text: String, secret: Boolean = false) {
    val clip = ClipData.newPlainText(label, text)
    if (secret && Build.VERSION.SDK_INT >= 33) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
}

/** Creating comes first, unless this phone already has an account to go back to. */
@Composable
internal fun SignInForm(ui: AccountUiState, account: AccountViewModel, startWith: Int = if (ui.savedLogin != null) SIGN_IN else CREATE) {
    var mode by rememberSaveable { mutableIntStateOf(startWith) }
    LaunchedEffect(mode) { account.clearAuthError() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        IosSegmentedControl(
            options = listOf("Sign in", "Create", "Recover"),
            selectedIndex = mode,
            onSelect = { mode = it },
            icons = listOf(Icons.Rounded.Login, Icons.Rounded.PersonAdd, Icons.Rounded.Key),
        )
        if (mode == CREATE) CreateAccountForm(ui, account) else OwnLoginForm(ui, account, recover = mode != SIGN_IN)
    }
}

@Composable
private fun OwnLoginForm(ui: AccountUiState, account: AccountViewModel, recover: Boolean) {
    var username by rememberSaveable { mutableStateOf("") }
    // Passwords and keys are kept out of saved instance state.
    var password by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var hint by remember(recover) { mutableStateOf("") }
    ui.savedLogin?.takeIf { !recover }?.let { saved ->
        Button(enabled = !ui.busy, onClick = account::signInSaved, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(if (ui.busy) "Please wait" else "Sign in as ${saved.username}", maxLines = 1)
        }
        Text("Or use another account", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
    }
    FormField("Username", username, { username = it.trim().take(24) }, fills = ContentType.Username)
    if (recover) FormField("Recovery key", key, { key = it.take(40) })
    PasswordField(
        if (recover) "New password" else "Password",
        password,
        { password = it.take(128) },
        fills = if (recover) ContentType.NewPassword else ContentType.Password,
        shownAtFirst = false,
    )
    FormNote(
        ui.authError.ifBlank { hint },
        if (recover) "The recovery key was shown when you made the account. The new password needs 8 characters or more." else "Forgot it? Tap Recover.",
    )
    Button(
        enabled = !ui.busy,
        onClick = {
            hint = when {
                username.length < 3 -> "Type your username first."
                recover && key.isBlank() -> "Type your recovery key first."
                password.length < 8 -> "Passwords have 8 characters or more."
                else -> ""
            }
            if (hint.isEmpty()) {
                if (recover) account.recover(username, key, password) else account.login(username, password)
            }
        },
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) { Text(if (ui.busy) "Please wait" else if (recover) "Set new password" else "Sign in") }
}

/** The name is filled in and the password is made behind the scenes, so there is one thing to read and one button. */
@Composable
private fun CreateAccountForm(ui: AccountUiState, account: AccountViewModel) {
    var suggestion by rememberSaveable { mutableStateOf(EasyAccount.username()) }
    var username by rememberSaveable { mutableStateOf(suggestion) }
    var password by remember { mutableStateOf(EasyAccount.password()) }
    var ownPassword by rememberSaveable { mutableStateOf(false) }
    var hint by remember { mutableStateOf("") }
    val passwords = LocalAutofillManager.current
    DisposableEffect(passwords) {
        // Nothing was made, so a password manager has nothing to save.
        onDispose { if (!account.state.value.signedIn) passwords?.cancel() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FormField(
            "Username",
            username,
            { typed -> username = typed.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }.take(24) },
            fills = ContentType.NewUsername.takeIf { ownPassword },
            trailing = {
                IconButton(onClick = { suggestion = EasyAccount.username(); username = suggestion }) {
                    Icon(Icons.Rounded.Casino, contentDescription = "Suggest another name", tint = HandsetColors.InkSecondary)
                }
            },
        )
        if (ownPassword) PasswordField("Password", password, { password = it.take(128) }, fills = ContentType.NewPassword, shownAtFirst = false)
        FormNote(
            ui.authError.ifBlank { hint },
            if (ownPassword) "8 characters or more." else "Keep this name or type your own. Nothing else to fill in.",
        )
        ui.savedLogin?.let {
            Text(
                "This phone keeps one account. A new one takes the place of ${it.username}, so copy that password first if you still need it.",
                style = HandsetType.BodySmall,
                color = HandsetColors.TrustUnofficial,
            )
        }
        Button(
            enabled = !ui.busy,
            onClick = {
                hint = when {
                    username.length < 3 -> "A username needs 3 letters or more."
                    password.length < 8 -> "A password needs 8 characters or more."
                    else -> ""
                }
                if (hint.isEmpty()) account.register(username, password, suggested = username == suggestion)
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text(if (ui.busy) "Making your account…" else if (ownPassword) "Create my account" else "Use this username") }
        if (!ownPassword) {
            TextButton(
                onClick = { ownPassword = true; password = "" },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Choose my own password", color = HandsetColors.InkSecondary) }
        }
    }
}

@Composable
private fun PasswordField(label: String, value: String, onValueChange: (String) -> Unit, fills: ContentType, shownAtFirst: Boolean) {
    var shown by rememberSaveable { mutableStateOf(shownAtFirst) }
    FormField(label, value, onValueChange, password = !shown, fills = fills, trailing = { Eye(shown) { shown = !shown } })
}

@Composable
private fun Eye(shown: Boolean, onClick: () -> Unit) = IconButton(onClick = onClick) {
    Icon(
        if (shown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
        contentDescription = if (shown) "Hide password" else "Show password",
        tint = HandsetColors.InkSecondary,
    )
}

/** What went wrong, or else a word of help in the same place. */
@Composable
private fun FormNote(problem: String, help: String) = Text(
    problem.ifBlank { help },
    style = HandsetType.BodySmall,
    color = if (problem.isBlank()) HandsetColors.InkSecondary else HandsetColors.DangerLocked,
    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
)

/** Signing in on its own page, for screens that only ask once something needs an account. */
@Composable
internal fun SignInDialog(ui: AccountUiState, account: AccountViewModel, onClose: () -> Unit) {
    LaunchedEffect(ui.signedIn) { if (ui.signedIn) onClose() }
    FullScreenDialog(onClose) {
        DialogHeader("Your account", onClose)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(HandsetDimens.ScreenPad)) {
            SignInForm(ui, account)
        }
    }
}

/** Asked once, after the app has opened. Everything keeps working for people who say no. */
@Composable
fun AccountOfferDialog(ui: AccountUiState, account: AccountViewModel, onClose: () -> Unit) {
    var own by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(ui.signedIn) { if (ui.signedIn) onClose() }
    FullScreenDialog(onClose) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = HandsetDimens.ScreenPad, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                if (own) "Welcome back" else "Your account, in one tap",
                style = HandsetType.ScreenTitle,
                color = HandsetColors.InkPrimary,
                modifier = Modifier.semantics { heading() },
            )
            if (own) {
                SignInForm(ui, account, startWith = SIGN_IN)
            } else {
                Text("It's free. Here is what you get:", style = HandsetType.Body, color = HandsetColors.InkSecondary)
                Gain(Icons.Rounded.Star, HandsetColors.TileBlue, "Your name on your reviews", "Your reviews and votes stay with you on a new phone")
                Gain(Icons.Rounded.MilitaryTech, HandsetColors.TileGold, "Points each time you help", "5 for a review, 50 when an app you suggest gets in. 250 points bring the gold app icon")
                Gain(Icons.Rounded.Edit, HandsetColors.TileTeal, "Blogs and comments", "Write about the apps you like")
                CreateAccountForm(ui, account)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text("Not now") }
            TextButton(onClick = { own = !own }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (own) "Back" else "I have an account") }
        }
    }
}

@Composable
private fun Gain(icon: ImageVector, tint: Color, title: String, detail: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(tint), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = HandsetColors.OnTile, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
            Text(detail, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
        }
    }
}

/** Shown from the root of the app, so it appears wherever the account was made. */
@Composable
fun NewLoginDialog(ui: AccountUiState, account: AccountViewModel) {
    val login = ui.newLogin ?: return
    val context = LocalContext.current
    HandsetAlertDialog(
        // Only the button closes this, because it matters on a phone that could not keep it.
        onDismissRequest = {},
        title = { Text("You're in, ${login.username}", style = HandsetType.CardTitle) },
        text = {
            val kept = ui.savedLogin == login
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (kept) "You're signed in on this phone. We made a strong password and keep it in Profile, under your picture."
                    else "This phone could not keep your details, so save a copy now.",
                    style = HandsetType.Body,
                )
                if (!kept) LoginDetails(login)
                Text(
                    "Save a copy in case you lose this phone or remove Handset. There is no email on this account, so nobody can send you the password.",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                )
            }
        },
        confirmButton = { TextButton(onClick = account::loginShown) { Text("Done") } },
        dismissButton = { TextButton(onClick = { shareText(context, login.note) }) { Text("Save a copy") } },
    )
}

@Composable
private fun LoginDetails(login: SavedLogin) {
    SelectionContainer {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(HandsetDimens.WellRadius)).background(HandsetColors.BgElevated).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("Username" to login.username, "Password" to login.password, "Recovery key, sets a new password" to login.recoveryKey)
                .filter { it.second.isNotBlank() }
                .forEach { (label, value) ->
                    Column {
                        Text(label, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                        Text(value, style = HandsetType.MonoData, color = HandsetColors.InkPrimary)
                    }
                }
        }
    }
}

/** On the account page: the details this phone keeps, hidden until someone asks. */
@Composable
internal fun SavedLoginCard(login: SavedLogin) {
    val context = LocalContext.current
    var shown by remember { mutableStateOf(false) }
    PaddedCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Your sign-in details", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                    Text("Locked on this phone. Use them to sign in on another one.", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                }
                Eye(shown) { shown = !shown }
            }
            if (shown) LoginDetails(login)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { copyText(context, "Password", login.password, secret = true) }) { Text("Copy password") }
                TextButton(onClick = { shareText(context, login.note) }) { Text("Save a copy") }
            }
        }
    }
}

/** Signing out of an account whose details are on this phone. */
@Composable
internal fun SignOutDialog(account: AccountViewModel, onClose: () -> Unit) {
    HandsetAlertDialog(
        onDismissRequest = onClose,
        title = { Text("Sign out?", style = HandsetType.CardTitle) },
        text = {
            Text(
                "Your details can stay on this phone, so you get back in with one tap. Giving the phone to someone else? Remove them, but save a copy first.",
                style = HandsetType.Body,
                textAlign = TextAlign.Start,
            )
        },
        confirmButton = { TextButton(onClick = { onClose(); account.logout() }) { Text("Sign out") } },
        dismissButton = {
            TextButton(onClick = { onClose(); account.logout(forget = true) }) { Text("Sign out and remove", color = HandsetColors.DangerLocked) }
        },
    )
}
