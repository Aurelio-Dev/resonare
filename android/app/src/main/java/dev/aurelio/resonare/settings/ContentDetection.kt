package dev.aurelio.resonare.settings

/**
 * Troca automática do perfil por conteúdo: descobre o que está tocando e
 * escolhe o perfil. Funções puras (testadas na JVM); quem lê o sistema é o
 * ContentWatcher.
 *
 * Ordem para decidir o perfil de um app:
 * 1. Regra do usuário para o app (pode ser "não trocar").
 * 2. Lista de apps conhecidos (Spotify, YouTube, Netflix, Pocket Casts...).
 * 3. Categoria que o próprio app declara na loja (jogo, áudio, vídeo).
 * 4. O tipo de áudio que o app diz estar tocando (jogo, fala, filme, música).
 */
object ContentDetection {

    /** Um player tocando. [packageName] null = o sistema não disse de quem é (sem a permissão DUMP). */
    data class Player(val packageName: String?, val usage: String, val content: String)

    /** Categoria declarada pelo app (ApplicationInfo.category / FLAG_IS_GAME). */
    enum class AppKind { GAME, AUDIO, VIDEO, OTHER }

    enum class Reason(val label: String) {
        RULE("regra sua"),
        KNOWN("app conhecido"),
        CATEGORY("categoria do app"),
        AUDIO("tipo de áudio"),
        KEEP("regra sua: não trocar"),
    }

    /**
     * Resultado: [mode] null com [reason] KEEP = o usuário pediu para não
     * trocar com este app. [packageName] null = decidido só pelo tipo de áudio.
     */
    data class Decision(val mode: ContentMode?, val packageName: String?, val reason: Reason) {
        /** Identifica a "fonte" para a estabilidade e para segurar a escolha manual. */
        val sourceKey: String get() = packageName ?: "audio:${mode?.id}"
    }

    /** Usos de áudio que contam como conteúdo (notificação, toque, navegação etc. ficam de fora). */
    val MEDIA_USAGES = setOf("USAGE_MEDIA", "USAGE_GAME", "USAGE_UNKNOWN")

    val KNOWN_APPS: Map<String, ContentMode> = buildMap {
        listOf(
            "com.spotify.music", "deezer.android.app", "com.google.android.apps.youtube.music",
            "com.aspiro.tidal", "com.apple.android.music", "com.soundcloud.android", "com.amazon.mp3",
            "com.sec.android.app.music", "com.maxmpz.audioplayer", "com.qobuz.music", "com.pandora.android",
            "com.palcomp3.android", "com.sonos.acr2", "in.krosbits.musicolet",
        ).forEach { put(it, ContentMode.MUSIC) }
        listOf(
            "com.google.android.youtube", "com.google.android.apps.youtube.kids", "com.netflix.mediaclient",
            "com.amazon.avod.thirdpartyclient", "com.disney.disneyplus", "com.wbd.stream", "com.hbo.hbonow",
            "com.globo.globotv", "org.videolan.vlc", "com.mxtech.videoplayer.ad", "com.mxtech.videoplayer.pro",
            "tv.twitch.android.app", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
            "com.crunchyroll.crunchyroid", "com.plexapp.android", "com.apple.atve.androidtv.appletv",
            "com.google.android.videos", "com.samsung.android.video", "is.xyz.mpv",
        ).forEach { put(it, ContentMode.VIDEO) }
        listOf(
            "au.com.shiftyjelly.pocketcasts", "com.audible.application", "fm.castbox.audiobook.radio.podcast",
            "de.danoeh.antennapod", "com.bambuna.podcastaddict", "com.google.android.apps.podcasts",
            "com.storytel", "app.tocabook", "com.ubook.ubook",
        ).forEach { put(it, ContentMode.VOICE) }
    }

    /**
     * Perfil de um app. null = não sei (deixa o tipo de áudio decidir).
     * Regra "não trocar" volta como Decision com reason KEEP.
     */
    fun classifyApp(
        pkg: String,
        rules: Map<String, ContentMode?>,
        kindOf: (String) -> AppKind,
    ): Decision? {
        if (rules.containsKey(pkg)) {
            val m = rules[pkg]
            return Decision(m, pkg, if (m == null) Reason.KEEP else Reason.RULE)
        }
        KNOWN_APPS[pkg]?.let { return Decision(it, pkg, Reason.KNOWN) }
        return when (kindOf(pkg)) {
            AppKind.GAME -> Decision(ContentMode.GAME, pkg, Reason.CATEGORY)
            AppKind.VIDEO -> Decision(ContentMode.VIDEO, pkg, Reason.CATEGORY)
            AppKind.AUDIO -> Decision(ContentMode.MUSIC, pkg, Reason.CATEGORY)
            AppKind.OTHER -> null
        }
    }

    /** Perfil pelo tipo de áudio (AudioAttributes). */
    fun classifyAudio(usage: String, content: String): ContentMode? = when {
        usage == "USAGE_GAME" -> ContentMode.GAME
        content == "CONTENT_TYPE_SPEECH" -> ContentMode.VOICE
        content == "CONTENT_TYPE_MOVIE" -> ContentMode.VIDEO
        content == "CONTENT_TYPE_MUSIC" -> ContentMode.MUSIC
        else -> null
    }

    /**
     * Decide o perfil. [players]: o que está tocando agora (só mídia/jogo).
     * [foreground]: app na tela (null sem o acesso de uso). null = nada a
     * fazer (nada tocando ou não dá para saber): fica o perfil atual.
     */
    fun decide(
        players: List<Player>,
        foreground: String?,
        rules: Map<String, ContentMode?>,
        kindOf: (String) -> AppKind,
        ownPackage: String = "dev.aurelio.resonare",
    ): Decision? {
        val playing = players.filter { it.usage in MEDIA_USAGES && it.packageName != ownPackage }
        if (playing.isEmpty()) return null
        val pkgs = playing.mapNotNull { it.packageName }.distinct()

        // 1. O app da tela está tocando: é ele (ex.: YouTube aberto com o Spotify pausado em segundo plano).
        if (foreground != null && foreground in pkgs) {
            classifyApp(foreground, rules, kindOf)?.let { return it }
        }
        // 2. Apps tocando, na ordem do sistema; o primeiro que der para classificar.
        for (p in pkgs) classifyApp(p, rules, kindOf)?.let { return it }

        // 3. Sem saber de quem é o áudio (sem DUMP): o app da tela, se for conhecido.
        if (pkgs.isEmpty() && foreground != null && foreground != ownPackage) {
            classifyApp(foreground, rules, kindOf)?.let { return it }
        }
        // 4. Só o tipo de áudio.
        for (p in playing) {
            classifyAudio(p.usage, p.content)?.let { return Decision(it, p.packageName, Reason.AUDIO) }
        }
        return null
    }

    /**
     * Estado da troca automática: só troca quando a mesma decisão aparece em
     * [stablePolls] leituras seguidas (um som de notificação ou uma pausa
     * curta não trocam o perfil) e respeita a escolha manual: se o usuário
     * escolher um perfil na mão, ele fica até mudar o app que está tocando.
     */
    class Switcher(private val stablePolls: Int = 2) {
        private var lastKey: String? = null
        private var lastMode: ContentMode? = null
        private var count = 0
        private var lastSeenSource: String? = null
        private var heldSource: String? = null

        /** O usuário escolheu um perfil na mão. */
        fun onManualPick() {
            heldSource = lastSeenSource
        }

        /** Devolve o perfil para trocar agora, ou null. */
        fun onDecision(d: Decision?, current: ContentMode): ContentMode? {
            if (d == null) {
                lastKey = null
                count = 0
                return null
            }
            val source = d.sourceKey
            lastSeenSource = source
            if (heldSource != null && heldSource != source) heldSource = null
            if (source == lastKey && d.mode == lastMode) count++ else {
                lastKey = source
                lastMode = d.mode
                count = 1
            }
            if (heldSource == source) return null
            val mode = d.mode ?: return null
            return if (count >= stablePolls && mode != current) mode else null
        }
    }
}
