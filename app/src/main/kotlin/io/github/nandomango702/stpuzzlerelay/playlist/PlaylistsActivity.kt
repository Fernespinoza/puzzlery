package io.github.nandomango702.stpuzzlerelay.playlist

import io.github.nandomango702.stpuzzlerelay.NightModeHelper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import io.github.nandomango702.stpuzzlerelay.GamePlay
import io.github.nandomango702.stpuzzlerelay.R
import io.github.nandomango702.stpuzzlerelay.TabBar
import io.github.nandomango702.stpuzzlerelay.TopBar
import io.github.nandomango702.stpuzzlerelay.backend.BackendName.Companion.byLowerCase
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.HOME_DASHBOARD_KEY
import io.github.nandomango702.stpuzzlerelay.databinding.ActivityPlaylistsBinding
import io.github.nandomango702.stpuzzlerelay.databinding.PlaylistRowBinding
import kotlin.math.roundToInt

/** Lists the user's saved playlists. Play starts the first puzzle of a playlist. */
class PlaylistsActivity : NightModeHelper.ActivityWithNightMode() {
    private lateinit var binding: ActivityPlaylistsBinding
    private val playlists = mutableListOf<Playlist>()
    private lateinit var adapter: PlaylistsAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlaylistsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // Same top bar as the dashboard and the chooser: the app name,
        // no per-page title and no Up arrow. The bottom tab bar already
        // marks Playlists selected, so TalkBack still announces it.
        binding.toolbar.title = getString(R.string.app_name)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply {
            setDisplayShowTitleEnabled(true)
            // Logo in the top left (Round 1 fixes, round 14): the
            // locked Puzzlery mark, same on every home screen. Set
            // in code as well as in the layout's app:logo — the
            // ActionBar display flag is what guarantees it shows.
            setLogo(R.drawable.ic_puzzlery_logo)
            setDisplayUseLogoEnabled(true)
        }
        // One-time cleanup: the short-lived global session key (banner build)
        // is superseded by per-playlist runs stored in PlaylistStore.
        PreferenceManager.getDefaultSharedPreferences(this)
            .edit { remove("playlist_session_v1") }
        adapter = PlaylistsAdapter()
        binding.playlistList.adapter = adapter
        binding.playlistList.emptyView = binding.emptyView
        // Tab bar stays put (Round 1 fixes, round 9): Back here
        // reveals a tabbed screen underneath — kill the default slide
        // so the bar doesn't ride along.
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    finish()
                    overridePendingTransition(0, 0)
                }
            },
        )
        binding.newPlaylist.setOnClickListener {
            startActivity(Intent(this, PlaylistEditorActivity::class.java))
        }
        // Home tab bar (Round 1 fixes, round 12): same bar as the
        // dashboard and the chooser. Edge-to-edge pattern from the
        // chooser: the bar extends behind the navigation bar and
        // grows by the inset, so the tabs keep their full height.
        // The New playlist button sits above the bar now, so it no
        // longer needs its own inset lift — the bar owns the inset.
        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomBar.root) { v, windowInsets ->
            val insets = selfHandledInsets(windowInsets)
            if (TabBar.isWideShell(resources)) {
                // Wide shell: the bar is the sidebar — full pane
                // height, never grown; its own edge's inset as its
                // padding, bottom inset so the last tab clears the
                // gesture bar.
                val rightSide = TabBar.sidebarOnRight(this)
                v.updatePadding(
                    left = if (rightSide) 0 else insets.left,
                    top = insets.top,
                    right = if (rightSide) insets.right else 0,
                    bottom = insets.bottom,
                )
            } else {
                v.updatePadding(left = insets.left, right = insets.right, bottom = insets.bottom)
                v.updateLayoutParams { height = bottomBarHeightPx() + insets.bottom }
            }
            WindowInsetsCompat.CONSUMED
        }
        TabBar.applySidebarSide(this, binding.bottomBar.root)
        TabBar.bind(
            this, binding.bottomBar, TabBar.Tab.PLAYLISTS,
            PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean(HOME_DASHBOARD_KEY, true),
        )
    }

    private fun bottomBarHeightPx(): Int {
        val tv = TypedValue()
        return if (theme.resolveAttribute(android.R.attr.actionBarSize, tv, true))
            TypedValue.complexToDimensionPixelSize(tv.data, resources.displayMetrics)
        else (56 * resources.displayMetrics.density).roundToInt()
    }

    /**
     * The system-bar insets this screen handles itself. Gated like the
     * chooser: below API 35 the decor reserves the bar areas itself.
     */
    private fun selfHandledInsets(windowInsets: WindowInsetsCompat): androidx.core.graphics.Insets =
        if (Build.VERSION.SDK_INT >= 35) windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
        else androidx.core.graphics.Insets.NONE

    override fun onResume() {
        super.onResume()
        TabBar.applySidebarSide(this, binding.bottomBar.root)
        playlists.clear()
        playlists.addAll(PlaylistStore.load(this))
        adapter.notifyDataSetChanged()
    }

    // Top bar (Round 1 fixes, round 13): same Settings / Help menu
    // as the dashboard and the chooser, so the title bar is
    // consistent on every home screen. Unhandled items (Up) fall
    // through to the default handling above.
    override fun onCreateOptionsMenu(menu: Menu): Boolean =
        TopBar.onCreateOptionsMenu(this, menu)

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        if (TopBar.onOptionsItemSelected(
                this, binding.toolbar, item,
                aboutThisPage = { showAboutThisPage() },
            )
        ) true
        else super.onOptionsItemSelected(item)

    /**
     * "About this page" (Help menu, Round 1 fixes, round 17): a
     * short playlists blurb. Builder-composed — Fernando has not
     * rewritten it the way he rewrote the two welcome messages.
     */
    private fun showAboutThisPage() {
        AlertDialog.Builder(this)
            .setTitle(R.string.about_this_page)
            .setMessage(R.string.playlists_about_text)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    /**
     * Starts the playlist over from the first puzzle, replacing any
     * in-progress run of it. Used by Play (when no run is going), Restart,
     * and Shuffle. The first board is dealt fresh, not resumed.
     */
    private fun playPlaylist(position: Int, shuffle: Boolean = false) {
        val playlist = playlists.getOrNull(position) ?: return
        val validGames = playlist.games.filter { byLowerCase(it) != null }
        if (validGames.isEmpty()) {
            Toast.makeText(this, R.string.playlist_pick_at_least_one, Toast.LENGTH_SHORT).show()
            return
        }
        // Shuffle only affects this playthrough; the saved playlist order is untouched.
        val playOrder = if (shuffle) validGames.shuffled() else validGames
        playlists[position] = playlist.copy(sessionGames = playOrder, sessionIndex = 0)
        PlaylistStore.save(this, playlists)
        adapter.notifyDataSetChanged()
        launchPlaylist(playlist.name, playOrder, 0, fresh = true)
    }

    /** Resumes the playlist's in-progress run where it stopped. */
    private fun continuePlaylist(position: Int) {
        val playlist = playlists.getOrNull(position) ?: return
        val order = playlist.sessionGames ?: return
        launchPlaylist(playlist.name, order, playlist.sessionIndex, fresh = false)
    }

    /** Starts GamePlay inside the named playlist at the given position of the given order. */
    private fun launchPlaylist(name: String, order: List<String>, index: Int, fresh: Boolean) {
        val backend = byLowerCase(order[index]) ?: return
        startActivity(Intent(this, GamePlay::class.java).apply {
            data = Uri.fromParts(GamePlay.OUR_SCHEME, backend.toString(), null)
            putExtra(GamePlay.EXTRA_PLAYLIST_NAME, name)
            putStringArrayListExtra(GamePlay.EXTRA_PLAYLIST_GAMES, ArrayList(order))
            putExtra(GamePlay.EXTRA_PLAYLIST_INDEX, index)
            putExtra(GamePlay.EXTRA_PLAYLIST_FRESH, fresh)
        })
    }

    private fun editPlaylist(position: Int) {
        startActivity(Intent(this, PlaylistEditorActivity::class.java).apply {
            putExtra(PlaylistEditorActivity.EXTRA_PLAYLIST_POSITION, position)
        })
    }

    private fun deletePlaylist(position: Int) {
        val playlist = playlists.getOrNull(position) ?: return
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.delete_playlist_confirm, playlist.name))
            .setPositiveButton(R.string.delete) { _, _ ->
                playlists.removeAt(position)
                PlaylistStore.save(this, playlists)
                PlaylistStore.clearBoardSlots(this, playlist.name, playlist.games)
                adapter.notifyDataSetChanged()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private inner class PlaylistsAdapter : BaseAdapter() {
        override fun getCount() = playlists.size
        override fun getItem(position: Int): Any = playlists[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = (convertView?.tag as? PlaylistRowBinding)
                ?: PlaylistRowBinding.inflate(
                    LayoutInflater.from(this@PlaylistsActivity), parent, false
                ).also { it.root.tag = it }
            val playlist = playlists[position]
            row.playlistName.text = playlist.name
            row.playlistCount.text = resources.getQuantityString(
                R.plurals.playlist_puzzle_count, playlist.games.size, playlist.games.size
            )
            // With a run in progress, Continue gets its own full-width line
            // above the button row (five across wrapped mid-word), Play is
            // replaced by Restart in the row, and the row stays four across.
            // Each playlist tracks its own run, so several can be in
            // progress at once.
            val hasSession = playlist.hasSession
            row.continueButton.visibility = if (hasSession) View.VISIBLE else View.GONE
            row.continueButton.setOnClickListener { continuePlaylist(position) }
            row.playButton.visibility = if (hasSession) View.GONE else View.VISIBLE
            row.playButton.setOnClickListener { playPlaylist(position) }
            row.restartButton.visibility = if (hasSession) View.VISIBLE else View.GONE
            row.restartButton.setOnClickListener { playPlaylist(position) }
            row.shuffleButton.setOnClickListener { playPlaylist(position, shuffle = true) }
            row.editButton.setOnClickListener { editPlaylist(position) }
            row.deleteButton.setOnClickListener { deletePlaylist(position) }
            // Accessibility: the row's buttons already speak; give the row itself a label too.
            row.root.contentDescription =
                "${playlist.name}, ${row.playlistCount.text}"
            return row.root
        }
    }
}
