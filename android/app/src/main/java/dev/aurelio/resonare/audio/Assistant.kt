package dev.aurelio.resonare.audio

import kotlin.math.floor

// Assistente guiado: a pessoa escolhe o objetivo, onde vai ouvir e quanto; ele
// monta os efeitos com os prontos do app, explica cada escolha e confere as
// combinações (Combinations) antes de mostrar. Tudo com regras daqui, sem
// internet. Nunca mexe no EQ, na correção do fone nem no perfil auditivo.

enum class AssistantGroup(val label: String) {
    BASS("Grave"),
    SITUATION("Situação"),
    CHARACTER("Caráter"),
    FIX("Corrigir"),
}

enum class AssistantGoal(val label: String, val group: AssistantGroup) {
    MORE_BASS("Mais grave no fone", AssistantGroup.BASS),
    SPEAKER_BASS("Grave no alto-falante sem estourar", AssistantGroup.BASS),
    MOVIE_NIGHT("Filme à noite", AssistantGroup.SITUATION),
    PODCAST("Podcast e voz", AssistantGroup.SITUATION),
    COMPETITIVE("Jogo competitivo", AssistantGroup.SITUATION),
    LONG_LISTENING("Ouvir por horas sem cansar", AssistantGroup.SITUATION),
    VINYL("Som de vinil", AssistantGroup.CHARACTER),
    WARM_STUDIO("Estúdio quente", AssistantGroup.CHARACTER),
    LIVE_SHOW("Show ao vivo", AssistantGroup.CHARACTER),
    WIDE_STAGE("Palco mais aberto", AssistantGroup.CHARACTER),
    MUFFLED("Música abafada (MP3)", AssistantGroup.FIX),
    HARSH("Fone estridente", AssistantGroup.FIX),
}

enum class AssistantStrength(val label: String) {
    SUBTLE("Sutil"),
    MEDIUM("Médio"),
    STRONG("Forte"),
}

/**
 * Um passo do plano. [on] = liga (ou ajusta) a parte; false = desliga.
 * [detail] = o pronto ou o ajuste ("Noturno", "Leve"); [why] = o porquê.
 */
data class PlanStep(
    val part: ComboPart,
    val on: Boolean,
    val detail: String?,
    val why: String,
    val apply: (EqSettings) -> EqSettings,
)

/**
 * O plano montado. [remaining] = combinações que ainda ficam depois de aplicar
 * tudo (as do EQ, que o assistente não mexe; vazio quase sempre).
 */
data class AssistantPlan(
    val goal: AssistantGoal,
    val strength: AssistantStrength,
    val onSpeaker: Boolean,
    val steps: List<PlanStep>,
    val remaining: List<Combination>,
    val note: String? = null,
) {
    val turnOn: List<PlanStep> get() = steps.filter { it.on }
    val turnOff: List<PlanStep> get() = steps.filter { !it.on }

    /** Os que só tocam no modo captura (para o aviso do modo sessão). */
    val captureOnly: List<ComboPart> get() = turnOn.map { it.part }.filter { it.captureOnly }.distinct()
}

object Assistant {

    /** Monta o plano para [goal] a partir dos ajustes [current]. */
    fun plan(goal: AssistantGoal, strength: AssistantStrength, onSpeaker: Boolean, current: EqSettings): AssistantPlan {
        val s = strength.ordinal
        val r = Recipe(current)
        var note: String? = null
        when (goal) {
            AssistantGoal.MORE_BASS -> if (onSpeaker) {
                note = "No alto-falante o grave fundo não toca: o plano usa o grave virtual da otimização."
                speakerBass(r, s)
            } else {
                // O ganho do reforço fica no que cabe antes do limitador (ver Combinations.HEADROOM_DB).
                val want = listOf(4f, 6f, 9f)[s]
                val withoutBass = Combinations.peakBoost(current.copy(bass = current.bass.copy(enabled = false))).db
                val room = floor(Combinations.HEADROOM_DB - withoutBass)
                val gain = minOf(want, room).coerceAtLeast(3f)
                r.on(ComboPart.BASS, "${Combinations.fmtDb(gain)} em 60 Hz · dinâmico", "Grave de verdade no fone; o dinâmico segura as notas fortes para não embolar.") {
                    it.copy(bass = it.bass.copy(enabled = true, gainDb = gain, frequencyHz = BassSettings.HEADPHONE_FREQ_HZ, dynamic = true))
                }
                if (s == 2) r.on(ComboPart.TAPE, "Grave gordo", "Fita lenta: o grave fica mais encorpado e redondo.") {
                    it.copy(tape = it.tape.withPreset(TapeSettings.PRESETS.first { p -> p.label == "Grave gordo" }).copy(enabled = true))
                }
                r.limiter("Segura os picos do grave para não estourar.")
                r.off(ComboPart.PSYCHO_BASS, "Junto com o reforço, o grave embola.")
            }
            AssistantGoal.SPEAKER_BASS -> {
                if (!onSpeaker) note = "A otimização só age quando o som sai pelo alto-falante do celular."
                speakerBass(r, s)
            }
            AssistantGoal.MOVIE_NIGHT -> {
                val d = DialogueSettings.PRESETS[s]
                r.on(ComboPart.DIALOGUE, d.label, "A voz no centro fica mais clara e a trilha dos lados abaixa um pouco.") {
                    it.copy(dialogue = it.dialogue.withPreset(d).copy(enabled = true, adaptive = true))
                }
                r.dynamic("Noturno", "Grave cheio mesmo baixinho; só as pancadas de explosão são cortadas.")
                r.on(ComboPart.LEVELER, "Constante · −18 LUFS", "Cena calma e explosão no mesmo volume: não precisa ficar mexendo no volume.") {
                    it.copy(leveler = it.leveler.copy(enabled = true, window = LevelerWindow.CONSTANT, targetDb = -18f))
                }
                if (!onSpeaker) r.on(ComboPart.SURROUND, "Leve", "Tira o som de dentro da cabeça, quase sem eco. Só no fone.") {
                    it.copy(surround = it.surround.withIntensity(SurroundSettings.Intensity.LIGHT).copy(enabled = true))
                }
                r.off(ComboPart.REVERB, "Sala a mais embola a voz.")
                r.off(ComboPart.FET_COMPRESSOR, "O volume uniforme já cuida do nível; os dois juntos comprimem em dobro.")
            }
            AssistantGoal.PODCAST -> {
                val d = DialogueSettings.PRESETS[if (s == 2) 1 else 0]
                r.on(ComboPart.DIALOGUE, d.label, "A voz fica à frente sem subir o resto.") {
                    it.copy(dialogue = it.dialogue.withPreset(d).copy(enabled = true, adaptive = true))
                }
                r.on(ComboPart.TUBE, "Voz encorpada", "Mais corpo e presença na voz, sem sujar.") {
                    it.copy(tube = it.tube.withPreset(TubeSettings.PRESETS.first { p -> p.label == "Voz encorpada" }).copy(enabled = true))
                }
                r.dynamic("Sibilância", "Segura o \"s\" ardido só quando ele aparece.")
                r.on(ComboPart.LEVELER, "Constante", "Quem fala baixo e quem fala alto ficam no mesmo volume.") {
                    it.copy(leveler = it.leveler.copy(enabled = true, window = LevelerWindow.CONSTANT))
                }
                r.naturalClarity(ComboPart.DIALOGUE)
                r.off(ComboPart.REVERB, "Sala a mais tira a clareza da voz.")
                r.off(ComboPart.SURROUND, "A voz fica mais clara no centro, sem sala virtual.")
            }
            AssistantGoal.COMPETITIVE -> {
                val g = GameModeSettings.PRESETS.first { it.label == if (s == 0) "Equilibrado" else "Competitivo" }
                r.on(ComboPart.GAME, g.label, "Passos e detalhes em destaque, explosões contidas.") {
                    it.copy(gameMode = it.gameMode.withPreset(g).copy(enabled = true))
                }
                r.off(ComboPart.REVERB, "A sala da reverb atrapalha a noção de distância dos passos.")
                r.off(ComboPart.CONVOLVER, "A sala do convolver atrapalha a noção de distância dos passos.")
                r.off(ComboPart.FET_COMPRESSOR, "Com os \"Sons baixos\" do modo jogo, o compressor achata o som.")
                r.off(ComboPart.COMPRESSOR, "Com os \"Sons baixos\" do modo jogo, o compressor achata o som.")
            }
            AssistantGoal.LONG_LISTENING -> {
                r.dynamic("Fone cansativo", "Corta o agudo ardido só quando ele aparece: cansa menos.", extra = if (s == 2) "Pratos e chimbal" else null)
                if (!onSpeaker) r.on(ComboPart.CROSSFEED, "Padrão", "Mistura um pouco os lados, como em caixas de som: o som sai de dentro da cabeça.") {
                    val p = CrossfeedSettings.PRESETS.first()
                    it.copy(crossfeed = it.crossfeed.copy(enabled = true, cutoffHz = p.cutoffHz, feedDb = p.feedDb))
                }
                if (s >= 1) r.on(ComboPart.LEVELER, "Entre músicas", "Uma música não sai mais alta que a outra.") {
                    it.copy(leveler = it.leveler.copy(enabled = true, window = LevelerWindow.SONGS))
                }
                r.naturalClarity(ComboPart.DYNAMIC_EQ)
                r.off(ComboPart.SPECTRUM_EXTENSION, "Ela cria agudos que o EQ dinâmico cortaria.")
            }
            AssistantGoal.VINYL -> {
                val base = TubeSettings.PRESETS.first { it.label == "Vinil e jazz" }
                val drive = listOf(0.3f, 0.4f, 0.55f)[s]
                r.on(ComboPart.TUBE, "Vinil e jazz", "Médios redondos e agudo mais macio, como no disco.") {
                    it.copy(tube = it.tube.withPreset(base).copy(enabled = true, drive = drive))
                }
                r.stereo("Grave no centro", "No disco o grave fica no meio: mais firme e sem espalhar.")
                r.off(ComboPart.SPECTRUM_EXTENSION, "Ela recria o agudo que o som de vinil deixa macio.")
            }
            AssistantGoal.WARM_STUDIO -> {
                val t = TubeSettings.PRESETS.first { it.label == if (s == 0) "Duplo suave" else "Estúdio quente" }
                r.on(ComboPart.TUBE, t.label, "Dois estágios de válvula: corpo e um pouco de ar.") {
                    it.copy(tube = it.tube.withPreset(t).copy(enabled = true))
                }
                if (s >= 1) r.on(ComboPart.TAPE, "Cola da mix", "A fita com dose baixa une a música sem mudar o caráter.") {
                    it.copy(tape = it.tape.withPreset(TapeSettings.PRESETS.first { p -> p.label == "Cola da mix" }).copy(enabled = true))
                }
            }
            AssistantGoal.LIVE_SHOW -> {
                val p = ReverbSettings.PRESETS.first { it.label == "Ao vivo" }
                val k = listOf(0.7f, 1f, 1.3f)[s]
                r.on(ComboPart.REVERB, "Ao vivo", "A sala de uma casa de show em volta da música.") {
                    it.copy(reverb = it.reverb.withPreset(p).let { v -> v.copy(enabled = true, amount = (v.amount * k).coerceAtMost(1f)) })
                }
                r.stereo("Amplo", "O palco abre para os lados, como na plateia.")
                r.off(ComboPart.CONVOLVER, "Duas salas somadas embolam o som.")
                r.off(ComboPart.SURROUND, "Duas salas somadas embolam o som.")
                r.off(ComboPart.CROSSFEED, "Junto com o palco aberto, o espaço soma demais.")
            }
            AssistantGoal.WIDE_STAGE -> if (!onSpeaker) {
                val i = SurroundSettings.Intensity.entries[s]
                r.on(ComboPart.SURROUND, i.label, "Abre o palco em volta da cabeça.") {
                    it.copy(surround = it.surround.withIntensity(i).copy(enabled = true))
                }
                r.off(ComboPart.CROSSFEED, "O surround já mistura os lados do jeito dele.")
                if (current.stereoImage.enabled && current.stereoImage.midWidth > Combinations.WIDE_STEREO) {
                    r.off(ComboPart.STEREO_IMAGE, "Junto com o surround, o palco fica exagerado.")
                }
            } else {
                r.stereo(if (s == 2) "Muito amplo" else "Amplo", "Abre o palco para os lados.")
            }
            AssistantGoal.MUFFLED -> {
                val p = SpectrumExtensionSettings.PRESETS.first { it.label == listOf("Brilho suave", "Streaming e MP3", "MP3 antigo")[s] }
                r.on(ComboPart.SPECTRUM_EXTENSION, p.label, "Recria os agudos que a compressão do arquivo cortou.") {
                    it.copy(spectrumExtension = it.spectrumExtension.withPreset(p).copy(enabled = true))
                }
                r.naturalClarity(ComboPart.SPECTRUM_EXTENSION)
            }
            AssistantGoal.HARSH -> {
                r.dynamic("Fone cansativo", "Corta o agudo só quando ele arde.", extra = if (s == 2) "Pratos e chimbal" else null)
                r.naturalClarity(ComboPart.DYNAMIC_EQ)
                r.off(ComboPart.SPECTRUM_EXTENSION, "Ela cria mais agudo, justo o que arde.")
                if (current.tube.enabled && current.tube.character == TubeCharacter.DUAL && current.tube.air > 0f) {
                    r.step(ComboPart.TUBE, true, "sem Ar", "O Ar da válvula sobe o agudo acima de 10 kHz.") { it.copy(tube = it.tube.copy(air = 0f)) }
                }
            }
        }
        val steps = r.resolve(onSpeaker)
        val final = steps.fold(current) { e, st -> st.apply(e) }
        val remaining = Combinations.check(final, ComboContext(capture = true, onSpeaker = onSpeaker))
        return AssistantPlan(goal, strength, onSpeaker, steps, remaining, note)
    }

    /** Aplica o plano, menos os passos de [skip] (índices em [AssistantPlan.steps]). */
    fun apply(plan: AssistantPlan, current: EqSettings, skip: Set<Int> = emptySet()): EqSettings =
        plan.steps.foldIndexed(current) { i, e, st -> if (i in skip) e else st.apply(e) }

    private fun speakerBass(r: Recipe, s: Int) {
        val vb = listOf(0.4f, 0.6f, 0.8f)[s]
        r.on(ComboPart.SPEAKER, "corte 150 Hz · grave virtual ${(vb * 100).toInt()}%", "Corta o grave que o alto-falante não toca e põe harmônicos no lugar; a proteção segura as pancadas.") {
            it.copy(speaker = it.speaker.copy(enabled = true, cutoffHz = 150f, virtualBass = vb, protect = true, onlySpeaker = true))
        }
        r.dynamic("Caixinha sem estourar", "Abaixa só as pancadas de grave que fariam o alto-falante distorcer.")
        r.off(ComboPart.BASS, "Ele sobe o grave que o alto-falante corta.")
        r.off(ComboPart.PSYCHO_BASS, "A otimização já cria grave virtual.")
    }

    /** Monta a lista de passos. Só entra "desligar" do que está ligado agora. */
    private class Recipe(val current: EqSettings) {
        val steps = mutableListOf<PlanStep>()

        fun step(part: ComboPart, on: Boolean, detail: String?, why: String, apply: (EqSettings) -> EqSettings) {
            steps.removeAll { it.part == part }
            steps += PlanStep(part, on, detail, why, apply)
        }

        fun on(part: ComboPart, detail: String?, why: String, apply: (EqSettings) -> EqSettings) = step(part, true, detail, why, apply)

        fun off(part: ComboPart, why: String) {
            if (!part.isOn(current) || steps.any { it.part == part }) return
            step(part, false, null, why) { Combinations.turnOff(it, part) }
        }

        fun dynamic(label: String, why: String, extra: String? = null) {
            val p = DynamicEqSettings.PRESETS.first { it.label == label }
            val bands = p.bands + (extra?.let { x -> DynamicEqSettings.PRESETS.first { it.label == x }.bands }.orEmpty())
            on(ComboPart.DYNAMIC_EQ, if (extra != null) "$label + $extra" else label, why) {
                it.copy(dynamicEq = it.dynamicEq.copy(enabled = true, bands = bands.take(DynamicEqSettings.MAX_BANDS)))
            }
        }

        fun stereo(label: String, why: String) {
            val p = StereoImageSettings.PRESETS.first { it.label == label }
            on(ComboPart.STEREO_IMAGE, label, why) { it.copy(stereoImage = it.stereoImage.withPreset(p).copy(enabled = true)) }
        }

        fun limiter(why: String) {
            if (!current.limiter.enabled) on(ComboPart.LIMITER, "ligado", why) { it.copy(limiter = it.limiter.copy(enabled = true)) }
        }

        /** Clarity em Brilho ou Presença briga com [with]: vira Natural (só se estiver assim). */
        fun naturalClarity(with: ComboPart) {
            val c = current.clarity
            val bad = c.enabled && when (with) {
                ComboPart.DIALOGUE -> c.mode == ClarityMode.PRESENCE
                else -> c.mode == ClarityMode.BRIGHT
            }
            if (!bad) return
            val why = if (with == ComboPart.DIALOGUE) "O Presença sobe a mesma região que o realce de diálogo." else "O Brilho cria agudos que brigam com este objetivo."
            step(ComboPart.CLARITY, true, "Natural", why) { it.copy(clarity = it.clarity.copy(mode = ClarityMode.NATURAL)) }
        }

        /**
         * Confere as combinações do resultado e desliga o que brigar com algum
         * efeito do plano (o EQ, a saturação na curva e o limitador ficam como
         * estão). Brigas antigas que não tocam no plano ficam para o verificador.
         */
        fun resolve(onSpeaker: Boolean): List<PlanStep> {
            val mine = steps.filter { it.on }.map { it.part }.toSet()
            repeat(ComboPart.entries.size) {
                val final = steps.fold(current) { e, st -> st.apply(e) }
                val combos = Combinations.check(final, ComboContext(capture = true, onSpeaker = onSpeaker))
                var changed = false
                for (c in combos) {
                    if (c.parts.none { it in mine }) continue
                    val target = c.parts.firstOrNull { it !in mine && it !in KEEP && it.isOn(final) } ?: continue
                    if (steps.any { it.part == target }) continue
                    steps += PlanStep(target, false, null, "Evita: ${c.title.lowercase()}.") { e -> Combinations.turnOff(e, target) }
                    changed = true
                }
                if (!changed) return steps.toList()
            }
            return steps.toList()
        }

        companion object {
            private val KEEP = setOf(ComboPart.EQ, ComboPart.EQ_SATURATION, ComboPart.LIMITER)
        }
    }
}
