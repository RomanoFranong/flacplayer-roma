package dev.flacplayer.app

import android.Manifest
import dev.flacplayer.core.signalpath.presetText
import dev.flacplayer.core.playback.cast.Casting
import dev.flacplayer.core.playback.cast.CastPhase
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.result.IntentSenderRequest
import dev.flacplayer.core.spotify.SpotifyAuth
import android.content.ClipboardManager
import android.content.ClipData
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import android.view.KeyEvent
import android.widget.Toast
import android.app.AlertDialog
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.flacplayer.ui.screen.Event
import dev.flacplayer.ui.screen.Route
import dev.flacplayer.ui.screen.themeFor
import kotlin.coroutines.cancellation.CancellationException

class MainActivity : ComponentActivity() {
    private val viewModel: PlayerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleLink(intent)
        // Ask once on first launch; later the menus offer it.
        if (savedInstanceState == null && !viewModel.hasAudioPermission) {
            requestAccess.launch(viewModel.audioPermission)
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiRequests.collect { request ->
                    when (request) {
                        UiRequest.GrantAccess -> grantAccess()
                        UiRequest.AddFolder -> pickFolder.launch(null)
                        UiRequest.PairHeadphones -> pairHeadphones()
                        UiRequest.DeveloperOptions -> openDeveloperOptions()
                        UiRequest.Notifications -> if (Build.VERSION.SDK_INT >= 33) {
                            // Android only shows its dialog the first time or two.
                            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        UiRequest.Search -> askText("Search the Internet Archive", "Artist or album") {
                            viewModel.search(it)
                        }
                        UiRequest.SpotifyHelp -> showSpotifyHelp()
                        UiRequest.SpotifyClientId -> askText("Spotify Client ID", "32 letters and digits") {
                            if (!viewModel.spotifyClientId(it)) explain("A Client ID is 32 letters and digits")
                        }
                        UiRequest.SpotifySignIn -> openPage(viewModel.spotifySignInPage())
                        UiRequest.SpotifySearch -> askText("Search Spotify", "Song or album") {
                            viewModel.spotifySearch(it)
                        }
                        UiRequest.SpotifyOpenApp -> openSpotify()
                        UiRequest.LocalNetwork -> if (Build.VERSION.SDK_INT >= 37) {
                            requestLocalNetwork.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                        }
                        UiRequest.DeleteSongs -> viewModel.pendingDelete?.let {
                            confirmDelete.launch(IntentSenderRequest.Builder(it).build())
                        }
                        UiRequest.CastAddress -> askText("Cast to address", "192.168.1.20") {
                            if (!viewModel.castToAddress(it)) explain("That is not an address")
                        }
                        UiRequest.SavePreset -> askText("Save preset", "Name") {
                            if (!viewModel.savePreset(it)) explain("Choose another name")
                        }
                        UiRequest.PastePreset -> pastePreset()
                        UiRequest.CopyPreset -> copyPreset()
                        UiRequest.BadTorrent -> explain("That is not a readable torrent file")
                        UiRequest.Magnet -> askText("Add magnet link", "magnet:?xt=…") {
                            if (!viewModel.addMagnet(it)) explain("That is not a magnet link")
                        }
                        UiRequest.TorrentFile -> pickTorrent.launch(
                            arrayOf("application/x-bittorrent", "application/octet-stream"),
                        )
                    }
                }
            }
        }
        setContent { App() }
    }

    private val requestAccess = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.refreshLibrary()
    }

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) viewModel.addFolder(tree)
    }

    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private fun openPage(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            explain("No web browser found")
        }
    }

    private fun openSpotify() {
        val app = packageManager.getLaunchIntentForPackage("com.spotify.music")
        if (app != null) startActivity(app) else explain("The Spotify app is not installed")
    }

    private fun showSpotifyHelp() {
        AlertDialog.Builder(this)
            .setTitle("Connect Spotify")
            .setMessage(
                "Needs Spotify Premium and the Spotify app.\n\n" +
                    "1. Sign in at developer.spotify.com/dashboard and create an app.\n" +
                    "2. Add this redirect URI:\n   ${SpotifyAuth.REDIRECT}\n" +
                    "3. Choose \"Web API\" and save.\n" +
                    "4. Copy the Client ID, then pick Enter Client ID here.",
            )
            .setPositiveButton("Open Dashboard") { _, _ -> openPage("https://developer.spotify.com/dashboard") }
            .setNeutralButton("Copy Redirect URI") { _, _ ->
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Redirect URI", SpotifyAuth.REDIRECT))
            }
            .setNegativeButton("Close", null)
            .show()
    }

    /** The browser hands the sign-in answer back as a link to this activity. */
    private fun handleLink(intent: Intent?) {
        val link = intent?.data ?: return
        if (link.scheme != "flacplayer-spotify") return
        // Reopening from the recent apps list repeats an old answer.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        viewModel.spotifyCallback(link.toString())
        // Handled once: a rotation must not replay it.
        intent.data = null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    private val requestLocalNetwork =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) viewModel.setForeground(true)
            else explain("This needs access to the local network")
        }

    private val confirmDelete =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            viewModel.deleteAnswered(it.resultCode == RESULT_OK)
        }

    private val pickTorrent = registerForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file != null) viewModel.addTorrentFile(file)
    }

    /** Text entry is the one thing the wheel cannot do, so it gets an ordinary dialog. */
    private fun askText(title: String, hint: String, done: (String) -> Unit) {
        val input = EditText(this).apply {
            this.hint = hint
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setPositiveButton("OK") { _, _ -> done(input.text.toString()) }
            .setNegativeButton("Cancel", null)
            .create()
        input.setOnEditorActionListener { _, _, _ ->
            dialog.dismiss()
            done(input.text.toString())
            true
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        input.requestFocus()
    }

    private val requestBluetooth = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) showPairingDialog() else explain("Nearby devices permission is needed to read the codec")
    }

    private val pairingDialog = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        viewModel.refreshOutput()
        if (it.resultCode != RESULT_OK) explain("Headphones were not paired")
    }

    private fun pairHeadphones() {
        if (viewModel.hasBluetoothPermission) showPairingDialog()
        else requestBluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT)
    }

    private fun showPairingDialog() = viewModel.pairHeadphones(
        launchDialog = { pairingDialog.launch(IntentSenderRequest.Builder(it).build()) },
        failed = ::explain,
    )

    private fun explain(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun openDeveloperOptions() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        } catch (e: ActivityNotFoundException) {
            // Developer options are switched off on this phone.
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }
    }

    private fun grantAccess() {
        val permission = viewModel.audioPermission
        // After two refusals Android stops showing the dialog, so go to the app's settings page.
        val asked = getPreferences(MODE_PRIVATE)
        if (shouldShowRequestPermissionRationale(permission) || !asked.getBoolean("refused", false)) {
            asked.edit().putBoolean("refused", true).apply()
            requestAccess.launch(permission)
        } else {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.refreshLibrary()
    }

    override fun onResume() {
        super.onResume()
        viewModel.setForeground(true)
    }

    override fun onStop() {
        // A rotation is not leaving: keep listening, with the same code.
        if (!isChangingConfigurations) viewModel.setForeground(false)
        super.onStop()
    }

    @Composable
    private fun App() {
        val state by viewModel.state.collectAsStateWithLifecycle()

        // A sleeping phone would stop receiving.
        LaunchedEffect(state.receive.running) {
            if (state.receive.running) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        // Status bar icons must contrast with the face colour.
        LaunchedEffect(state.settings.theme) {
            val transparent = android.graphics.Color.TRANSPARENT
            val style = if (themeFor(state.settings.theme).darkFace) {
                SystemBarStyle.dark(transparent)
            } else {
                SystemBarStyle.light(transparent, transparent)
            }
            enableEdgeToEdge(style, style)
        }

        // System back is the MENU button. At the root it is left to the system.
        var backProgress by remember { mutableStateOf<Float?>(null) }
        PredictiveBackHandler(enabled = state.stack.size > 1) { progress ->
            try {
                progress.collect { backProgress = it.progress }
                viewModel.dispatch(Event.Menu)
            } catch (e: CancellationException) {
                throw e
            } finally {
                backProgress = null
            }
        }

        val library by viewModel.library.collectAsStateWithLifecycle()
        // Back first lets go of a value being turned, so there is nothing to slide to.
        PlayerScaffold(state, library, backProgress.takeIf { state.eq.editing == null }, viewModel::dispatch)
    }

    private fun pastePreset() {
        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        if (!viewModel.pastePreset(text)) explain("Copy a preset first: lines like \"Filter 1: ON PK Fc 100 Hz Gain 3 dB Q 1\"")
    }

    private fun copyPreset() {
        val now = viewModel.state.value.eq.equalizer
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("Equalizer preset", presetText(now.preampDb, now.bands)))
    }

    /** Keyboard, D-pad, headset and (optionally) volume keys mirror the wheel. */
    @SuppressLint("RestrictedApi") // False positive for overriding Activity.dispatchKeyEvent.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // While casting, the volume keys mean the TV.
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (Casting.state.value.phase == CastPhase.Casting) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    Casting.changeVolume(if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) 0.05f else -0.05f)
                }
                return true
            }
        }
        val action: Event = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> Event.Scroll(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> Event.Scroll(1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> Event.Select
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_ESCAPE -> Event.Menu
            KeyEvent.KEYCODE_DPAD_RIGHT -> Event.Select
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> Event.PlayPause
            KeyEvent.KEYCODE_MEDIA_NEXT -> Event.Next
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> Event.Previous
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN -> {
                // On Now Playing the volume keys always mean volume.
                val state = viewModel.state.value
                if (!state.settings.volumeKeysScroll || state.level.route == Route.NowPlaying) {
                    return super.dispatchKeyEvent(event)
                }
                Event.Scroll(if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) -1 else 1)
            }
            else -> return super.dispatchKeyEvent(event)
        }
        // Holding a key repeats scrolling, but must not toggle play or skip over and over.
        if (event.action == KeyEvent.ACTION_DOWN && (event.repeatCount == 0 || action is Event.Scroll)) {
            viewModel.dispatch(action)
        }
        return true
    }
}
