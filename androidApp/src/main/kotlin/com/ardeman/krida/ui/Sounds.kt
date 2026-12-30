package com.ardeman.krida.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.ardeman.krida.R
import com.ardeman.krida.ads.Ads
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.online.InstallReport
import com.ardeman.krida.update.AppUpdate

/**
 * Krida's sounds: effects and voice lines in Indonesian and English (the `.m4a` files in `res/raw`, made with ElevenLabs in
 * project-pamerstudio-node/krida), and looping background music while the app is in front.
 * Sound and music are toggled apart and remembered. Call [init] once, then [setActive] from
 * the activity's onStart/onStop.
 */
object Sounds {
    enum class Effect(val res: Int, val volume: Float) {
        // Seed clicks repeat many times a move, so they sit under the voice and the music.
        Sow(R.raw.sfx_sow, 0.45f),
        Store(R.raw.sfx_store, 0.6f),
        Capture(R.raw.sfx_capture, 1f),
        Turn(R.raw.sfx_turn, 1f),
        Win(R.raw.sfx_win, 1f),
        Lose(R.raw.sfx_lose, 1f),
        Tap(R.raw.sfx_tap, 0.4f),
        // Dice games: the die's clack on each bounce, and a pawn's softer tok on each square.
        Die(R.raw.sfx_die, 0.6f),
        Step(R.raw.sfx_step, 0.45f),
        // Perang kapal: peg in water, peg on a ship, ship going under.
        Miss(R.raw.sfx_miss, 0.7f),
        Hit(R.raw.sfx_hit, 0.85f),
        Sunk(R.raw.sfx_sunk, 1f),
        // Werewolf: night howl / dawn chime under the phase call.
        Night(R.raw.sfx_night, 0.75f),
        Dawn(R.raw.sfx_dawn, 0.7f),
        // Werewolf board moments.
        Vote(R.raw.sfx_vote, 0.6f),
        Fire(R.raw.sfx_fire, 0.8f),
        Fall(R.raw.sfx_fall, 0.8f),
        Shot(R.raw.sfx_shot, 0.85f),
        Bell(R.raw.sfx_bell, 0.8f),
        Peek(R.raw.sfx_peek, 0.7f),
        // Balok: a block set down, a full line breaking, no room left.
        Place(R.raw.sfx_place, 0.5f),
        Shatter(R.raw.sfx_shatter, 0.9f),
        Out(R.raw.sfx_out, 0.8f),
        // Gaple: a tile onto the line, the tiles shuffled for a round.
        Domino(R.raw.sfx_domino, 0.6f),
        Shuffle(R.raw.sfx_shuffle, 0.7f),
        // Win finale: gong on the banner, kendang while the board breaks, gamelan for the trophy.
        Gong(R.raw.sfx_gong, 1f),
        Kendang(R.raw.sfx_kendang, 0.9f),
        Flourish(R.raw.sfx_flourish, 0.9f),
        // Penyusup: a word card turned over, the impostor unmasked, the impostor slipping away.
        Card(R.raw.sfx_card, 0.7f),
        Unmask(R.raw.sfx_unmask, 0.9f),
        Escape(R.raw.sfx_escape, 0.9f),
        // Kata Berantai: a word linked onto the chain, a life lost.
        Link(R.raw.sfx_link, 0.8f),
        Life(R.raw.sfx_life, 0.8f),
    }

    /** Each line in Indonesian and in English; [english] picks which one is spoken. */
    enum class Line(val res: Int, val resEn: Int) {
        YourTurn(R.raw.vo_your_turn, R.raw.vo_your_turn_en),
        TheirTurn(R.raw.vo_their_turn, R.raw.vo_their_turn_en),
        Shoot(R.raw.vo_shoot, R.raw.vo_shoot_en),
        Win(R.raw.vo_win, R.raw.vo_win_en),
        Lose(R.raw.vo_lose, R.raw.vo_lose_en),
        Draw(R.raw.vo_draw, R.raw.vo_draw_en),
        Pick(R.raw.vo_pick, R.raw.vo_pick_en),
        RollAgain(R.raw.vo_roll_again, R.raw.vo_roll_again_en),
        Captured(R.raw.vo_captured, R.raw.vo_captured_en),
        Home(R.raw.vo_home, R.raw.vo_home_en),
        Ladder(R.raw.vo_ladder, R.raw.vo_ladder_en),
        Snake(R.raw.vo_snake, R.raw.vo_snake_en),
        Pass(R.raw.vo_pass, R.raw.vo_pass_en),
        DiceOff(R.raw.vo_dice_off, R.raw.vo_dice_off_en),
        PlaceShips(R.raw.vo_place_ships, R.raw.vo_place_ships_en),
        Die1(R.raw.vo_die_1, R.raw.vo_die_1_en),
        Die2(R.raw.vo_die_2, R.raw.vo_die_2_en),
        Die3(R.raw.vo_die_3, R.raw.vo_die_3_en),
        Die4(R.raw.vo_die_4, R.raw.vo_die_4_en),
        Die5(R.raw.vo_die_5, R.raw.vo_die_5_en),
        Die6(R.raw.vo_die_6, R.raw.vo_die_6_en),
        Miss(R.raw.vo_miss, R.raw.vo_miss_en),
        Hit(R.raw.vo_hit, R.raw.vo_hit_en),
        Sunk(R.raw.vo_sunk, R.raw.vo_sunk_en),
        Night(R.raw.vo_night, R.raw.vo_night_en),
        Dawn(R.raw.vo_dawn, R.raw.vo_dawn_en),
        Peaceful(R.raw.vo_peaceful, R.raw.vo_peaceful_en),
        Day(R.raw.vo_day, R.raw.vo_day_en),
        Vote(R.raw.vo_vote, R.raw.vo_vote_en),
        Election(R.raw.vo_election, R.raw.vo_election_en),
        TownWin(R.raw.vo_town_win, R.raw.vo_town_win_en),
        WolvesWin(R.raw.vo_wolves_win, R.raw.vo_wolves_win_en),
        YouDied(R.raw.vo_you_died, R.raw.vo_you_died_en),
        Intro(R.raw.vo_intro, R.raw.vo_intro_en),
        WolvesWake(R.raw.vo_wolves_wake, R.raw.vo_wolves_wake_en),
        SeerWake(R.raw.vo_seer_wake, R.raw.vo_seer_wake_en),
        DoctorWake(R.raw.vo_doctor_wake, R.raw.vo_doctor_wake_en),
        WitchWake(R.raw.vo_witch_wake, R.raw.vo_witch_wake_en),
        Lynched(R.raw.vo_lynched, R.raw.vo_lynched_en),
        NoLynch(R.raw.vo_no_lynch, R.raw.vo_no_lynch_en),
        NewHead(R.raw.vo_new_head, R.raw.vo_new_head_en),
        HunterShot(R.raw.vo_hunter_shot, R.raw.vo_hunter_shot_en),
        Successor(R.raw.vo_successor, R.raw.vo_successor_en),
        Domino(R.raw.vo_domino, R.raw.vo_domino_en),
        GapleBlock(R.raw.vo_gaple_block, R.raw.vo_gaple_block_en),
        LineClear(R.raw.vo_line_clear, R.raw.vo_line_clear_en),
        Combo(R.raw.vo_combo, R.raw.vo_combo_en),
        NoRoom(R.raw.vo_no_room, R.raw.vo_no_room_en),
        Look(R.raw.vo_look, R.raw.vo_look_en),
        Clue(R.raw.vo_clue, R.raw.vo_clue_en),
        Who(R.raw.vo_who, R.raw.vo_who_en),
        Revote(R.raw.vo_revote, R.raw.vo_revote_en),
        Caught(R.raw.vo_caught, R.raw.vo_caught_en),
        Escaped(R.raw.vo_escaped, R.raw.vo_escaped_en),
        Guess(R.raw.vo_guess, R.raw.vo_guess_en),
        KataLife(R.raw.vo_kata_life, R.raw.vo_kata_life_en),
        KataOut(R.raw.vo_kata_out, R.raw.vo_kata_out_en),
        KataFood(R.raw.vo_kata_food, R.raw.vo_kata_food_en),
        KataAnimals(R.raw.vo_kata_animals, R.raw.vo_kata_animals_en),
        KataPlants(R.raw.vo_kata_plants, R.raw.vo_kata_plants_en),
        KataPlaces(R.raw.vo_kata_places, R.raw.vo_kata_places_en),
        KataThings(R.raw.vo_kata_things, R.raw.vo_kata_things_en),
        KataJobs(R.raw.vo_kata_jobs, R.raw.vo_kata_jobs_en),
        KataSports(R.raw.vo_kata_sports, R.raw.vo_kata_sports_en),
        KataNature(R.raw.vo_kata_nature, R.raw.vo_kata_nature_en),
        UrutWrong(R.raw.vo_urut_wrong, R.raw.vo_urut_wrong_en),
        UrutTime(R.raw.vo_urut_time, R.raw.vo_urut_time_en),
        UrutHint(R.raw.vo_urut_hint, R.raw.vo_urut_hint_en),
    }

    /** Background loops: the menu's, one per game, and werewolf's moods. */
    enum class Music(val res: Int) {
        Menu(R.raw.bgm_menu),
        Congklak(R.raw.bgm_congklak),
        Gaple(R.raw.bgm_gaple),
        Ludo(R.raw.bgm_ludo),
        UlarTangga(R.raw.bgm_ular_tangga),
        PerangKapal(R.raw.bgm_perang_kapal),
        Balok(R.raw.bgm_balok),
        WerewolfNight(R.raw.bgm_werewolf_night),
        WerewolfDay(R.raw.bgm_werewolf_day),
        WerewolfVote(R.raw.bgm_werewolf_vote),
        Penyusup(R.raw.bgm_penyusup),
        KataBerantai(R.raw.bgm_kata_berantai),
        UrutAngka(R.raw.bgm_urut_angka),
    }

    private const val PREFS = "sounds"
    private const val MUSIC_VOLUME = 0.35f
    /** Music level under a voice line, as a share of [MUSIC_VOLUME]. */
    private const val DUCK = 0.35f
    private const val FADE_SECONDS = 1.2f
    private const val DUCK_SECONDS = 0.25f
    private const val TICK_MS = 50L

    private lateinit var context: Context
    private var pool: SoundPool? = null
    private val ids = mutableMapOf<Any, Int>()
    private val idsEn = mutableMapOf<Line, Int>()
    private val lineMs = mutableMapOf<Int, Long>()
    private var track = Music.Menu
    private var music: MediaPlayer? = null
    private var musicTrack: Music? = null
    /** Fade of [music] (0 → 1 after a switch) and of the track it replaced (1 → 0). */
    private var level = 1f
    private var oldMusic: MediaPlayer? = null
    private var oldLevel = 0f
    private var duckLevel = 1f
    private var duckTarget = 1f
    private var ticking = false
    private val main = Handler(Looper.getMainLooper())
    private val unduck = Runnable {
        duckTarget = 1f
        tick()
    }
    private val ticker = object : Runnable {
        override fun run() {
            val step = TICK_MS / 1000f
            level = (level + step / FADE_SECONDS).coerceAtMost(1f)
            oldLevel = (oldLevel - step / FADE_SECONDS).coerceAtLeast(0f)
            duckLevel = if (duckLevel < duckTarget) {
                (duckLevel + step / DUCK_SECONDS).coerceAtMost(duckTarget)
            } else {
                (duckLevel - step / DUCK_SECONDS).coerceAtLeast(duckTarget)
            }
            if (oldLevel <= 0f) {
                oldMusic?.release()
                oldMusic = null
            }
            applyMusicVolume()
            ticking = level < 1f || oldMusic != null || duckLevel != duckTarget
            if (ticking) main.postDelayed(this, TICK_MS)
        }
    }
    private var lineStream = 0
    private val gameStreams = mutableListOf<Int>()
    private var active = false

    /**
     * Speak the English lines. Set by the activity from the language its resources show; the
     * application context this object holds doesn't follow the in-app language before Android 13.
     */
    var english = false

    var soundOn by mutableStateOf(true)
        private set
    var musicOn by mutableStateOf(true)
        private set
    /** In-play and finale vibration (Getar). Independent of sound. */
    var vibrationOn by mutableStateOf(true)
        private set

    fun init(app: Context) {
        if (pool != null) return
        context = app.applicationContext
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        soundOn = prefs.getBoolean("soundOn", true)
        musicOn = prefs.getBoolean("musicOn", true)
        vibrationOn = prefs.getBoolean("vibrationOn", true)
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        pool = SoundPool.Builder().setMaxStreams(8).setAudioAttributes(attributes).build().also { pool ->
            Effect.entries.forEach { ids[it] = pool.load(context, it.res, 1) }
            Line.entries.forEach {
                ids[it] = pool.load(context, it.res, 1)
                idsEn[it] = pool.load(context, it.resEn, 1)
            }
        }
    }

    /** Not yet loaded sounds are skipped (SoundPool loads in the background). */
    fun play(effect: Effect) = play(effect, 1f)

    /** [rate] 0.5..2 shifts the pitch along with the speed. */
    fun play(effect: Effect, rate: Float) {
        if (!soundOn) return
        val id = ids[effect] ?: return
        val stream = pool?.play(id, effect.volume, effect.volume, 1, 0, rate) ?: return
        if (effect != Effect.Tap && stream != 0) {
            gameStreams.add(stream)
        }
    }

    /** A voice line cuts off the one before it, so two never talk over each other. */
    fun say(line: Line) {
        if (!soundOn) return
        val pool = pool ?: return
        val id = (if (english) idsEn[line] else ids[line]) ?: return
        if (lineStream != 0) pool.stop(lineStream)
        lineStream = pool.play(id, 1f, 1f, 2, 0, 1f)
        // The music steps back while the narrator talks.
        duckTarget = DUCK
        main.removeCallbacks(unduck)
        main.postDelayed(unduck, lengthMs(if (english) line.resEn else line.res))
        tick()
    }

    /** Picks the loop for the screen or moment; the old one fades out as the new one fades in. */
    fun setMusic(next: Music) {
        if (track == next) return
        track = next
        updateMusic()
    }

    private fun lengthMs(res: Int): Long = lineMs.getOrPut(res) {
        runCatching {
            MediaMetadataRetriever().run {
                context.resources.openRawResourceFd(res).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                val ms = extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()
                release()
                ms
            }
        }.getOrNull() ?: 2_000L
    }

    private fun tick() {
        if (ticking) return
        ticking = true
        main.post(ticker)
    }

    private fun applyMusicVolume() {
        val base = MUSIC_VOLUME * duckLevel
        music?.setVolume(base * level, base * level)
        oldMusic?.setVolume(base * oldLevel, base * oldLevel)
    }

    /** Speak the face that just landed (1…6) on ular tangga / ludo. */
    fun sayDie(value: Int) {
        say(
            when (value) {
                1 -> Line.Die1
                2 -> Line.Die2
                3 -> Line.Die3
                4 -> Line.Die4
                5 -> Line.Die5
                6 -> Line.Die6
                else -> return
            },
        )
    }

    /** Stop board effects and voice on exit; menu music and tap feedback continue. */
    fun stopGameAudio() {
        gameStreams.forEach { pool?.stop(it) }
        gameStreams.clear()
        if (lineStream != 0) pool?.stop(lineStream)
        lineStream = 0
        main.removeCallbacks(unduck)
        duckTarget = 1f
        tick()
    }

    fun toggleSound() {
        soundOn = !soundOn
        save("soundOn", soundOn)
    }

    fun toggleMusic() {
        musicOn = !musicOn
        save("musicOn", musicOn)
    }

    fun toggleVibration() {
        vibrationOn = !vibrationOn
        save("vibrationOn", vibrationOn)
    }

    /** Music plays only while the app is in the foreground. */
    fun setActive(value: Boolean) {
        active = value
        updateMusic()
    }

    private fun save(key: String, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(key, value).apply()

    private fun updateMusic() {
        if (active && musicOn) {
            if (musicTrack != track) {
                val previous = music
                val fresh = MediaPlayer.create(context, track.res)?.apply { isLooping = true }
                music = fresh
                musicTrack = track
                oldMusic?.release()
                if (previous != null && previous.isPlaying) {
                    // Crossfade: the old loop keeps playing down while the new one comes up.
                    oldMusic = previous
                    oldLevel = level
                    level = 0f
                } else {
                    previous?.release()
                    oldMusic = null
                    level = 1f
                }
                applyMusicVolume()
                tick()
            }
            music?.let { if (!it.isPlaying) it.start() }
        } else {
            music?.release()
            music = null
            musicTrack = null
            oldMusic?.release()
            oldMusic = null
        }
    }
}

/**
 * One cog that opens sound, music, and rotate in a dropdown (when the system lock holds the
 * phone still). Only the cog takes layout space; the menu floats so nearby HUD buttons stay put.
 * [opensUp] hangs the menu above the cog (home footer, start side). Game HUDs keep the default:
 * opens down and toward the start so a trailing cog is not clipped by the screen edge.
 * [lobby] adds privacy, update, and ad-privacy rows. In-game cogs stay short.
 */
@Composable
fun SoundToggles(modifier: Modifier = Modifier, opensUp: Boolean = false, lobby: Boolean = false) {
    val tall = LocalTallWindow.current
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    if (lobby) {
        val updateStatus = AppUpdate.status
        LaunchedEffect(updateStatus) {
            if (updateStatus == AppUpdate.Status.UpToDate || updateStatus == AppUpdate.Status.Failed) {
                kotlinx.coroutines.delay(2_500)
                AppUpdate.clearStatus()
            }
        }
    }
    // The panel sits in a 10 dp margin so its clay shadow isn't cut at the popup's edge.
    val gap = with(LocalDensity.current) { (44.dp + 8.dp - ClayMargin).roundToPx() }
    val side = with(LocalDensity.current) { ClayMargin.roundToPx() }
    Box(modifier) {
        CircleIconButton(
            if (open) R.drawable.ic_close else R.drawable.ic_settings,
            stringResource(if (open) R.string.settings_close else R.string.settings),
            onClick = { open = !open },
        )
        if (open) {
            Popup(
                alignment = if (opensUp) Alignment.BottomStart else Alignment.TopEnd,
                offset = IntOffset(if (opensUp) -side else side, if (opensUp) -gap else gap),
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true),
            ) {
                val shape = RoundedCornerShape(16.dp)
                Column(
                    Modifier
                        .padding(ClayMargin)
                        .width(IntrinsicSize.Max)
                        .widthIn(min = 200.dp)
                        .clay(shape, size = Clay.Control)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    SettingsMenuRow(
                        if (Sounds.soundOn) R.drawable.ic_sound_on else R.drawable.ic_sound_off,
                        stringResource(if (Sounds.soundOn) R.string.sound_off else R.string.sound_on),
                        muted = !Sounds.soundOn,
                        onClick = Sounds::toggleSound,
                    )
                    SettingsMenuRow(
                        if (Sounds.musicOn) R.drawable.ic_music_on else R.drawable.ic_music_off,
                        stringResource(if (Sounds.musicOn) R.string.music_off else R.string.music_on),
                        muted = !Sounds.musicOn,
                        onClick = Sounds::toggleMusic,
                    )
                    SettingsMenuRow(
                        R.drawable.ic_vibrate,
                        stringResource(if (Sounds.vibrationOn) R.string.vibration_off else R.string.vibration_on),
                        muted = !Sounds.vibrationOn,
                        onClick = Sounds::toggleVibration,
                    )
                    // Wide boards already lock landscape; skip the flip there.
                    if (!Orientation.forceLandscape) {
                        SettingsMenuRow(
                            R.drawable.ic_rotate_cw,
                            stringResource(if (tall) R.string.rotate_landscape else R.string.rotate_portrait),
                            onClick = {
                                open = false
                                Orientation.flip(tallWindow = tall)
                            },
                        )
                    }
                    if (lobby) {
                        Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(Theme.line))
                        SettingsMenuRow(R.drawable.ic_policy, stringResource(R.string.privacy_policy), onClick = {
                            open = false
                            openPrivacyPolicy(context)
                        })
                        SettingsMenuRow(lobbyUpdateIcon(), lobbyUpdateLabel(), onClick = {
                            val activity = context as? Activity ?: return@SettingsMenuRow
                            when (AppUpdate.status) {
                                AppUpdate.Status.Available -> {
                                    AppUpdate.openStore(activity)
                                    open = false
                                }
                                AppUpdate.Status.Checking -> Unit
                                else -> AppUpdate.check(activity)
                            }
                        })
                        if (InstallReport.canChange) {
                            SettingsMenuRow(R.drawable.ic_policy, stringResource(R.string.usage_consent_setting), onClick = {
                                open = false
                                InstallReport.reopen()
                            })
                        }
                        if (Ads.privacyOptionsRequired) {
                            SettingsMenuRow(R.drawable.ic_policy, stringResource(R.string.ads_privacy), onClick = {
                                open = false
                                (context as? Activity)?.let { Ads.showPrivacyOptions(it) }
                            })
                        }
                    }
                }
            }
        }
    }
}

fun openPrivacyPolicy(context: Context) {
    val url = if (Language.current(context) == Language.Lang.ID) Krida.PRIVACY_URL_ID else Krida.PRIVACY_URL_EN
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

@Composable
private fun lobbyUpdateLabel(): String = when (AppUpdate.status) {
    AppUpdate.Status.Checking -> stringResource(R.string.update_checking)
    AppUpdate.Status.UpToDate -> stringResource(R.string.update_up_to_date)
    AppUpdate.Status.Available -> stringResource(R.string.update_available)
    AppUpdate.Status.Failed -> stringResource(R.string.update_failed)
    AppUpdate.Status.Idle -> stringResource(R.string.update_check)
}

@Composable
private fun lobbyUpdateIcon(): Int = when (AppUpdate.status) {
    AppUpdate.Status.Checking -> R.drawable.ic_update_checking
    AppUpdate.Status.UpToDate -> R.drawable.ic_update_ok
    AppUpdate.Status.Available -> R.drawable.ic_update
    AppUpdate.Status.Failed -> R.drawable.ic_error
    AppUpdate.Status.Idle -> R.drawable.ic_update_check
}

@Composable
private fun SettingsMenuRow(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    muted: Boolean = false,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .height(44.dp)
            .clip(shape)
            .clickable(role = Role.Button) {
                Sounds.play(Sounds.Effect.Tap)
                onClick()
            }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = if (muted) Theme.muted else Theme.ink,
            modifier = Modifier.size(22.dp),
        )
        Text(label, style = Theme.font(14, FontWeight.Bold, if (muted) Theme.muted else Theme.ink))
    }
}
