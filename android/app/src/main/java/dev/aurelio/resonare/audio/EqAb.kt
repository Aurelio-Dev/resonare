package dev.aurelio.resonare.audio

/**
 * Comparação A/B do equalizador: duas versões do EQ (modo, gráfico,
 * paramétrico e pré-amp) para alternar com um toque e ouvir (e ver no
 * analisador) a diferença. Os outros efeitos e a correção do fone não mudam.
 *
 * O EQ que está tocando é sempre o do lado ativo; o outro lado fica guardado
 * em [other]. Na primeira troca o outro lado nasce como cópia do atual, então
 * nada muda no som até você mexer. Não é salvo: vale enquanto o app está aberto.
 */
data class EqAb(
    /** Lado tocando agora: 0 = A, 1 = B. */
    val active: Int = 0,
    /** O EQ do outro lado (null = ainda não usado). */
    val other: Part? = null,
) {
    /** A parte do som que o A/B troca. */
    data class Part(
        val eqMode: EqMode,
        val graphic: GraphicEq,
        val parametric: ParametricEq,
        val preampDb: Float,
    ) {
        fun applyTo(e: EqSettings) = e.copy(eqMode = eqMode, graphic = graphic, parametric = parametric, preampDb = preampDb)

        companion object {
            fun of(e: EqSettings) = Part(e.eqMode, e.graphic, e.parametric, e.preampDb)
        }
    }

    val activeLabel: String get() = LABELS[active]
    val otherLabel: String get() = LABELS[1 - active]

    /** Os dois lados são iguais (ou o outro ainda não existe). */
    fun same(current: EqSettings): Boolean = other == null || other == Part.of(current)

    /** Vai para o lado [side]: devolve o EQ novo e o A/B novo. */
    fun select(side: Int, current: EqSettings): Pair<EqSettings, EqAb> {
        if (side == active) return current to this
        val now = Part.of(current)
        val target = other ?: now
        return target.applyTo(current) to EqAb(active = side, other = now)
    }

    /** Copia o lado ativo por cima do outro ("A → B"). */
    fun copyActiveToOther(current: EqSettings): EqAb = copy(other = Part.of(current))

    companion object {
        val LABELS = listOf("A", "B")
    }
}
