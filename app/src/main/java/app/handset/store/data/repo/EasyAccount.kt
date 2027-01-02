package app.handset.store.data.repo

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Random
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A username and password ready to use, so nobody has to think one up. */
object EasyAccount {
    private val secure = SecureRandom()
    private val first = """
        happy sunny calm brave kind lucky bright quick quiet gentle sweet fresh warm cool clever jolly
        merry neat proud smart swift tiny tall bold cozy easy fair fancy fluffy funny glad golden
        good grand great green blue red pink silver snowy soft spicy steady strong super tidy true
        wild wise young amber breezy cheery crispy curly dandy dreamy eager early fuzzy honest humble lively
        loyal mellow mighty minty misty nimble noble peachy perky polite rosy royal shiny silly simple smooth
        sparky sporty starry sugary velvet windy witty zesty
    """.split(Regex("\\s+")).filter(String::isNotEmpty)
    private val second = """
        apple bear berry bird biscuit boat breeze bridge button candle candy cat cherry cloud clover cookie
        coral daisy deer dolphin dove duck eagle falcon feather field fish flower forest fox garden hill
        honey island jungle kite kitten koala lake lamp leaf lemon lily lion mango maple meadow melon
        moon mountain muffin ocean olive orange otter owl panda peach pebble pencil penguin pepper piano pine
        planet pocket pony puppy rabbit rain river robin rocket rose sailor shell spark spring star stone
        sun tiger tulip turtle violet wave whale willow window winter
    """.split(Regex("\\s+")).filter(String::isNotEmpty)

    // Without 0 O 1 l I, which look alike when someone copies them by hand.
    private const val LETTERS = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val SIGNS = "!@#%*+=?"

    /** Plain words, easy to say and remember: happypanda. [longer] adds a word, for when the short ones are taken. */
    fun username(longer: Boolean = false, random: Random = secure): String {
        val start = first.shuffled(random).take(if (longer) 2 else 1).joinToString("")
        return start + second[random.nextInt(second.size)]
    }

    /** Sixteen random letters, digits and signs in groups of four. */
    fun password(random: Random = secure): String = generateSequence {
        List(4) { String(CharArray(4) { (LETTERS + SIGNS).let { all -> all[random.nextInt(all.length)] } }) }.joinToString("-")
    }.first { made ->
        made.any(Char::isDigit) && made.any(Char::isUpperCase) && made.any(Char::isLowerCase) && made.any { it in SIGNS }
    }
}

@Serializable
data class SavedLogin(val username: String, val password: String, val recoveryKey: String = "") {
    /** What to keep somewhere else, in case the phone is lost. */
    val note: String
        get() = "Handset Store account\nUsername: $username\nPassword: $password" +
            if (recoveryKey.isBlank()) "" else "\nRecovery key: $recoveryKey"

    // Keeps the password out of anything that prints this.
    override fun toString(): String = "SavedLogin($username)"
}

/** Keeps the sign-in details on this phone, locked with a key that never leaves it. Call off the main thread. */
class LoginVault(context: Context) {
    private val prefs = context.getSharedPreferences("handset_login", Context.MODE_PRIVATE)

    fun read(): SavedLogin? = runCatching {
        val saved = Base64.decode(prefs.getString("login", null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, saved, 0, IV_BYTES))
        Json.decodeFromString(SavedLogin.serializer(), String(cipher.doFinal(saved, IV_BYTES, saved.size - IV_BYTES)))
    }.getOrNull()

    /** False when this phone cannot keep it, so the person is told to save their own copy. */
    fun keep(login: SavedLogin): Boolean = runCatching {
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val locked = cipher.iv + cipher.doFinal(Json.encodeToString(SavedLogin.serializer(), login).toByteArray())
        prefs.edit { putString("login", Base64.encodeToString(locked, Base64.NO_WRAP)) }
        read() == login
    }.getOrDefault(false)

    fun forget() = prefs.edit { remove("login") }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val ALIAS = "handset_login"
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
