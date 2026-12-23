package com.lagradost.cloudstream3.ui.player

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Dialog
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.text.Spanned
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.MainThread
import androidx.annotation.OptIn
import androidx.core.animation.addListener
import androidx.core.app.NotificationCompat
import androidx.core.app.PendingIntentCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.text.toSpanned
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Format.NO_VALUE
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerNotificationManager
import androidx.media3.ui.PlayerNotificationManager.EXTRA_INSTANCE_ID
import androidx.media3.ui.PlayerNotificationManager.MediaDescriptionAdapter
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar
import com.lagradost.cloudstream3.APIHolder.getApiFromNameNull
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.LoadResponse.Companion.getAniListId
import com.lagradost.cloudstream3.LoadResponse.Companion.getImdbId
import com.lagradost.cloudstream3.LoadResponse.Companion.getMalId
import com.lagradost.cloudstream3.LoadResponse.Companion.getTMDbId
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.databinding.DialogOnlineSubtitlesBinding
import com.lagradost.cloudstream3.databinding.FragmentPlayerBinding
import com.lagradost.cloudstream3.databinding.PlayerSelectSourceAndSubsBinding
import com.lagradost.cloudstream3.databinding.PlayerSelectTracksBinding
import com.lagradost.cloudstream3.isAnimeOp
import com.lagradost.cloudstream3.isEpisodeBased
import com.lagradost.cloudstream3.isLiveStream
import com.lagradost.cloudstream3.isMovieType
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.mvvm.observe
import com.lagradost.cloudstream3.mvvm.observeNullable
import com.lagradost.cloudstream3.mvvm.safe
import com.lagradost.cloudstream3.subtitles.AbstractSubtitleEntities
import com.lagradost.cloudstream3.subtitles.AbstractSubtitleEntities.SubtitleSearch
import com.lagradost.cloudstream3.syncproviders.AccountManager.Companion.subtitleProviders
import com.lagradost.cloudstream3.ui.download.DownloadButtonSetup
import com.lagradost.cloudstream3.ui.player.CS3IPlayer.Companion.preferredAudioTrackLanguage
import com.lagradost.cloudstream3.ui.player.CustomDecoder.Companion.updateForcedEncoding
import com.lagradost.cloudstream3.ui.player.PlayerSubtitleHelper.Companion.toSubtitleMimeType
import com.lagradost.cloudstream3.ui.player.source_priority.LinkSource
import com.lagradost.cloudstream3.ui.player.source_priority.QualityDataHelper
import com.lagradost.cloudstream3.ui.player.source_priority.QualityDataHelper.getLinkPriority
import com.lagradost.cloudstream3.ui.player.source_priority.QualityProfileDialog
import com.lagradost.cloudstream3.ui.result.ACTION_CLICK_DEFAULT
import com.lagradost.cloudstream3.ui.result.EpisodeAdapter
import com.lagradost.cloudstream3.ui.result.FOCUS_SELF
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.ui.result.ResultFragment
import com.lagradost.cloudstream3.ui.result.ResultFragment.bindLogo
import com.lagradost.cloudstream3.ui.result.ResultViewModel2
import com.lagradost.cloudstream3.ui.result.SyncViewModel
import com.lagradost.cloudstream3.ui.result.setLinearListLayout
import com.lagradost.cloudstream3.ui.setRecycledViewPool
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.ui.subtitles.SUBTITLE_AUTO_SELECT_KEY
import com.lagradost.cloudstream3.ui.subtitles.SubtitlesFragment
import com.lagradost.cloudstream3.ui.subtitles.SubtitlesFragment.Companion.getAutoSelectLanguageTagIETF
import com.lagradost.cloudstream3.utils.AppContextUtils.getShortSeasonText
import com.lagradost.cloudstream3.utils.AppContextUtils.html
import com.lagradost.cloudstream3.utils.AppContextUtils.sortSubs
import com.lagradost.cloudstream3.utils.Coroutines.ioSafe
import com.lagradost.cloudstream3.utils.Coroutines.runOnMainThread
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.DataStoreHelper.getViewPos
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.ui.result.displayLinkName
import com.lagradost.cloudstream3.utils.SingleSelectionHelper.showDialog
import com.lagradost.cloudstream3.utils.SubtitleHelper.fromTagToEnglishLanguageName
import com.lagradost.cloudstream3.utils.SubtitleHelper.fromTagToLanguageName
import com.lagradost.cloudstream3.utils.SubtitleHelper.languages
import com.lagradost.cloudstream3.utils.UIHelper.clipboardHelper
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute
import com.lagradost.cloudstream3.utils.UIHelper.dismissSafe
import com.lagradost.cloudstream3.utils.UIHelper.fixSystemBarsPadding
import com.lagradost.cloudstream3.utils.UIHelper.hideSystemUI
import com.lagradost.cloudstream3.utils.UIHelper.popCurrentPage
import com.lagradost.cloudstream3.utils.UIHelper.toPx
import com.lagradost.cloudstream3.utils.downloader.DownloadUtils.getImageBitmapFromUrl
import com.lagradost.cloudstream3.utils.setText
import com.lagradost.cloudstream3.utils.txt
import com.lagradost.cloudstream3.utils.videoskip.VideoSkipStamp
import com.lagradost.safefile.SafeFile
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.Serializable
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(UnstableApi::class)
class GeneratorPlayer : FullScreenPlayer() {
    companion object {
        const val NOTIFICATION_ID = 2326
        const val CHANNEL_ID = 7340
        const val STOP_ACTION = "stopcs3"

        private val generators = ConcurrentHashMap<String, VideoGenerator<*>>()
        fun newInstance(
            generator: VideoGenerator<*>,
            index: Int,
            syncData: HashMap<String, String>? = null
        ): Bundle {
            Log.i(TAG, "newInstance = $syncData")
            val uuid = UUID.randomUUID().toString()
            generators[uuid] = generator
            return Bundle().apply {
                putString("uuid", uuid)
                putInt("index", index)
                if (syncData != null) putSerializable("syncData", syncData)
            }
        }

        val subsProviders = subtitleProviders
        val subsProvidersIsActive
            get() = subsProviders.isNotEmpty()
    }


    private var limitTitle = 0
    private var showTitle = false
    private var showName = false
    private var showResolution = false
    private var showMediaInfo = false

    private lateinit var viewModel: PlayerGeneratorViewModel //by activityViewModels()
    private lateinit var sync: SyncViewModel

    private var currentSelectedLink: Pair<ExtractorLink?, ExtractorUri?>? = null
    /** V68: the source-group key of the link being played (see SourceGroups). */
    private var currentSelectedGroupKey: String? = null
    private var currentSelectedSubtitles: SubtitleData? = null
    /** User intent captured while embedded/online subtitle tracks are still loading. */
    private var pendingSubtitleToggle: Boolean? = null
    private val subtitleToggleQueue = SubtitleToggleApplyQueue()
    private var subtitleToggleTimeoutJob: Job? = null
    private val currentMeta: Any? get() = viewModel.state.generatorState?.meta

    private fun filterKdesaSourceLinks(
        links: List<Pair<ExtractorLink?, ExtractorUri?>>
    ): List<Pair<ExtractorLink?, ExtractorUri?>> {
        // V42: user-curated shortlist — Orion, BigBang and pure-language rows
        // preferred. This method also feeds startPlayer()/nextMirror(), so it
        // must NEVER return an empty list for playable content: when a title
        // has none of the shortlisted sources, keep every non-torrent link.
        val nonTorrent = links.filter { (link, _) ->
            link == null || (
                link.type != com.lagradost.cloudstream3.utils.ExtractorLinkType.TORRENT &&
                    link.type != com.lagradost.cloudstream3.utils.ExtractorLinkType.MAGNET
                )
        }
        // V68: drop ONLY the rejected KDesa mirrors and torrents.
        // Everything else stays playable — including the arbitrary names
        // other providers emit ("Sweetfox. Vidout.1080p",
        // "Vidly.multi-dub.1080p"), which are the companion links the
        // merge adds. This method also feeds startPlayer()/nextMirror(),
        // so it must NEVER return an empty list for playable content:
        // when a title has no kept source, keep every non-torrent link.
        val allowed = nonTorrent.filter { (link, _) ->
            link == null || com.lagradost.cloudstream3.ui.result.isKinoPlaybackSource(link.name)
        }
        // V68 + V80: one order everywhere (startPlayer's first pick,
        // nextMirror's fallback chain, the track sheet's source list) —
        // now the Kino V-ladder LEADS: V1 first, then V2, then V3…
        // (Raj: "first play kino v1, if it's not available then kino v2,
        // then kino v3 — always start from low"). The language tier only
        // orders rows within the same server.
        val pool = if (allowed.isNotEmpty()) allowed else nonTorrent
        return pool.sortedWith(
            compareBy<Pair<ExtractorLink?, ExtractorUri?>> { (link, uri) ->
                // V88: the ladder reads the link's NAME. link.source is the
                // API name ("HDHub4u") for every link, so the old compare
                // ranked all of them as one unknown server (tier 999) and
                // the "V1 first" order never happened (Raj: "always play
                // content for small version — kino v1, if it's not
                // available then kino v2, if that is not available also
                // then the others"). The server is what is left of the
                // name after the quality words are stripped ("1080p
                // PlayDrive 1080p" -> "PlayDrive" -> Kino V1), the same
                // chain SourceGroups.group() uses; a name with nothing
                // left falls back to the URL host.
                val linkName = link?.name ?: uri?.name.orEmpty()
                val linkUrl = link?.url ?: uri?.uri?.toString().orEmpty()
                // V89: the shared chain — the track sheet ranks by it too now
                com.lagradost.cloudstream3.ui.player.merge.SourceGroups.serverTier(
                    com.lagradost.cloudstream3.ui.player.merge.SourceGroups.serverToken(linkName, linkUrl)
                )
            }.thenBy { (link, uri) ->
                com.lagradost.cloudstream3.ui.result.kinoLinkLanguageTier(link?.name ?: uri?.name)
            }
        )
    }
    private val nextMeta: Any? get() = viewModel.state.generatorState?.nextMeta

    private var isPlayerActive: AtomicBoolean = AtomicBoolean(false)
    private var isNextEpisode: Boolean = false // this is used to reset the watch time

    private var preferredAutoSelectSubtitles: String? = null // null means do nothing, "" means none
    private val allMeta: List<ResultEpisode>?
        get() = viewModel.state.generatorState?.allMeta?.filterIsInstance<ResultEpisode>()
            ?.map { episode ->
                // Refresh all the episodes watch duration
                getViewPos(episode.id)?.let { data ->
                    episode.copy(position = data.position, duration = data.duration)
                } ?: episode
            }

    private fun setSubtitles(subtitle: SubtitleData?, userInitiated: Boolean): Boolean {
        // If subtitle is changed and user initiated -> Save the language
        if (subtitle != currentSelectedSubtitles && userInitiated) {
            val subtitleLanguageTagIETF = if (subtitle == null) {
                "" // -> No Subtitles
            } else {
                subtitle.getIETF_tag()
            }

            if (subtitleLanguageTagIETF != null) {
                Log.i(TAG, "Set SUBTITLE_AUTO_SELECT_KEY to '$subtitleLanguageTagIETF'")
                setKey(SUBTITLE_AUTO_SELECT_KEY, subtitleLanguageTagIETF)
                preferredAutoSelectSubtitles = subtitleLanguageTagIETF
            }
        }

        currentSelectedSubtitles = subtitle
        //Log.i(TAG, "setSubtitles = $subtitle")
        val requiresReload = player.setPreferredSubtitles(subtitle)
        if (requiresReload && userInitiated && viewModel.generator is DownloadFileGenerator) {
            context?.let { ctx ->
                val position = player.getPosition()
                player.saveData()
                player.reloadPlayer(ctx)
                player.handleEvent(CSPlayerEvent.Play)
                position?.let { player.seekTo(it) }
                Log.i(TAG, "Reloaded downloaded player for manually selected subtitle=${subtitle?.name} position=$position")
            }
        }
        return requiresReload
    }

    override fun embeddedSubtitlesFetched(subtitles: List<SubtitleData>) {
        viewModel.addSubtitles(subtitles.toSet())
    }

    override fun onTracksInfoChanged() {
        val tracks = player.getVideoTracks()
        val currentVideoTrack = tracks.currentVideoTrack
        val height = currentVideoTrack?.height ?: 0
        val width = currentVideoTrack?.width ?: 0
        val quality = when {
            height >= 2160 || width >= 3840 -> "2160p"
            height >= 1080 || width >= 1920 -> "1080p"
            height >= 720 || width >= 1280 -> "720p"
            height >= 480 || width >= 854 -> "480p"
            height > 0 -> "${height}p"
            else -> "Auto"
        }
        playerBinding?.playerTracksBtt?.text = quality
        playerBinding?.playerTracksBtt?.isVisible = true
        (selectTrackDialog as? KinoTrackSheetDialog)?.refreshSelection(currentVideoTrack)
        // V68: the REAL tracks the player sees feed the session cache —
        // this is what kills "Unknown language" on rows whose probe came
        // back empty (keyed by URL and by the link's source group).
        try {
            val url = currentSelectedLink?.first?.url
            val groupKey = currentSelectedGroupKey
            (player as? com.lagradost.cloudstream3.ui.player.CS3IPlayer)?.let { realPlayer ->
                com.lagradost.cloudstream3.ui.player.merge.TrackSessionCache
                    .recordFromPlayer(realPlayer, url, groupKey)
            }
        } catch (cacheError: Exception) {
            Log.e("KinoMerge", "track cache record failed: ${cacheError.message}")
        }
        // Match the sheet choice against both ISO metadata and human labels.
        // This also works for downloaded containers whose track language is not
        // identical to the language stored in the selected link.
        val chosenAudioLanguage = (currentSelectedLink?.second as? ExtractorUri)?.selectedAudioLanguage
            ?: preferredAudioTrackLanguage
        val chosenTrack = findPreferredAudioTrack(chosenAudioLanguage, tracks.allAudioTracks)
        if (chosenTrack != null) {
            player.setPreferredAudioTrack(chosenTrack.language, chosenTrack.id, chosenTrack.formatIndex)
            Log.i("AudioTrack", "chosen=$chosenAudioLanguage matched=${chosenTrack.label ?: chosenTrack.language} applied")
        } else if (chosenAudioLanguage != null && !chosenAudioLanguage.equals("Original", true)) {
            Log.i("AudioTrack", "chosen=$chosenAudioLanguage matched=none no-match-default")
        } else if (preferredAudioTrackLanguage == null) {
            // V68: the user has not chosen a track yet — start multi-audio
            // streams on the preferred language (default Hindi) when its
            // track is present.
            val preferredName = com.lagradost.cloudstream3.ui.result.kinoPreferredAudioLanguage()
            if (preferredName != "Any") {
                val preferredLower = preferredName.lowercase()
                val iso = com.lagradost.cloudstream3.ui.result.kinoPreferredAudioIso(preferredName)
                val match = tracks.allAudioTracks.firstOrNull { track ->
                    listOfNotNull(track.language?.lowercase(), track.label?.lowercase()).any { value ->
                        value == preferredLower ||
                            (iso != null && (value == iso || value.startsWith("$iso-") || value.startsWith("${iso}_")))
                    }
                }
                match?.let { player.setPreferredAudioTrack(it.language, it.id, it.formatIndex) }
            }
        }
        resolvePendingSubtitleToggle()
        updateSubtitleTrackLoading()
        updatePlayerInfo()
    }

    override fun playerStatusChanged() {
        super.playerStatusChanged()
        if (player.getIsPlaying()) {
            viewModel.forceClearCache = false
        }
        resolvePendingSubtitleToggle()
        updateSubtitleTrackLoading()
    }

    private fun noSubtitles(): Boolean {
        return setSubtitles(null, true)
    }

    private fun subtitleTracksReady(subtitles: Set<SubtitleData> = viewModel.state.subtitles): Boolean =
        subtitles.isNotEmpty() ||
            (player as? CS3IPlayer)?.getVideoTracks()?.allTextTracks?.isNotEmpty() == true

    private fun updateSubtitleTrackLoading() {
        val playbackReady = (player as? CS3IPlayer)?.isPlaybackReady ?: true
        (selectSourceDialog as? KinoTrackSheetDialog)?.setSubtitleToggleLoading(
            subtitleToggleQueue.hasPendingIntent || (!subtitleTracksReady() && !playbackReady),
        )
    }

    private fun applyQueuedSubtitleIntent(
        enabled: Boolean,
        subtitles: Set<SubtitleData>,
    ): Boolean {
        val selected = if (!enabled) null else currentSelectedSubtitles?.takeIf { it in subtitles }
            ?: getAutoSelectSubtitle(subtitles, settings = true, downloads = true)
            ?: subtitles.firstOrNull()
            ?: return false
        val position = player.getPosition()
        val requiresReload = setSubtitles(selected, userInitiated = true)
        currentSelectedSubtitles = selected
        if (requiresReload && viewModel.generator !is DownloadFileGenerator) {
            context?.let { ctx ->
                player.saveData()
                player.reloadPlayer(ctx)
                player.handleEvent(CSPlayerEvent.Play)
                position?.let(player::seekTo)
            }
        }
        PlayerTrace.record("subtitle applied enabled=$enabled language=${selected?.languageCode ?: "none"}")
        return true
    }

    private fun scheduleSubtitleToggleTimeout(sheet: KinoTrackSheetDialog) {
        subtitleToggleTimeoutJob?.cancel()
        subtitleToggleTimeoutJob = viewModel.viewModelScope.launch {
            delay(10_000L)
            if (subtitleToggleQueue.hasPendingIntent) {
                val failed = subtitleToggleQueue.cancelPending()
                pendingSubtitleToggle = null
                sheet.setSubtitleToggleLoading(false)
                sheet.refreshSubtitleState(failed.optimisticEnabled)
                Log.w("SubtitleToggle", "failed timeout desired=${failed.desiredEnabled} confirmed=${subtitleToggleQueue.confirmedEnabled}")
                PlayerTrace.record("subtitle toggle failed timeout desired=${failed.desiredEnabled}")
            }
        }
    }

    private fun resolvePendingSubtitleToggle() {
        if (!subtitleToggleQueue.hasQueuedIntent || !subtitleTracksReady()) return
        if ((player as? CS3IPlayer)?.isPlaybackReady != true) return
        // Track discovery and local-file playback can outlive the source sheet.
        // Apply the queued intent regardless; refresh the sheet only when present.
        val sheet = selectSourceDialog as? KinoTrackSheetDialog
        val desired = pendingSubtitleToggle ?: true
        val decision = subtitleToggleQueue.tracksReady(hasTracks = true) ?: return
        if (decision.action != SubtitleToggleAction.APPLY) return
        val applied = applyQueuedSubtitleIntent(desired, viewModel.state.subtitles)
        subtitleToggleQueue.complete(desired, applied)
        pendingSubtitleToggle = null
        subtitleToggleTimeoutJob?.cancel()
        sheet?.setSubtitleToggleLoading(false)
        sheet?.refreshSubtitleState(subtitleToggleQueue.optimisticEnabled)
        if (applied && desired) currentSelectedSubtitles?.let { sheet?.refreshSubtitleSelection(it) }
        val outcome = if (applied) "applied" else "failed"
        Log.i("SubtitleToggle", "$outcome queued enabled=$desired confirmed=${subtitleToggleQueue.confirmedEnabled}")
        PlayerTrace.record("subtitle toggle $outcome queued enabled=$desired confirmed=${subtitleToggleQueue.confirmedEnabled}")
    }

    private fun getPos(): Long {
        val durPos = getViewPos(viewModel.state.generatorState?.id) ?: return 0L
        if (durPos.duration == 0L) return 0L
        // V86: the ≥95% cap is GONE — a movie with "5 minutes left" (or 2
        // minutes, or 1 SECOND) resumes at its REAL saved position instead
        // of restarting from the start (Raj: "even if 1 second is left it
        // should resume there"). The cap was the old "finished titles
        // start over" rule, obsolete since V85 keeps finished titles in
        // Continue Watching with real positions.
        return durPos.position
    }

    private var currentVerifyLink: Job? = null

    private fun loadExtractorJob(extractorLink: ExtractorLink?) {
        currentVerifyLink?.cancel()

        extractorLink?.let { link ->
            currentVerifyLink = ioSafe {
                if (link.extractorData != null) {
                    getApiFromNameNull(link.source)?.extractorVerifierJob(link.extractorData)
                }
            }
        }
    }

    // https://github.com/androidx/media/blob/main/libraries/ui/src/main/java/androidx/media3/ui/PlayerNotificationManager.java#L1517
    private fun createBroadcastIntent(
        action: String,
        context: Context,
        instanceId: Int
    ): PendingIntent {
        val intent: Intent = Intent(action).setPackage(context.packageName)
        intent.putExtra(EXTRA_INSTANCE_ID, instanceId)
        val pendingFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else PendingIntent.FLAG_UPDATE_CURRENT

        return PendingIntent.getBroadcast(context, instanceId, intent, pendingFlags)
    }

    private var cachedPlayerNotificationManager: PlayerNotificationManager? = null

    private fun getMediaNotification(context: Context): PlayerNotificationManager {
        val cache = cachedPlayerNotificationManager
        if (cache != null) return cache
        return PlayerNotificationManager.Builder(
            context,
            NOTIFICATION_ID,
            CHANNEL_ID.toString()
        )
            .setChannelNameResourceId(R.string.player_notification_channel_name)
            .setChannelDescriptionResourceId(R.string.player_notification_channel_description)
            .setMediaDescriptionAdapter(object : MediaDescriptionAdapter {
                override fun getCurrentContentTitle(player: Player): CharSequence {
                    return when (val meta = currentMeta) {
                        is ResultEpisode -> {
                            meta.headerName
                        }

                        is ExtractorUri -> {
                            meta.headerName ?: meta.name
                        }

                        else -> null
                    } ?: "Unknown"
                }

                override fun createCurrentContentIntent(player: Player): PendingIntent? {
                    // Open the app without creating a new task to resume playback seamlessly
                    return PendingIntentCompat.getActivity(
                        context,
                        0,
                        Intent(context, MainActivity::class.java),
                        0,
                        false
                    )
                }

                override fun getCurrentContentText(player: Player): CharSequence? {
                    return when (val meta = currentMeta) {
                        is ResultEpisode -> {
                            meta.name
                        }

                        is ExtractorUri -> {
                            if (meta.headerName == null) {
                                null
                            } else {
                                meta.name
                            }
                        }

                        else -> null
                    }
                }

                override fun getCurrentLargeIcon(
                    player: Player,
                    callback: PlayerNotificationManager.BitmapCallback
                ): Bitmap? {
                    ioSafe {
                        val url = when (val meta = currentMeta) {
                            is ResultEpisode -> {
                                meta.poster
                            }

                            else -> null
                        }
                        // if we have a poster url try with it first
                        if (url != null) {
                            val urlBitmap = context.getImageBitmapFromUrl(url)
                            if (urlBitmap != null) {
                                callback.onBitmap(urlBitmap)
                                return@ioSafe
                            }
                        }

                        // retry several times with a preview in case the preview generator is slow
                        repeat(10) {
                            val preview = this@GeneratorPlayer.player.getPreview(0.5f)
                            if (preview != null) {
                                callback.onBitmap(preview)
                                return@repeat
                            }
                            delay(1000L)
                        }
                    }

                    // return null as we want to use the callback
                    return null
                }
            }).setCustomActionReceiver(object : PlayerNotificationManager.CustomActionReceiver {
                // we have to use a custom action for stop if we want to exit the player instead of just stopping playback
                override fun createCustomActions(
                    context: Context,
                    instanceId: Int
                ): MutableMap<String, NotificationCompat.Action> {
                    return mutableMapOf(
                        STOP_ACTION to NotificationCompat.Action(
                            R.drawable.baseline_stop_24,
                            @SuppressLint("PrivateResource")
                            context.getString(androidx.media3.ui.R.string.exo_controls_stop_description),
                            createBroadcastIntent(STOP_ACTION, context, instanceId)
                        )
                    )
                }

                override fun getCustomActions(player: Player): MutableList<String> {
                    return mutableListOf(STOP_ACTION)
                }

                override fun onCustomAction(player: Player, action: String, intent: Intent) {
                    when (action) {
                        STOP_ACTION -> {
                            exitPlayer()
                        }
                    }
                }
            })
            .setPlayActionIconResourceId(R.drawable.ic_baseline_play_arrow_24)
            .setPauseActionIconResourceId(R.drawable.netflix_pause)
            .setSmallIconResourceId(R.drawable.baseline_headphones_24)
            .setStopActionIconResourceId(R.drawable.baseline_stop_24)
            .setRewindActionIconResourceId(R.drawable.go_back_30)
            .setFastForwardActionIconResourceId(R.drawable.go_forward_30)
            .setNextActionIconResourceId(R.drawable.ic_baseline_skip_next_24)
            .setPreviousActionIconResourceId(R.drawable.baseline_skip_previous_24)
            .build().apply {
                setColorized(true) // Color
                setUseChronometer(true) // Seekbar

                // Don't show the prev episode button
                setUsePreviousAction(false)
                setUsePreviousActionInCompactView(false)

                // Don't show the next episode button
                setUseNextAction(false)
                setUseNextActionInCompactView(false)

                // Show the skip 30s in both modes
                setUseFastForwardAction(true)
                setUseFastForwardActionInCompactView(true)

                // Only show rewind in expanded
                setUseRewindAction(true)
                setUseFastForwardActionInCompactView(false)

                // Use custom stop action
                setUseStopAction(false)
            }
            .also { cachedPlayerNotificationManager = it }
    }

    override fun playerUpdated(player: Any?) {
        super.playerUpdated(player)

        // Cancel the notification when released
        if (player == null) {
            cachedPlayerNotificationManager?.setPlayer(null)
            cachedPlayerNotificationManager = null
            return
        }

        // setup the notification when starting the player
        if (player is ExoPlayer) {
            val ctx = context ?: return
            getMediaNotification(ctx).apply {
                setPlayer(player)
                mMediaSession?.platformToken?.let {
                    setMediaSessionToken(it)
                }
            }
        }
    }

    override fun onDownload(event: DownloadEvent) {
        super.onDownload(event)
        showDownloadProgress(event)
    }

    private fun showDownloadProgress(event: DownloadEvent) {
        activity?.runOnUiThread {
            playerBinding?.downloadedProgress?.apply {
                val indeterminate = event.totalBytes <= 0 || event.downloadedBytes <= 0
                isIndeterminate = indeterminate
                if (!indeterminate) {
                    max = (event.totalBytes / 1000).toInt()
                    progress = (event.downloadedBytes / 1000).toInt()
                }
            }
            playerBinding?.downloadedProgressText.setText(
                txt(
                    R.string.download_size_format,
                    android.text.format.Formatter.formatShortFileSize(
                        context,
                        event.downloadedBytes
                    ),
                    android.text.format.Formatter.formatShortFileSize(context, event.totalBytes)
                )
            )
            val downloadSpeed =
                android.text.format.Formatter.formatShortFileSize(context, event.downloadSpeed)
            playerBinding?.downloadedProgressSpeedText?.text =
                    // todo string fmt
                event.connections?.let { connections ->
                    "%s/s - %d Connections".format(downloadSpeed, connections)
                } ?: downloadSpeed

            // don't display when done
            playerBinding?.downloadedProgressSpeedText?.isGone =
                event.downloadedBytes != 0L && event.downloadedBytes - 1024 >= event.totalBytes
        }
    }

    private fun loadLink(link: VideoLink?, sameEpisode: Boolean) {
        if (link == null) return
        isPlayerActive.set(true)
        // manage UI
        binding?.playerLoadingOverlay?.isVisible = false
        val isTorrent =
            link.first?.type == ExtractorLinkType.MAGNET || link.first?.type == ExtractorLinkType.TORRENT

        playerBinding?.downloadHeader?.isVisible = false
        playerBinding?.downloadHeaderToggle?.isVisible = isTorrent
        if (!isLayout(PHONE)) {
            playerBinding?.downloadBothHeader?.isVisible = isTorrent
        }

        showDownloadProgress(DownloadEvent(0, 0, 0, null))

        uiReset()
        currentSelectedLink = link
        val traceSource = link.first?.name ?: link.second?.name.orEmpty()
        PlayerTrace.record("source change label=${traceSource.take(100)}")
        Log.i("PlayerTrace", "source change label=${traceSource.take(100)}")
        // V68: remember which source group this link belongs to — the
        // track cache records the player's real tracks under it, and the
        // quality sheet offers the group's siblings. Key shape matches
        // SourceGroups.group(): "|<stripped source>".
        currentSelectedGroupKey = try {
            // V86: the key uses the EXACT chain SourceGroups.group() uses —
            // stripQuality(link NAME), and when that strips to nothing, the
            // URL host. (V85 read link.SOURCE first, but that field is the
            // API name like "HDHub4u", which NEVER equals the name-derived
            // group keys — so the Kino V1/V2/V3 provider rows never marked
            // the playing group. Raj: "it doesn't show which provider is
            // selected".)
            val linkName = link.first?.name.orEmpty()
            val stripped = com.lagradost.cloudstream3.ui.player.merge.SourceGroups
                .stripQuality(linkName)
            val host = link.first?.url
                ?.substringAfter("://", "")
                ?.substringBefore("/")
                .orEmpty()
            "|${stripped.ifBlank { host }}"
        } catch (keyError: Exception) {
            Log.e("KinoMerge", "group key failed: ${keyError.message}")
            null
        }
        //  setEpisodes(viewModel.getAllMeta() ?: emptyList())
        setPlayerDimen(null)
        setTitle()
        if (!sameEpisode)
            hasRequestedStamps = false

        loadExtractorJob(link.first)
        // load player
        context?.let { ctx ->
            val (url, uri) = link
            val subtitles = viewModel.state.subtitles
            player.loadPlayer(
                ctx,
                sameEpisode,
                url,
                uri,
                startPosition = if (sameEpisode) null else {
                    if (isNextEpisode) 0L else getPos()
                },
                subtitles,
                (if (sameEpisode) currentSelectedSubtitles else null) ?: getAutoSelectSubtitle(
                    subtitles, settings = true, downloads = true
                ),
                preview = true
            )
        }

        if (!sameEpisode) {
            player.addTimeStamps(emptyList()) // clear stamps
            // Resets subtitle delay, as we watch some other content
            player.setSubtitleOffset(0)
        }
    }

    data class TempMetaData(
        var episode: Int? = null,
        var season: Int? = null,
        var name: String? = null,
        var imdbId: String? = null,
    )

    private fun getMetaData(): TempMetaData {
        val meta = TempMetaData()

        when (val newMeta = currentMeta) {
            is ResultEpisode -> {
                if (!newMeta.tvType.isMovieType()) {
                    meta.episode = newMeta.episode
                    meta.season = newMeta.season
                }
                meta.name = newMeta.headerName
            }

            is ExtractorUri -> {
                if (newMeta.tvType?.isMovieType() == false) {
                    meta.episode = newMeta.episode
                    meta.season = newMeta.season
                }
                meta.name = newMeta.headerName
            }
        }
        return meta
    }

    fun getName(entry: AbstractSubtitleEntities.SubtitleEntity, withLanguage: Boolean): String {
        if (entry.lang.isBlank() || !withLanguage) {
            return entry.name
        }
        val language = fromTagToLanguageName(entry.lang.trim()) ?: entry.lang
        return "$language ${entry.name}"
    }

    override fun openOnlineSubPicker(
        context: Context, loadResponse: LoadResponse?, dismissCallback: (() -> Unit)
    ) {
        val providers = subsProviders.toList()
        val isSingleProvider = subsProviders.size == 1

        val dialog = Dialog(context, R.style.DialogFullscreenPlayer)
        val binding =
            DialogOnlineSubtitlesBinding.inflate(LayoutInflater.from(context), null, false)
        dialog.setContentView(binding.root)
        fixSystemBarsPadding(binding.root)

        var currentSubtitles: List<AbstractSubtitleEntities.SubtitleEntity> = emptyList()
        var currentSubtitle: AbstractSubtitleEntities.SubtitleEntity? = null

        val layout = R.layout.sort_bottom_single_choice_double_text
        val arrayAdapter =
            object : ArrayAdapter<AbstractSubtitleEntities.SubtitleEntity>(dialog.context, layout) {
                fun setHearingImpairedIcon(
                    imageViewEnd: ImageView?, position: Int
                ) {
                    if (imageViewEnd == null) return
                    val isHearingImpaired =
                        currentSubtitles.getOrNull(position)?.isHearingImpaired ?: false

                    val drawableEnd = if (isHearingImpaired) {
                        ContextCompat.getDrawable(
                            context, R.drawable.ic_baseline_hearing_24
                        )?.apply {
                            setTint(
                                ContextCompat.getColor(
                                    context, R.color.textColor
                                )
                            )
                        }
                    } else null

                    imageViewEnd.setImageDrawable(drawableEnd)
                }

                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val view = convertView ?: LayoutInflater.from(context).inflate(layout, null)

                    val item = getItem(position)

                    val mainTextView = view.findViewById<TextView>(R.id.main_text)
                    val secondaryTextView = view.findViewById<TextView>(R.id.secondary_text)
                    val drawableEnd = view.findViewById<ImageView>(R.id.drawable_end)

                    mainTextView?.text = item?.let { getName(it, false) }

                    val language =
                        item?.let { fromTagToLanguageName(it.lang) ?: it.lang } ?: ""
                    val providerSuffix =
                        if (isSingleProvider || item == null) "" else " · ${item.source}"
                    @SuppressLint("SetTextI18n")
                    secondaryTextView?.text = language + providerSuffix

                    setHearingImpairedIcon(drawableEnd, position)
                    return view
                }
            }

        dialog.show()
        binding.cancelBtt.setOnClickListener {
            dialog.dismissSafe()
        }

        binding.subtitleAdapter.choiceMode = AbsListView.CHOICE_MODE_SINGLE
        binding.subtitleAdapter.adapter = arrayAdapter

        binding.subtitleAdapter.setOnItemClickListener { _, _, position, _ ->
            currentSubtitle = currentSubtitles.getOrNull(position) ?: return@setOnItemClickListener
        }

        var currentLanguageTagIETF: String = getAutoSelectLanguageTagIETF()


        fun setSubtitlesList(list: List<AbstractSubtitleEntities.SubtitleEntity>) {
            currentSubtitles = list
            arrayAdapter.clear()
            arrayAdapter.addAll(currentSubtitles)
        }

        val currentTempMeta = getMetaData()

        // bruh idk why it is not correct
        val color =
            ColorStateList.valueOf(context.colorFromAttribute(androidx.appcompat.R.attr.colorAccent))
        binding.searchLoadingBar.progressTintList = color
        binding.searchLoadingBar.indeterminateTintList = color

        observeNullable(viewModel.currentSubtitleYear) {
            // When year is changed search again
            binding.subtitlesSearch.setQuery(binding.subtitlesSearch.query, true)
            binding.yearBtt.text = it?.toString() ?: txt(R.string.none).asString(context)
        }

        binding.yearBtt.setOnClickListener {
            val none = txt(R.string.none).asString(context)
            val currentYear = Calendar.getInstance().get(Calendar.YEAR)
            val earliestYear = 1900

            val years = (currentYear downTo earliestYear).toList()
            val options = listOf(none) + years.map {
                it.toString()
            }

            val selectedIndex = viewModel.currentSubtitleYear.value
                ?.let {
                    // + 1 since none also takes a space
                    years.indexOf(it) + 1
                }
                ?.takeIf { it >= 0 } ?: 0

            activity?.showDialog(
                options,
                selectedIndex,
                txt(R.string.year).asString(context),
                true, {
                }, { index ->
                    viewModel.setSubtitleYear(years.getOrNull(index - 1))
                }
            )
        }

        binding.subtitlesSearch.setOnQueryTextListener(object :
            androidx.appcompat.widget.SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                binding.searchLoadingBar.show()
                ioSafe {
                    val search =
                        SubtitleSearch(
                            query = query ?: return@ioSafe,
                            imdbId = loadResponse?.getImdbId(),
                            tmdbId = loadResponse?.getTMDbId()?.toInt(),
                            malId = loadResponse?.getMalId()?.toInt(),
                            aniListId = loadResponse?.getAniListId()?.toInt(),
                            epNumber = currentTempMeta.episode,
                            seasonNumber = currentTempMeta.season,
                            lang = currentLanguageTagIETF.ifBlank { null },
                            year = viewModel.currentSubtitleYear.value
                        )

                    // TODO Make ui a lot better, like search with tabs
                    val results = providers.amap {
                        when (val response = Resource.fromResult(it.search(search))) {
                            is Resource.Success -> {
                                response.value
                            }

                            is Resource.Loading -> {
                                emptyList()
                            }

                            is Resource.Failure -> {
                                showToast(response.errorString)
                                emptyList()
                            }
                        }
                    }
                    val max = results.maxOfOrNull { it.size } ?: return@ioSafe

                    // very ugly
                    val items = ArrayList<AbstractSubtitleEntities.SubtitleEntity>()
                    val arrays = results.size
                    for (index in 0 until max) {
                        for (i in 0 until arrays) {
                            items.add(results[i].getOrNull(index) ?: continue)
                        }
                    }

                    // ugly ik
                    activity?.runOnUiThread {
                        setSubtitlesList(items)
                        binding.searchLoadingBar.hide()
                    }
                }

                return true
            }

            override fun onQueryTextChange(newText: String?): Boolean {
                return true
            }
        })

        binding.searchFilter.setOnClickListener { view ->
            val languagesTagName =
                languages
                    .map { Pair(it.IETF_tag, it.nameNextToFlagEmoji()) }
                    .sortedBy {
                        it.second.substringAfter("\u00a0").lowercase()
                    } // name ignoring flag emoji
            val (langTagsIETF, langNames) = languagesTagName.unzip()

            activity?.showDialog(
                langNames,
                langTagsIETF.indexOf(currentLanguageTagIETF),
                view?.context?.getString(R.string.subs_subtitle_languages)
                    ?: return@setOnClickListener,
                true,
                { }) { index ->
                currentLanguageTagIETF = langTagsIETF[index]
                binding.subtitlesSearch.setQuery(binding.subtitlesSearch.query, true)
            }
        }

        binding.applyBtt.setOnClickListener {
            currentSubtitle?.let { currentSubtitle ->
                providers.firstOrNull { it.idPrefix == currentSubtitle.idPrefix }?.let { api ->
                    ioSafe {
                        when (val apiResource =
                            Resource.fromResult(api.resource(currentSubtitle))) {
                            is Resource.Success -> {
                                val subtitles = apiResource.value.getSubtitles().map { resource ->
                                    SubtitleData(
                                        originalName = resource.name ?: getName(
                                            currentSubtitle,
                                            true
                                        ),
                                        nameSuffix = "",
                                        url = resource.url,
                                        origin = resource.origin,
                                        mimeType = resource.url.toSubtitleMimeType(),
                                        headers = currentSubtitle.headers,
                                        languageCode = currentSubtitle.lang
                                    )
                                }
                                if (subtitles.isEmpty()) {
                                    showToast(R.string.no_subtitles)
                                    return@ioSafe
                                }
                                runOnMainThread {
                                    addAndSelectSubtitles(*subtitles.toTypedArray())
                                }
                            }

                            is Resource.Failure -> {
                                showToast(apiResource.errorString)
                            }

                            is Resource.Loading -> {
                                // not possible
                            }
                        }
                    }
                }
            }
            dialog.dismissSafe()
        }

        dialog.setOnDismissListener {
            dismissCallback.invoke()
        }

        dialog.show()
        binding.subtitlesSearch.setQuery(currentTempMeta.name, true)
        //TODO: Set year text from currently loaded movie on Player
        //dialog.subtitles_search_year?.setText(currentTempMeta.year)
    }

    private fun openSubPicker() {
        try {
            subsPathPicker.launch(
                arrayOf(
                    "text/plain",
                    "text/str",
                    "application/octet-stream",
                    MimeTypes.TEXT_UNKNOWN,
                    MimeTypes.TEXT_VTT,
                    MimeTypes.TEXT_SSA,
                    MimeTypes.APPLICATION_TTML,
                    MimeTypes.APPLICATION_MP4VTT,
                    MimeTypes.APPLICATION_SUBRIP,
                )
            )
        } catch (e: Exception) {
            logError(e)
        }
    }

    @MainThread
    private fun addAndSelectSubtitles(
        vararg subtitleData: SubtitleData
    ) {
        if (subtitleData.isEmpty()) return
        val ctx = context ?: return
        val selectedSubtitle = subtitleData.first()
        viewModel.addSubtitles(subtitleData.toSet())

        // this is used instead of observe(viewModel._currentSubs), because observe is too slow
        player.setActiveSubtitles(viewModel.state.subtitles)

        // Save current time as to not reset player to 00:00
        player.saveData()
        player.reloadPlayer(ctx)

        setSubtitles(selectedSubtitle, false)

        selectSourceDialog?.dismissSafe()
        selectSourceDialog = null

        showToast(
            String.format(ctx.getString(R.string.player_loaded_subtitles), selectedSubtitle.name),
            Toast.LENGTH_LONG
        )
    }

    // Open file picker
    private val subsPathPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            safe {
                // It lies, it can be null if file manager quits.
                if (uri == null) return@safe
                val ctx = context ?: CloudStreamApp.context ?: return@safe
                // RW perms for the path
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )

                val file = SafeFile.fromUri(ctx, uri)
                val fileName = file?.name()
                println("Loaded subtitle file. Selected URI path: $uri - Name: $fileName")
                // DO NOT REMOVE THE FILE EXTENSION FROM NAME, IT'S NEEDED FOR MIME TYPES
                val name = fileName ?: uri.toString()

                val subtitleData = SubtitleData(
                    name,
                    "",
                    uri.toString(),
                    SubtitleOrigin.DOWNLOADED_FILE,
                    name.toSubtitleMimeType(),
                    emptyMap(),
                    null
                )

                addAndSelectSubtitles(subtitleData)
            }
        }

    /** Will toast both when an error is found and when a subtitle is selected,
     * so only use from a user click and not a background process */
    private fun addFirstSub(query: SubtitleSearch) =
        viewModel.viewModelScope.launch {
            // async should not have a race condition if they are on the same group
            var hasSelectASubtitle = false

            // first come first served with these subtitles
            // we might want to change it to prefer different sources when used multiple times,
            // however caching might make this random after the first click too
            subsProviders.toList().amap { provider ->
                val success = when (val result = Resource.fromResult(
                    provider.search(
                        query = query
                    )
                )) {
                    is Resource.Failure -> {
                        // scope might cancel, so we do an extra check
                        if (this.isActive) {
                            showToast("${provider.idPrefix}${result.errorString}")
                        }
                        return@amap
                    }

                    is Resource.Loading -> {
                        // unreachable
                        return@amap
                    }

                    is Resource.Success -> {
                        result.value
                    }
                }

                // try to add every subtitle until we have added a new subtitle file
                for (subtitleEntry in success) {
                    if (hasSelectASubtitle || !this.isActive) {
                        break
                    }

                    val subtitleResources = provider.resource(subtitleEntry).getOrNull() ?: continue

                    val subtitles = subtitleResources.getSubtitles().map { resource ->
                        SubtitleData(
                            originalName = resource.name ?: getName(subtitleEntry, true),
                            nameSuffix = "",
                            url = resource.url,
                            origin = resource.origin,
                            mimeType = resource.url.toSubtitleMimeType(),
                            headers = subtitleEntry.headers,
                            languageCode = subtitleEntry.lang,
                        )
                    }

                    // checks for both a race condition and if any of the subs generated is new
                    if (this.isActive && !viewModel.state.subtitles.containsAll(subtitles) && !hasSelectASubtitle) {
                        hasSelectASubtitle = true
                        runOnMainThread {
                            addAndSelectSubtitles(*subtitles.toTypedArray())
                        }
                        break
                    }
                }
            }
            // maybe better error here?
            if (!hasSelectASubtitle && this.isActive) {
                showToast(R.string.no_subtitles)
            }
        }


    /** V68: the audio/source sheet opens idempotently — an already-open
     *  or already-opening sheet swallows extra taps while the video is
     *  still loading, and the heavy labels run off the main thread. */
    private var trackSheetOpening = false

    private fun showTrackSheet(initialSubtitles: Boolean) {
        val ctx = context ?: return
        if (trackSheetOpening || selectSourceDialog?.isShowing == true) return
        trackSheetOpening = true
        try {
            currentSelectedSubtitles = player.getCurrentPreferredSubtitle()
            var subtitleSelection = currentSelectedSubtitles
            subtitleToggleTimeoutJob?.cancel()
            pendingSubtitleToggle = null
            subtitleToggleQueue.sync(subtitleSelection != null)
            val availableSubtitles = sortSubs(viewModel.state.subtitles)
                .filterNot {
                    it.origin == SubtitleOrigin.URL &&
                            it.nameSuffix.isBlank() &&
                            it.originalName.isBlank()
                }
                .distinctBy {
                    it.originalName + it.nameSuffix.takeIf { suffix -> suffix.isNotBlank() }.orEmpty()
                }
            val tracks = player.getVideoTracks()
            val links = filterKdesaSourceLinks(viewModel.state.sortLinks(currentQualityProfile))
            // V68: smart merge — labeled, grouped rows; empty when the
            // merge is OFF and the sheet keeps its V67 rendering.
            val mergeRows = try {
                if (com.lagradost.cloudstream3.ui.player.merge.KinoMergeSettings.isEnabled()) {
                    com.lagradost.cloudstream3.ui.player.merge.SmartMergeManager.sourceRows(links)
                } else emptyList()
            } catch (mergeError: Exception) {
                Log.e("KinoMerge", "sourceRows failed: ${mergeError.message}")
                emptyList()
            }

            lateinit var sheet: KinoTrackSheetDialog
            sheet = KinoTrackSheetDialog(
                context = ctx,
                mode = KinoTrackSheetDialog.Mode.AUDIO_SUBTITLES,
                audioTracks = tracks.allAudioTracks,
                sources = links,
                sourceRows = mergeRows,
                selectedSource = currentSelectedLink,
                // V85: the playing link's GROUP key — the merged rows carry
                // their group's BEST link, which is not necessarily the
                // member actually playing (the 480p sibling), so the row
                // marks itself by GROUP, not by URL.
                selectedSourceGroupKey = currentSelectedGroupKey,
                subtitles = availableSubtitles,
                selectedAudio = tracks.currentAudioTrack,
                selectedSubtitle = subtitleSelection,
                initialSubtitlesEnabled = subtitleSelection != null,
                initialSubtitleLoading = !subtitleTracksReady() &&
                    (player as? CS3IPlayer)?.isPlaybackReady == false,
                initialSubtitles = initialSubtitles,
                onAudioSelected = { track ->
                    player.setPreferredAudioTrack(track.language, track.id, track.formatIndex)
                },
                onSourceSelected = { link ->
                    loadLink(link, true)
                },
                onSubtitleSelected = { subtitle ->
                    setSubtitles(subtitle, true)
                    currentSelectedSubtitles = subtitle
                    subtitleSelection = subtitle
                    sheet.refreshSubtitleSelection(subtitle)
                },
                onSubtitlesToggled = { enabled ->
                    Log.i("SubtitleToggle", "tap enabled=$enabled tracksReady=${subtitleTracksReady()}")
                    PlayerTrace.record("subtitle toggle tap enabled=$enabled")
                    if (enabled && subtitleSelection != null) currentSelectedSubtitles = subtitleSelection
                    if (!enabled) subtitleSelection = currentSelectedSubtitles ?: subtitleSelection
                    val decision = subtitleToggleQueue.request(
                        enabled,
                        tracksReady = subtitleTracksReady() || !enabled,
                    )
                    when (decision.action) {
                        SubtitleToggleAction.QUEUED -> {
                            pendingSubtitleToggle = enabled
                            sheet.setSubtitleToggleLoading(true)
                            sheet.refreshSubtitleState(decision.optimisticEnabled)
                            Log.i("SubtitleToggle", "queued enabled=$enabled")
                            PlayerTrace.record("subtitle toggle queued enabled=$enabled")
                            scheduleSubtitleToggleTimeout(sheet)
                            true
                        }
                        SubtitleToggleAction.APPLY -> {
                            val applied = applyQueuedSubtitleIntent(enabled, viewModel.state.subtitles)
                            subtitleToggleQueue.complete(enabled, applied)
                            if (applied) {
                                pendingSubtitleToggle = null
                                subtitleToggleTimeoutJob?.cancel()
                                sheet.setSubtitleToggleLoading(false)
                                if (enabled) {
                                    currentSelectedSubtitles?.let {
                                        subtitleSelection = it
                                        sheet.refreshSubtitleSelection(it)
                                    }
                                } else sheet.refreshSubtitleState(false)
                            } else {
                                sheet.refreshSubtitleState(subtitleToggleQueue.optimisticEnabled)
                            }
                            val outcome = if (applied) "applied" else "failed"
                            Log.i("SubtitleToggle", "$outcome enabled=$enabled confirmed=${subtitleToggleQueue.confirmedEnabled}")
                            PlayerTrace.record("subtitle toggle $outcome enabled=$enabled confirmed=${subtitleToggleQueue.confirmedEnabled}")
                            applied
                        }
                        SubtitleToggleAction.NO_OP -> {
                            sheet.refreshSubtitleState(decision.optimisticEnabled)
                            Log.i("SubtitleToggle", "confirmed enabled=${decision.optimisticEnabled}")
                            true
                        }
                        SubtitleToggleAction.FAILED -> {
                            sheet.refreshSubtitleState(decision.optimisticEnabled)
                            Log.w("SubtitleToggle", "failed enabled=$enabled confirmed=${subtitleToggleQueue.confirmedEnabled}")
                            PlayerTrace.record("subtitle toggle failed enabled=$enabled")
                            false
                        }
                    }
                },
                onSearchOnline = {
                    sheet.dismiss()
                    selectSourceDialog = null
                    openOnlineSubPicker(ctx, viewModel.state.generatorState?.response) {}
                },
                onSubtitleSettings = {
                    safe {
                        val subtitlesFragment = SubtitlesFragment().apply { systemBarsAddPadding = true }
                        subtitlesFragment.show(parentFragmentManager, "SubtitleSettings")
                    }
                },
            )
            selectSourceDialog = sheet
            sheet.setOnDismissListener { selectSourceDialog = null; trackSheetOpening = false }
            sheet.show()
            // V70: the probe was never actually run before — warm the top
            // links' shapes NOW so the late refresh pass has real
            // languages/heights to label the rows with (kills "Hindi +
            // English" defaults when the playlist can be read).
            ioSafe {
                try {
                    com.lagradost.cloudstream3.ui.player.merge.SmartMergeManager.warmShapes(links)
                } catch (warmError: Exception) {
                    Log.e("KinoMerge", "warmShapes failed: ${warmError.message}")
                }
                try {
                    kotlinx.coroutines.delay(400L)
                    if (selectSourceDialog?.isShowing == true) {
                        val refreshedRows =
                            com.lagradost.cloudstream3.ui.player.merge.SmartMergeManager
                                .sourceRows(links)
                        runOnMainThread {
                            if (selectSourceDialog?.isShowing == true && refreshedRows.isNotEmpty()) {
                                (selectSourceDialog as? KinoTrackSheetDialog)
                                    ?.updateSourceRows(refreshedRows)
                            }
                        }
                    }
                } catch (refreshError: Exception) {
                    Log.e("KinoMerge", "sheet refresh failed: ${refreshError.message}")
                } finally {
                    trackSheetOpening = false
                }
            }
        } catch (e: Exception) {
            trackSheetOpening = false
            logError(e)
        }
    }
    override fun showMirrorsDialogue() {
        showTrackSheet(initialSubtitles = false)
    }

    override fun showSubtitlesDialogue() {
        showTrackSheet(initialSubtitles = true)
    }

    override fun showTracksDialogue() {
        val ctx = context ?: return
        try {
            val tracks = player.getVideoTracks()
            val videoTracks = tracks.allVideoTracks.sortedBy { it.height?.let { height -> -height } ?: 0 }
            // V68 (Option B): for a grouped source the quality sheet shows
            // the group's SIBLING qualities — picking one swaps the media
            // item to that sibling link, seeks to the same position and
            // re-selects the same audio language. The menu is never shrunk
            // to the picked quality: every sibling stays listed.
            val mergeOn =
                com.lagradost.cloudstream3.ui.player.merge.KinoMergeSettings.isEnabled()
            val groupChoices = if (mergeOn) {
                val members = currentGroupMembers()
                if (members.size > 1) {
                    com.lagradost.cloudstream3.ui.player.merge.QualitySwap
                        .qualityChoicesMemberList(members)
                } else null
            } else null
            lateinit var sheet: KinoTrackSheetDialog
            sheet = KinoTrackSheetDialog(
                context = ctx,
                mode = KinoTrackSheetDialog.Mode.QUALITY,
                videoTracks = videoTracks,
                selectedVideo = tracks.currentVideoTrack,
                qualityChoices = groupChoices,
                // V85: the sheet opens with the PLAYING link's sibling row
                // already marked (Raj: "in quality it doesn't show which
                // quality is selected although it's 480p selected unless I
                // tap any quality"). Before, selectedSource defaulted to
                // null so no sibling row ever showed its selection.
                selectedSource = currentSelectedLink,
                onQualityChoice = { choice ->
                    swapToSibling(choice)
                },
                onVideoSelected = { track ->
                    val width = track.width ?: NO_VALUE
                    val height = track.height ?: NO_VALUE
                    if (width != NO_VALUE && height != NO_VALUE) {
                        player.setMaxVideoSize(width, height, track.id)
                    }
                },
            )
            selectTrackDialog = sheet
            sheet.setOnDismissListener { selectTrackDialog = null }
            sheet.show()
        } catch (e: Exception) {
            logError(e)
        }
    }

    /**
     * V68: the members of the group the current link belongs to (same
     * quality-stripped source), empty when merge is OFF or the current
     * link stands alone. Used by the quality sheet's sibling list.
     */
    private fun currentGroupMembers(): List<VideoLink> {
        if (!com.lagradost.cloudstream3.ui.player.merge.KinoMergeSettings.isEnabled()) {
            return emptyList()
        }
        return try {
            val links = filterKdesaSourceLinks(viewModel.state.sortLinks(currentQualityProfile))
            val groups = com.lagradost.cloudstream3.ui.player.merge.SourceGroups.group(links)
            groups.firstOrNull { group -> group.members.any { it == currentSelectedLink } }
                ?.members.orEmpty()
        } catch (error: Exception) {
            Log.e("KinoMerge", "currentGroupMembers failed: ${error.message}")
            emptyList()
        }
    }

    /**
     * V68 (Option B): swap to a sibling quality of the same source group.
     * Keeps the playback POSITION and the chosen AUDIO language, and the
     * quality menu never shrinks — the group's siblings stay listed.
     */
    private fun swapToSibling(choice: VideoLink) {
        try {
            val position = player.getPosition() ?: 0L
            val keepLanguage = player.getVideoTracks().currentAudioTrack?.language
            Log.i(
                "KinoMerge",
                "Quality swap: ${choice.first?.name} (position=$position, language=$keepLanguage)"
            )
            loadLink(choice, true)
            // Keep the same audio language WITHOUT overwriting the user's
            // saved preferredAudioTrackLanguage — the in-player selection only.
            if (keepLanguage != null) {
                player.setPreferredAudioTrack(keepLanguage, null, null)
            }
            runOnMainThread {
                try {
                    if (position > 0) player.seekTo(position)
                } catch (seekError: Exception) {
                    Log.e("KinoMerge", "swap seek failed: ${seekError.message}")
                }
            }
        } catch (error: Exception) {
            Log.e("KinoMerge", "swapToSibling failed: ${error.message}")
        }
    }
    override fun playbackStalled(positionMs: Long, retryAction: () -> Unit) {
        val root = playerBinding?.root ?: return
        Snackbar.make(root, "Playback stalled — tap to retry", Snackbar.LENGTH_INDEFINITE)
            .setAction("Retry") {
                PlayerTrace.record("retry tap position=$positionMs")
                retryAction()
            }
            .show()
    }

    override fun playerError(exception: Throwable) {
        val currentUrl =
            currentSelectedLink?.let { it.first?.url ?: it.second?.uri?.toString() } ?: "unknown"
        val headers = currentSelectedLink?.first?.headers?.toString() ?: "none"
        val referer = currentSelectedLink?.first?.referer ?: "none"
        Log.e(
            TAG,
            "playerError: $currentSelectedLink, " +
                    "type=${exception::class.java.canonicalName}, " +
                    "message=${exception.message}, url=$currentUrl, headers=$headers, " +
                    "referer=$referer, position=${player.getPosition() ?: "unknown"}, " +
                    "duration=${player.getDuration() ?: "unknown"}, " +
                    "isPlaying=${player.getIsPlaying()}", exception
        )

        if (!hasNextMirror()) {
            viewModel.forceClearCache = true
        }
        super.playerError(exception)
    }

    private fun noLinksFound() {
        viewModel.forceClearCache = true

        showToast(R.string.no_links_found_toast, Toast.LENGTH_SHORT)
        activity?.popCurrentPage()
    }

    private fun startPlayer() {
        // We don't want double load when you skip loading
        if (isPlayerActive.get()) {
            return
        }

        val links = filterKdesaSourceLinks(viewModel.state.sortLinks(currentQualityProfile))
        if (links.isEmpty()) {
            noLinksFound()
            return
        }
        // Atomic operation to prevent double loading
        if (!isPlayerActive.compareAndSet(false, true)) {
            return
        }
        loadLink(links.first(), false)
        showPlayerMetadata()
    }

    private fun showPlayerMetadata() {
        val overlay = playerBinding?.playerMetadataScrim ?: return

        val titleView = overlay.findViewById<TextView>(R.id.player_movie_title)
        val logoView = overlay.findViewById<ImageView>(R.id.player_movie_logo)
        val metaView = overlay.findViewById<TextView>(R.id.player_movie_meta)
        val descView = overlay.findViewById<TextView>(R.id.player_movie_overview)

        val load = viewModel.state.generatorState?.response ?: return
        val episode = currentMeta as? ResultEpisode
        titleView.text = load.name

        bindLogo(
            url = load.logoUrl,
            headers = load.posterHeaders,
            titleView = titleView,
            logoView = logoView
        )

        val meta = arrayOf(
            load.tags?.takeIf { it.isNotEmpty() }?.joinToString(", "),
            load.year?.toString(),
            if (!load.type.isMovieType())
                context?.getShortSeasonText(
                    episode = episode?.episode,
                    season = episode?.season
                )
            else null,
            load.score?.let { "⭐ $it" }
        ).filterNotNull()
            .joinToString(" • ")

        metaView.text = meta
        metaView.isVisible = meta.isNotBlank()


        val description = load.plot

        if (!description.isNullOrBlank()) {
            descView.isVisible = true
            descView.text = description
        } else {
            descView.isVisible = false

        }
    }

    override fun nextEpisode() {
        if (viewModel.hasNextEpisode() == true) {
            isNextEpisode = true
            releasePlayer()
            viewModel.loadLinksNext()
        }
    }

    override fun prevEpisode() {
        if (viewModel.hasPrevEpisode() == true) {
            isNextEpisode = true
            releasePlayer()
            viewModel.loadLinksPrev()
        }
    }

    override fun hasNextMirror(): Boolean {
        val links = filterKdesaSourceLinks(viewModel.state.sortLinks(currentQualityProfile))
        return links.isNotEmpty() && links.indexOf(currentSelectedLink) + 1 < links.size
    }

    override fun nextMirror() {
        val links = filterKdesaSourceLinks(viewModel.state.sortLinks(currentQualityProfile))
        if (links.isEmpty()) {
            noLinksFound()
            return
        }

        val newIndex = links.indexOf(currentSelectedLink) + 1
        if (newIndex >= links.size) {
            noLinksFound()
            return
        }

        loadLink(links[newIndex], true)
    }

    override fun onDestroy() {
        ResultFragment.updateUI()
        currentVerifyLink?.cancel()
        super.onDestroy()
    }

    var maxEpisodeSet: Int? = null
    var hasRequestedStamps: Boolean = false
    override fun playerPositionChanged(position: Long, duration: Long) {
        // Don't save livestream data
        if ((currentMeta as? ResultEpisode)?.tvType?.isLiveStream() == true) return

        // Don't save NSFW data
        if ((currentMeta as? ResultEpisode)?.tvType == TvType.NSFW) return

        if (duration <= 0L) return // idk how you achieved this, but div by zero crash
        if (!hasRequestedStamps) {
            hasRequestedStamps = true
            val fetchStamps = context?.let { ctx ->
                val settingsManager = PreferenceManager.getDefaultSharedPreferences(ctx)
                settingsManager.getBoolean(
                    ctx.getString(R.string.enable_skip_op_from_database),
                    true
                )
            } ?: true
            if (fetchStamps)
                viewModel.loadStamps(duration)
        }

        val percentage = position * 100L / duration

        DataStoreHelper.setViewPosAndResume(
            viewModel.state.generatorState?.id,
            position,
            duration,
            currentMeta,
            nextMeta
        )

        var isOpVisible = false
        when (val meta = currentMeta) {
            is ResultEpisode -> {
                if (percentage >= UPDATE_SYNC_PROGRESS_PERCENTAGE && (maxEpisodeSet
                        ?: -1) < meta.episode
                ) {
                    context?.let { ctx ->
                        val settingsManager = PreferenceManager.getDefaultSharedPreferences(ctx)
                        if (settingsManager.getBoolean(
                                ctx.getString(R.string.episode_sync_enabled_key), true
                            )
                        ) maxEpisodeSet = meta.episode
                        sync.modifyMaxEpisode(meta.totalEpisodeIndex ?: meta.episode)
                    }
                }

                if (meta.tvType.isAnimeOp()) isOpVisible = percentage < SKIP_OP_VIDEO_PERCENTAGE
            }
        }

        playerBinding?.playerSkipOp?.isVisible = isOpVisible

        when {
            isLayout(PHONE) ->
                playerBinding?.playerSkipEpisode?.isVisible =
                    !isOpVisible && viewModel.hasNextEpisode() == true

            else -> {
                val hasNextEpisode = viewModel.hasNextEpisode() == true
                playerBinding?.playerGoForward?.isVisible = hasNextEpisode
                playerBinding?.playerGoForwardRoot?.isVisible = hasNextEpisode
            }

        }

        if (percentage >= PRELOAD_NEXT_EPISODE_PERCENTAGE) {
            viewModel.preLoadNextLinks()
        }
    }

    private fun getAutoSelectSubtitle(
        subtitles: Set<SubtitleData>, settings: Boolean, downloads: Boolean
    ): SubtitleData? {
        val langCode = preferredAutoSelectSubtitles?.takeIf { it.isNotBlank() } ?: return null
        if (downloads) {
            sortSubs(subtitles).firstOrNull {
                it.origin == SubtitleOrigin.DOWNLOADED_FILE && it.matchesLanguageCode(
                    langCode
                )
            }?.let { return it }
        }

        if (!settings) return null

        return sortSubs(subtitles).firstOrNull { it.matchesLanguageCode(langCode) }
    }

    private fun autoSelectFromSettings(): Boolean {
        // auto select subtitle based on settings
        val langCode = preferredAutoSelectSubtitles
        val current = player.getCurrentPreferredSubtitle()
        val isDownloadedFile = viewModel.generator is DownloadFileGenerator
        val currentMatches = current?.let { langCode == null || it.matchesLanguageCode(langCode) } == true
        Log.i(TAG, "autoSelectFromSettings current=$current preferred=$langCode downloadedFile=$isDownloadedFile")
        context?.let { ctx ->
            if (isDownloadedFile && current?.origin == SubtitleOrigin.URL) {
                Log.i(TAG, "Skipping URL-origin subtitle for local downloaded video")
            }
            // Only use the player preferred subtitle if it matches the available language
            if (currentMatches && (!isDownloadedFile || current?.origin == SubtitleOrigin.DOWNLOADED_FILE)) {
                if (setSubtitles(current, false)) {
                    player.saveData()
                    player.reloadPlayer(ctx)
                    player.handleEvent(CSPlayerEvent.Play)
                    Log.i(TAG, "Auto-selected current subtitle and reloaded player")
                    return true
                }
            } else if (!langCode.isNullOrEmpty()) {
                getAutoSelectSubtitle(
                    viewModel.state.subtitles,
                    settings = !isDownloadedFile,
                    downloads = isDownloadedFile
                )?.let { sub ->
                    if (setSubtitles(sub, false)) {
                        player.saveData()
                        player.reloadPlayer(ctx)
                        player.handleEvent(CSPlayerEvent.Play)
                        Log.i(TAG, "Auto-selected subtitle=${sub.name} origin=${sub.origin} and reloaded player")
                        return true
                    }
                }
            }
        }
        Log.i(TAG, "No settings subtitle auto-selected")
        return false
    }

    private fun autoSelectFromDownloads() {
        val current = player.getCurrentPreferredSubtitle()
        if (current?.origin == SubtitleOrigin.DOWNLOADED_FILE) {
            Log.i(TAG, "Keeping currently selected downloaded subtitle=${current.name}")
            return
        }
        val sub = getAutoSelectSubtitle(
            viewModel.state.subtitles,
            settings = false,
            downloads = true,
        ) ?: return
        val ctx = context ?: return
        if (!setSubtitles(sub, false)) {
            Log.i(TAG, "Downloaded subtitle=${sub.name} could not be selected")
            return
        }
        player.saveData()
        player.reloadPlayer(ctx)
        player.handleEvent(CSPlayerEvent.Play)
        Log.i(TAG, "Auto-selected downloaded subtitle=${sub.name} and reloaded player")
    }

    private fun autoSelectSubtitles() {
        //Log.i(TAG, "autoSelectSubtitles")
        if (preferredAutoSelectSubtitles == "") {
            Log.i(TAG, "Subtitle auto-selection skipped: explicit None preference")
            return
        }
        safe {
            if (!autoSelectFromSettings()) {
                autoSelectFromDownloads()
            }
        }
    }

    private fun getHeaderName(): String? {
        return when (val meta = currentMeta) {
            is ResultEpisode -> meta.headerName
            is ExtractorUri -> meta.headerName
            else -> null
        }
    }

    private fun getPlayerVideoTitle(): String {
        var headerName: String? = null
        var subName: String? = null
        var episode: Int? = null
        var season: Int? = null
        var tvType: TvType? = null

        when (val meta = currentMeta) {
            is ResultEpisode -> {
                headerName = meta.headerName
                subName = meta.name
                episode = meta.episode
                season = meta.season
                tvType = meta.tvType
            }

            is ExtractorUri -> {
                headerName = meta.headerName
                fun titleCaseFilename(value: String): String = value
                    .substringBeforeLast('.')
                    .replace(Regex("\\.(master|audio)$", RegexOption.IGNORE_CASE), "")
                    .replace('_', ' ')
                    .split(Regex("\\s+"))
                    .filter(String::isNotBlank)
                    .joinToString(" ") { it.replaceFirstChar { char -> char.uppercase() } }
                val pathName = (meta.relativePath ?: meta.basePath)
                    ?.substringAfterLast('/')
                    ?.substringAfterLast('\\')
                    ?.takeIf { it.isNotBlank() }
                    ?.let(::titleCaseFilename)
                val uriName = meta.uri
                    .takeIf { it != android.net.Uri.EMPTY }
                    ?.lastPathSegment
                    ?.takeIf { it.isNotBlank() }
                    ?.let(::titleCaseFilename)
                subName = sequenceOf(meta.name, meta.displayName, meta.headerName, pathName, uriName)
                    .mapNotNull { it?.trim()?.takeIf(String::isNotBlank) }
                    .firstOrNull()
                    ?: context?.getString(R.string.downloaded_file)
                    ?: "Downloaded file"
                episode = meta.episode
                season = meta.season
                tvType = meta.tvType
            }
        }
        context?.let { ctx ->
            //Generate video title
            val playerVideoTitle = if (headerName != null) {
                (headerName + if (tvType.isEpisodeBased() && episode != null) if (season == null) " - ${
                    ctx.getString(
                        R.string.episode
                    )
                } $episode"
                else " \"${ctx.getString(R.string.season_short)}${season}:${
                    ctx.getString(
                        R.string.episode_short
                    )
                }${episode}\""
                else "") + if (subName.isNullOrBlank() || subName == headerName) "" else " - $subName"
            } else subName.orEmpty()
            return playerVideoTitle
        }
        return ""
    }

    fun setTitle() {
        var playerVideoTitle = getPlayerVideoTitle()

        //Hide title, if set in setting
        if (limitTitle < 0) {
            playerBinding?.playerVideoTitle?.visibility = View.GONE
        } else {
            //Truncate video title if it exceeds limit
            val differenceInLength = playerVideoTitle.length - limitTitle
            val margin = 3 //If the difference is smaller than or equal to this value, ignore it
            if (limitTitle > 0 && differenceInLength > margin) {
                playerVideoTitle = playerVideoTitle.substring(0, limitTitle - 1) + "..."
            }
        }
        val isFiller: Boolean? = (currentMeta as? ResultEpisode)?.isFiller

        playerBinding?.playerEpisodeFillerHolder?.isVisible = isFiller ?: false
        playerBinding?.playerVideoTitle?.text = playerVideoTitle
    }

    fun setPlayerDimen(widthHeight: Pair<Int, Int>?) {
        // Resolution/provider metadata is intentionally hidden from the phone player UI.
    }


    private fun videoCodecName(mime: String?): String? {
        val m = mime?.lowercase() ?: return null
        return when {
            m.contains("avc") || m.contains("h264") -> "AVC"
            m.contains("hevc") || m.contains("h265") -> "HEVC"
            m.contains("av1") -> "AV1"
            m.contains("vp9") -> "VP9"
            m.contains("vp8") -> "VP8"
            "/" in m -> m.substringAfter("/").uppercase()
            else -> m.uppercase()
        }
    }

    private fun audioCodecName(mime: String?): String {
        val m = mime?.lowercase()?.trim().orEmpty()
        if (m.isBlank()) return ""
        return when {
            m.contains("eac3-joc") -> "Dolby Atmos"
            m.contains("truehd") -> "TrueHD"
            m.contains("eac3") -> "E-AC3"
            m.contains("ac-3") || m.contains("ac3") -> "AC3"
            m.contains("aac") || m.contains("mp4a") -> "AAC"
            m.contains("opus") -> "Opus"
            m.contains("vorbis") -> "Vorbis"
            m.contains("mp3") -> "MP3"
            m.contains("flac") -> "FLAC"
            m.contains("dts") -> "DTS"
            m.contains("pcm") -> "PCM"
            m.contains("alac") -> "ALAC"
            m.contains("amr") -> "AMR"
            m.contains("/") -> m.substringAfter("/").uppercase().takeIf { it.isNotBlank() } ?: ""
            else -> ""
        }
    }

    private fun updatePlayerInfo() {
        val tracks = player.getVideoTracks()

        val videoTrack = tracks.currentVideoTrack
        val audioTrack = tracks.currentAudioTrack

        val ctx = context ?: return
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        showMediaInfo = prefs.getBoolean(ctx.getString(R.string.show_media_info_key), false)

        val videoCodec = videoCodecName(videoTrack?.sampleMimeType)
        val audioCodec = audioCodecName(audioTrack?.sampleMimeType)
        val languageName = fromTagToLanguageName(audioTrack?.language)
        val label = audioTrack?.label

        val channelCount = audioTrack?.channelCount

        val channels = when {
            // May be below 1 or null when unknown
            channelCount == null || channelCount <= 0 -> ""
            channelCount == 1 -> "Mono"
            channelCount == 2 -> "Stereo"
            channelCount == 6 -> "5.1"
            channelCount == 8 -> "7.1"
            else -> "${channelCount}ch"
        }

        val language = languageName?.takeIf { it.isNotBlank() }?.let { lang ->
            label?.takeIf { it.isNotBlank() && !it.equals(lang, true) }
                ?.let { lang }
                ?: lang
        } ?: label?.takeIf { it.isNotBlank() }

        val stats = arrayOf(
            videoCodec,
            language,
            channels,
            audioCodec
        ).filter { !it.isNullOrBlank() }.joinToString(" • ")

        playerBinding?.playerVideoInfo?.apply {
            text = stats
            isVisible = showMediaInfo && stats.isNotBlank()
        }
    }

    override fun playerDimensionsLoaded(width: Int, height: Int) {
        super.playerDimensionsLoaded(width, height)
        setPlayerDimen(width to height)
    }

    private fun unwrapBundle(savedInstanceState: Bundle?) {
        Log.i(TAG, "unwrapBundle = $savedInstanceState")
        savedInstanceState?.let { bundle ->
            sync.addSyncs(bundle.getSafeSerializable<HashMap<String, String>>("syncData"))
        }
    }

    /**
     * This is used instead of layout-television to follow the
     * settings and some TV devices are not classified as TV
     * for some reason.
     */
    override fun pickLayout(): Int =
        if (isLayout(TV or EMULATOR)) R.layout.fragment_player_tv else R.layout.fragment_player

    var skipAnimator: ValueAnimator? = null
    var skipIndex = 0

    private fun displayTimeStamp(show: Boolean) {
        if (timestampShowState == show) return
        skipIndex++
        timestampShowState = show
        playerBinding?.skipChapterButton?.apply {
            val showWidth = 170.toPx
            val noShowWidth = 10.toPx
            //if((show && width == showWidth) || (!show && width == noShowWidth)) {
            //    return
            //}
            val to = if (show) showWidth else noShowWidth
            val from = if (!show) showWidth else noShowWidth

            skipAnimator?.cancel()
            isVisible = true

            /** Focus instantly to make the focus color appear instantly */
            if (show && !isShowing) {
                // Automatically request focus if the menu is not opened
                playerBinding?.skipChapterButton?.requestFocus()
            }

            // just in case
            val lay = layoutParams
            lay.width = from
            layoutParams = lay
            skipAnimator = ValueAnimator.ofInt(
                from, to
            ).apply {
                addListener(onEnd = {
                    if (!show) {
                        playerBinding?.skipChapterButton?.isVisible = false
                        if (!isShowing) {
                            // Automatically return focus to play pause
                            playerBinding?.playerPausePlay?.requestFocus()
                        }
                    }
                })
                addUpdateListener { valueAnimator ->
                    val value = valueAnimator.animatedValue as Int
                    val layoutParams: ViewGroup.LayoutParams = layoutParams
                    layoutParams.width = value
                    setLayoutParams(layoutParams)
                }
                duration = 500
                start()
            }
        }
    }

    override fun onTimestampSkipped(timestamp: VideoSkipStamp) {
        displayTimeStamp(false)
    }

    override fun onTimestamp(timestamp: VideoSkipStamp?) {
        if (timestamp != null) {
            playerBinding?.skipChapterButton?.setText(timestamp.uiText)
            displayTimeStamp(true)
            val currentIndex = skipIndex
            playerBinding?.skipChapterButton?.handler?.postDelayed({
                if (skipIndex == currentIndex)
                    displayTimeStamp(false)
            }, 6000)
        } else {
            displayTimeStamp(false)
        }
    }

    override fun isThereEpisodes(): Boolean {
        // Checks if there is a second episode of type ResultEpisode
        // => There exists more than 1 episode, and they are all ResultEpisode
        return viewModel.state.generatorState?.allMeta?.getOrNull(1) as? ResultEpisode != null
    }

    override fun showEpisodesOverlay() {
        try {
            playerBinding?.apply {
                playerEpisodeList.setRecycledViewPool(EpisodeAdapter.sharedPool)
                playerEpisodeList.adapter = EpisodeAdapter(
                    false,
                    { episodeClick ->
                        if (episodeClick.action == ACTION_CLICK_DEFAULT) {
                            isNextEpisode = false
                            releasePlayer()
                            playerEpisodeOverlay.isGone = true
                            episodeClick.position?.let { viewModel.loadThisEpisode(it) }
                        }
                    },
                    { downloadClickEvent ->
                        DownloadButtonSetup.handleDownloadClick(downloadClickEvent)
                    }
                )
                playerEpisodeList.setLinearListLayout(
                    isHorizontal = false,
                    nextUp = FOCUS_SELF,
                    nextDown = FOCUS_SELF,
                    nextRight = FOCUS_SELF,
                )
                val episodes = allMeta ?: emptyList()
                (playerEpisodeList.adapter as? EpisodeAdapter)?.submitList(episodes)

                // Scroll to current episode
                viewModel.state.generatorState?.index?.let { index ->
                    playerEpisodeList.scrollToPosition(index)
                    // Ensure focus on tv
                    if (isLayout(TV)) {
                        playerEpisodeList.post {
                            val viewHolder =
                                playerEpisodeList.findViewHolderForAdapterPosition(index)
                            viewHolder?.itemView?.requestFocus()
                            viewHolder?.itemView?.let { itemView ->
                                itemView.isFocusableInTouchMode = true
                                itemView.requestFocus()
                            }
                        }
                    }
                }

                // update overlay season title
                var lastTopIndex = -1
                playerEpisodeList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                        val layoutManager =
                            recyclerView.layoutManager as? LinearLayoutManager ?: return
                        val topIndex = layoutManager.findFirstCompletelyVisibleItemPosition()
                        if (topIndex != RecyclerView.NO_POSITION && topIndex != lastTopIndex) {
                            @Suppress("AssignedValueIsNeverRead")
                            lastTopIndex = topIndex
                            val topItem = episodes.getOrNull(topIndex)
                            topItem?.let {
                                playerEpisodeOverlayTitle.setText(
                                    ResultViewModel2.seasonToTxt(
                                        topItem.seasonData,
                                        topItem.seasonIndex
                                    )
                                )
                            }
                        }
                    }
                })
            }
        } catch (e: Exception) {
            logError(e)
        }
    }

    @MainThread
    fun releasePlayer() {
        player.release()
        currentSelectedSubtitles = null
        currentSelectedLink = null
        isPlayerActive.set(false)
        binding?.overlayLoadingSkipButton?.isVisible = false
        binding?.playerLoadingOverlay?.isVisible = true
        uiReset()
    }

    fun exitPlayer() {
        playerHostView?.exitFullscreen()
        player.release()
        activity?.popCurrentPage()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("index", viewModel.episodeIndex)
        super.onSaveInstanceState(outState)
    }

    override fun onBindingCreated(binding: FragmentPlayerBinding, savedInstanceState: Bundle?) {
        viewModel = ViewModelProvider(this)[PlayerGeneratorViewModel::class.java]
        sync = ViewModelProvider(this)[SyncViewModel::class.java]

        val uuid = savedInstanceState?.getString("uuid") ?: arguments?.getString("uuid")
        val index = savedInstanceState?.getInt("index") ?: arguments?.getInt("index")
        val generator = generators[uuid]

        unwrapBundle(savedInstanceState)
        unwrapBundle(arguments)

        super.onBindingCreated(binding, savedInstanceState)

        // Avoid showing no links found
        if (generator == null || index == null) {
            exitPlayer()
            return
        }
        viewModel.attachGenerator(generator, index)

        context?.let { ctx ->
            val settingsManager = PreferenceManager.getDefaultSharedPreferences(ctx)
            showName = settingsManager.getBoolean(ctx.getString(R.string.show_name_key), true)
            showResolution =
                settingsManager.getBoolean(ctx.getString(R.string.show_resolution_key), true)
            showMediaInfo =
                settingsManager.getBoolean(ctx.getString(R.string.show_media_info_key), false)
            limitTitle = settingsManager.getInt(ctx.getString(R.string.prefer_title_limit_key), 0)
            updateForcedEncoding(ctx)
            viewModel.filterSubByLang =
                settingsManager.getBoolean(getString(R.string.filter_sub_lang_key), false)
            if (viewModel.filterSubByLang) {
                val langFromPrefMedia = settingsManager.getStringSet(
                    this.getString(R.string.provider_lang_key), mutableSetOf("en")
                )
                viewModel.langFilterList = langFromPrefMedia?.mapNotNull {
                    fromTagToEnglishLanguageName(it)?.lowercase() ?: return@mapNotNull null
                } ?: listOf()
            }
        }

        unwrapBundle(savedInstanceState)
        unwrapBundle(arguments)

        sync.updateUserData()

        preferredAutoSelectSubtitles = getAutoSelectLanguageTagIETF()

        val selectedLink = currentSelectedLink
        if (selectedLink == null) {
            viewModel.loadLinks()
        } else {
            // Recreated view, so we need to recreate the
            loadLink(selectedLink, true)
        }

        binding.overlayLoadingSkipButton.setOnClickListener {
            // Mark as "success" early
            viewModel.modifyState {
                copy(loading = Resource.Success(Unit))
            }
        }

        binding.playerLoadingGoBack.setOnClickListener {
            exitPlayer()
        }

        playerBinding?.downloadHeader?.setOnClickListener {
            it?.isVisible = false
        }

        playerBinding?.downloadHeaderToggle?.setOnClickListener {
            playerBinding?.downloadHeader?.let {
                it.isVisible = !it.isVisible
            }
        }

        observe(viewModel.currentStamps) { (stamps, instance) ->
            if (instance != viewModel.state.instance) return@observe // Outdated observe
            player.addTimeStamps(stamps)
        }

        observe(viewModel.currentSubtitles) { (subtitles, instance) ->
            if (instance != viewModel.state.instance) return@observe // Outdated observe
            player.setActiveSubtitles(subtitles)
            Log.i(TAG, "Subtitle list updated count=${subtitles.size} downloaded=${subtitles.count { it.origin == SubtitleOrigin.DOWNLOADED_FILE }}")
            if (subtitleToggleQueue.hasQueuedIntent) {
                resolvePendingSubtitleToggle()
            } else {
                autoSelectSubtitles()
            }
            updateSubtitleTrackLoading()
        }
        observe(viewModel.loadingLinks) { (loading, instance) ->
            if (instance != viewModel.state.instance) return@observe // Outdated observe

            when (loading) {
                is Resource.Loading -> {
                    releasePlayer()
                }

                is Resource.Success -> {
                    // provider returned false
                    //if (it.value != true) {
                    //    showToast(activity, R.string.unexpected_error, Toast.LENGTH_SHORT)
                    //}
                    startPlayer()
                }

                is Resource.Failure -> {
                    showToast(loading.errorString, Toast.LENGTH_LONG)
                    startPlayer()
                }
            }
        }

        observe(viewModel.currentLinks) { (links, instance) ->
            if (instance != viewModel.state.instance) return@observe // Outdated observe

            Log.e("PLAY_DEBUG", "currentLinks observer: links=${links.size} active=${isPlayerActive.get()}")

            val turnVisible = links.isNotEmpty() && viewModel.generator?.canSkipLoading == true
            val wasGone = binding.overlayLoadingSkipButton.isGone

            binding.overlayLoadingSkipButton.apply {
                isVisible = turnVisible
                if (links.isEmpty()) {
                    setText(R.string.skip_loading)
                } else {
                    @SuppressLint("SetTextI18n")
                    text = "${context.getString(R.string.skip_loading)} (${links.size})"
                }
            }

            safe {
                if (!isPlayerActive.get() && viewModel.state.links.isNotEmpty()) {
                    Log.e("PLAY_DEBUG", "STARTING PLAYER on first available link")
                    startPlayer()
                } else {
                    Log.e("PLAY_DEBUG", "Not starting: active=${isPlayerActive.get()} linksEmpty=${viewModel.state.links.isEmpty()}")
                }
            }

            if (turnVisible && wasGone) {
                binding.overlayLoadingSkipButton.requestFocus()
            }
        }
    }
}

@Suppress("DEPRECATION")
inline fun <reified T : Serializable> Bundle.getSafeSerializable(key: String): T? =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) getSerializable(key) as? T else getSerializable(
        key,
        T::class.java
    )
