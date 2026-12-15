package dev.aurelio.resonare

/**
 * Textos informativos de cada função. Saíram da tela e aparecem numa janela
 * ao tocar no ⓘ (ou segurar a opção).
 */
internal object Infos {
    private val captureYes = Where(Support.YES, "Modo captura", "Samsung Music, YouTube, jogos e a maioria dos apps")
    private val sessionYes = Where(Support.YES, "Modo sessão", "Spotify e players que anunciam a sessão")
    private fun sessionNo(detail: String) = Where(Support.NO, "Modo sessão (Spotify)", detail)
    private fun sessionPartial(detail: String) = Where(Support.PARTIAL, "Modo sessão (Spotify)", detail)

    val MASTER = InfoContent(
        title = "Chave geral",
        icon = RIcons.Power,
        body = "Liga e desliga todo o processamento do Resonare. Desligado, você ouve o som original. " +
            "Ligar de novo também reconecta o modo sessão (resolve quando o Android ou outro app tomou o controle do áudio).",
    )

    val EQ = InfoContent(
        title = "Equalizador",
        icon = RIcons.Eq,
        body = "Gráfico: bandas fixas (5, 10, 15, 25 ou 31, as mesmas frequências do ViPER). Arraste cada banda; toque " +
            "duas vezes para voltar a 0 dB. Trocar o número de bandas recalcula a curva sem mudar o som.\n\n" +
            "Paramétrico: até 16 bandas livres, com tipo de filtro, frequência, ganho e Q. Toque num ponto da curva " +
            "para escolher a banda.\n\n" +
            "O gráfico mostra a curva do seu EQ e, tracejada, a correção do fone (AutoEQ), que entra antes dele. " +
            "Com o modo captura ligado, o analisador desenha atrás da curva o som de verdade (antes e depois do Resonare). " +
            "Pré-amp abaixa tudo para dar espaço aos reforços sem estourar.\n\n" +
            "Comparar A/B guarda duas versões do EQ para você alternar com um toque.",
        where = listOf(
            Where(Support.YES, "Modo captura", "Curva exata"),
            sessionPartial("O Android só aceita faixas: a curva vai em até 31 faixas, uma aproximação bem próxima"),
        ),
        tip = "Prefira cortar o que sobra a reforçar o que falta. Se reforçar muito, abaixe o pré-amp.",
    )

    val PARAMETRIC_Q = InfoContent(
        title = "Q do filtro",
        icon = RIcons.Eq,
        body = "Sino (peaking): Q alto = sino estreito (para cortar uma ressonância); Q baixo = largo e suave.\n\n" +
            "Prateleiras: Q 0,71 é a prateleira normal; acima disso a transição fica mais marcada.\n\n" +
            "Passa-baixa e passa-alta: Q 0,71 corta sem pico; acima disso aparece um pico no corte.\n\n" +
            "Inclinação (só passa-baixa e passa-alta): quanto o som cai depois do corte. 12 dB/oitava é suave; " +
            "24 dB/oitava corta duas vezes mais rápido (são dois filtros em série, conta como 2 das bandas internas). " +
            "Use 24 para tirar um ronco grave ou um chiado agudo sem mexer no que está perto.",
    )

    val ANALYZER = InfoContent(
        title = "Analisador e visualizador",
        icon = RIcons.Spectrum,
        body = "Tem dois grupos. Medir é a ferramenta de ajuste: espectro, cascata 3D e espectrograma. Visualizar é " +
            "para ver a música enquanto ela toca: onda, barras, 3D e ponteiros.\n\n" +
            "O espectro mostra em tempo real como o som está distribuído nas frequências, dos graves (esquerda, 20 Hz) aos " +
            "agudos (direita, 20 kHz). Quanto mais alto, mais forte aquela região está.\n\n" +
            "Antes (linha clara) é o som que chega dos apps; depois (área ciano) é o que sai do Resonare, com EQ e " +
            "todos os efeitos. A diferença entre os dois é o que o Resonare está fazendo.\n\n" +
            "Cada faixa tem 1/24 de oitava, como num analisador de estúdio (RTA): ruído rosa e a maioria das músicas " +
            "ficam mais ou menos retos, então um morro ou um buraco no desenho é um excesso ou uma falta de verdade.",
        points = listOf(
            "Na aba EQ" to "O espectro aparece atrás da curva do EQ. A curva usa a escala da esquerda (ganho do EQ); o espectro tem a escala dele, em nível do som. Ao rolar até as bandas, a curva fica presa no topo (menor) para você ver o que está ajustando.",
            "Nos efeitos" to "A janela de cada efeito de tom (graves, clarity, diálogo...) tem um mini analisador; os de dinâmica e espaço mostram nível e correlação. \"Segure para ouvir sem este efeito\" desliga só aquele efeito enquanto o dedo está no botão: você ouve e vê a diferença na hora. O ícone no topo da aba Efeitos abre a tela cheia.",
            "Medir" to "Espectro (toque ou arraste para ler a frequência, o nível antes/depois e a diferença), Cascata 3D (os últimos segundos em perspectiva, para comparar) e Espectrograma (o tempo descendo, cor = nível).",
            "Onda" to "A forma do som no tempo, como num osciloscópio: esquerdo em roxo, direito em ciano. Separadas, juntas ou Estéreo X-Y (som no meio desenha uma linha em pé; som aberto vira uma nuvem; linha deitada é fase invertida). \"Tempo na tela\" deixa a onda mais apertada ou mais aberta. O tamanho se ajusta sozinho ao volume; o número em dB é o nível de verdade.",
            "Barras" to "As frequências pulando no ritmo da música (24, 48 ou 96 barras, de 30 Hz a 16 kHz), em barras, blocos ou linha, com a marca de pico.",
            "3D" to "Um campo de barras em perspectiva: graves à esquerda, agudos à direita, e o som que passou indo para o fundo. Arraste para girar, use a pinça para aproximar. Câmera de frente, de cima ou girando sozinha; a profundidade é quantos segundos de música cabem no campo.",
            "Ponteiros" to "Dois VU, um por lado, com a inércia de um VU de verdade (0 VU = -18 dBFS; em dB, de -60 a 0), barras de LED, pico, média e correlação.",
            "Som" to "Nos estilos de Visualizar: \"Depois do Resonare\" mostra o som que sai, com tudo; \"Antes\" mostra o que chega dos apps.",
            "Tela cheia" to "Nos estilos de Visualizar, o ícone de expandir esconde tudo e deixa só o desenho. Toque para mostrar os controles; deslize para os lados (ou use as setas) para trocar o estilo.",
            "Pausar" to "Congela o desenho para olhar com calma.",
            "Velocidade da queda" to "Rápida mostra cada batida; lenta mostra a média, melhor para ajustar o EQ.",
            "Picos" to "Uma linha fina que segura o ponto mais alto por um tempo e depois desce.",
        ),
        where = listOf(
            Where(Support.YES, "Modo captura", "Mede o som capturado (antes) e o que sai do Resonare (depois)"),
            sessionNo("Não mostra nada: no modo sessão o Android não entrega o áudio ao app"),
        ),
        tip = "Só roda com a tela visível (Início, aba EQ ou o analisador): fechado ou com a tela apagada, não gasta bateria e não pesa no áudio. " +
            "Para ajustar o EQ, deixe a velocidade lenta, toque uma música que você conhece e procure o que está sobrando " +
            "(morros) antes de reforçar o que falta.",
    )

    val ANALYZER_LEVELS = InfoContent(
        title = "Nível e correlação",
        icon = RIcons.Spectrum,
        body = "E e D: nível de cada lado do som que sai do Resonare, em dBFS (0 = o máximo antes de distorcer). A " +
            "barra é a média (RMS), o traço é o pico. A barra fica laranja quando o pico passa de -1 dBFS.\n\n" +
            "C: correlação estéreo. +1 = os dois lados iguais (mono); perto de 0 = som bem aberto; negativo = um lado " +
            "com a fase invertida, que some quando alguém ouve em mono (ex.: caixinha Bluetooth).",
        where = listOf(Where(Support.YES, "Modo captura", "Medido na saída do Resonare"), sessionNo("Não existe no modo sessão")),
    )

    val AB = InfoContent(
        title = "Comparar A/B",
        icon = RIcons.Eq,
        body = "Guarda duas versões do equalizador (modo, bandas e pré-amp) para você trocar com um toque e ouvir qual " +
            "fica melhor. Os outros efeitos e a correção do fone não mudam.\n\n" +
            "Como usar: ajuste o EQ no A, toque em B (começa igual ao A), mude o que quiser e alterne entre A e B. " +
            "\"Copiar\" joga o lado que está tocando por cima do outro.\n\n" +
            "O lado que está tocando é o EQ de verdade (é ele que fica salvo). O outro só vale enquanto o app está aberto.",
        where = listOf(
            Where(Support.YES, "Modo captura", "Troca na hora, sem estalo"),
            Where(Support.YES, "Modo sessão (Spotify)", "Troca na hora"),
        ),
        tip = "Com o analisador aberto, alterne A e B e veja a diferença no desenho além de ouvir.",
    )

    val PRESETS = InfoContent(
        title = "Presets",
        icon = RIcons.Save,
        body = "Guarde o som atual (EQ, EQ dinâmico, graves, grave psicoacústico, clarity, realce de diálogo, modo jogo, compressor, volume uniforme, imagem estéreo, " +
            "convolver, surround, crossfeed, alto-falante, volume e limitador) com um nome e volte para ele com um toque. A chave geral e a correção do fone não mudam ao aplicar.\n\n" +
            "Importar aceita arquivos do Resonare e presets do ViPER4Android (.xml, .json, .prf). Você vê o que " +
            "entrou e o que foi ignorado antes de salvar.\n\n" +
            "Do app: predefinições prontas (Rock, Pop, R&B, Reforço vocal, Podcast...). Diferente dos seus presets, elas mexem só no EQ " +
            "(bandas e pré-amp): efeitos, correção do fone, perfil auditivo, volume e balanço ficam como estão. Cada uma é uma curva " +
            "suave que o app leva para o número de bandas que você usa (5 a 31, ou paramétrico), então o Rock soa igual em todas; com " +
            "mais bandas só fica mais fiel. O pré-amp desce o tanto do maior reforço da curva, para não distorcer: se achar mais baixo, " +
            "suba o volume do aparelho.\n\n" +
            "Quer uma versão sua? Aplique, ajuste por cima e toque em Salvar som atual (o nome sugerido é \"Meu Rock\", por exemplo).\n\n" +
            "Segure um preset seu (ou toque em ⋮) para aplicar, salvar o som atual nele, renomear, exportar ou apagar. Apagou sem querer? " +
            "Toque em Desfazer logo em seguida. As predefinições do app não se apagam.\n\n" +
            "Quer guardar só um efeito (por exemplo, só o compressor)? Use \"Meus prontos\" dentro da janela do efeito.",
    )

    val BASS = InfoContent(
        title = "Reforço de graves",
        icon = RIcons.Bass,
        body = "Reforça os graves até a frequência escolhida. O modo dinâmico segura o reforço quando o grave já está " +
            "forte, para não distorcer.",
        where = listOf(captureYes, sessionPartial("Funciona, mas sem o modo dinâmico")),
        tip = "Fone: reforce embaixo (50 a 80 Hz). Alto-falante do celular: ele quase não toca abaixo de 150 Hz, então " +
            "reforce mais alto (140 a 180 Hz) e deixe o dinâmico ligado.",
    )

    val PSYCHO_BASS = InfoContent(
        title = "Grave psicoacústico",
        icon = RIcons.PsychoBass,
        body = "Faz um fone pequeno ou o alto-falante do celular parecer ter mais grave do que consegue tocar. O " +
            "ouvido reconhece uma nota pelos harmônicos dela (o dobro, o triplo da frequência...), mesmo sem a nota " +
            "em si: é a \"fundamental ausente\". Então, em vez de reforçar um grave que o fone não reproduz (só " +
            "distorce e gasta volume), o Resonare cria os harmônicos desse grave, numa região que ele toca bem.\n\n" +
            "Diferente do reforço de graves (que sobe o grave de verdade) e do grave virtual da otimização de " +
            "alto-falante (que é mais simples e preso ao corte dele): aqui você escolhe a frequência, quantos " +
            "harmônicos e quanto do grave original fica.",
        points = listOf(
            "Abaixo de" to "Os graves abaixo desta frequência viram harmônicos. Fone: 60 a 100 Hz. Alto-falante: 120 a 180 Hz.",
            "Intensidade" to "Volume do grave virtual.",
            "Harmônicos" to "Até qual harmônico criar. Menos (2º) = mais limpo e discreto; mais (4º, 5º) = mais \"punch\", mais presente.",
            "Grave original" to "Quanto do grave de verdade fica. 100% no fone; abaixe no alto-falante do celular, que só distorce com ele.",
        ),
        where = listOf(captureYes, sessionNo("Não existe no modo sessão: criar harmônicos não é um EQ, e o Android só oferece EQ ali")),
        tip = "Comece pelo pronto \"Fone\" e suba a intensidade aos poucos. Com o reforço de graves ligado junto, " +
            "abaixe um dos dois para não embolar.",
    )

    val TUBE = InfoContent(
        title = "Simulador de válvula",
        icon = RIcons.Tube,
        body = "Imita um pré-amplificador valvulado: o som passa por uma curva de válvula, que arredonda os picos e cria " +
            "harmônicos. Os pares (a oitava acima da nota) soam quentes e encorpados; os ímpares soam mais ásperos, com " +
            "\"drive\". Bem dosado, deixa a música mais cheia e gostosa de ouvir, sem parecer distorcida.\n\n" +
            "O medidor da janela mostra quanto de cada harmônico a válvula está criando agora, com a música que está tocando.",
        points = listOf(
            "Calor" to "Quanto a válvula é empurrada. Mais calor = mais harmônicos e picos mais redondos.",
            "Caráter" to "Macio: discreto. Quente: mais pares (a oitava), o som de válvula clássico. Rasgado: mais ímpares, com pegada de guitarra. " +
                "Duplo: duas válvulas em série, como nos aparelhos de masterização: o Calor empurra a 1ª, a Densidade a 2ª e o Ar dá um brilho suave acima de 10 kHz.",
            "Mistura" to "Quanto do som com válvula entra junto do original. Abaixo de 100%, o original continua firme e só ganha o calor por baixo.",
            "Avançado" to "Viés (mais ou menos pares que o caráter), tom (agudos depois da válvula) e volume automático (mantém o volume com qualquer calor).",
        ),
        where = listOf(captureYes, sessionNo("Não existe no modo sessão: criar harmônicos não é um EQ")),
        tip = "Comece pelo pronto \"Quente\" e segure \"ouvir sem este efeito\" para comparar. Se o som cansar, abaixe o calor ou a mistura.",
    )

    val TAPE = InfoContent(
        title = "Gravador de fita",
        icon = RIcons.Tape,
        body = "Imita passar a música por um gravador de fita de estúdio. A fita arredonda os picos com uma compressão " +
            "suave (a \"cola\"), cria harmônicos ímpares discretos, incha um pouco o grave e deixa o agudo mais macio. " +
            "É o som \"analógico\" de muitos discos antigos.\n\n" +
            "O gráfico mostra a cor da fita na velocidade escolhida; os medidores mostram quanto ela está comprimindo e " +
            "quanto de harmônico está criando agora, com a música que está tocando.",
        points = listOf(
            "Saturação" to "Quanto a fita é empurrada. Mais saturação = picos mais redondos e mais harmônicos.",
            "Velocidade" to "19 cm/s: grave mais gordo e agudo mais macio (cassete). 38 cm/s: o meio-termo de estúdio. 76 cm/s: mais limpa e aberta.",
            "Mistura" to "Quanto do som com fita entra junto do original.",
            "Avançado" to "Grave encorpado (o inchaço do grave), agudo, oscilação (wow e flutter, a variação de velocidade da fita), " +
                "chiado (só aparece com música tocando) e volume automático.",
        ),
        where = listOf(captureYes, sessionNo("Não existe no modo sessão: saturar e oscilar não é um EQ")),
        tip = "Comece pelo pronto \"Fita 38 padrão\". Para dar só uma \"cola\" sem mudar o caráter, use \"Cola da mix\".",
    )

    val EQ_SATURATION = InfoContent(
        title = "Saturação na curva",
        icon = RIcons.Saturation,
        body = "Cada banda do EQ paramétrico pode ter saturação só na faixa dela, como se só aquele pedaço do som passasse " +
            "por uma válvula ou por uma fita. Dá para esquentar só o grave, dar corpo só à voz ou brilho só aos agudos, sem " +
            "sujar o resto. Funciona mesmo com a banda em 0 dB: aí ela só satura, sem mudar o volume da faixa.\n\n" +
            "Na curva, a zona laranja mostra onde há saturação (mais alta = mais saturação) e os tracinhos mostram onde " +
            "nascem os harmônicos (2x, 3x e 4x a frequência da banda).",
        points = listOf(
            "Válvula" to "Harmônicos pares: calor e corpo.",
            "Fita" to "Harmônicos ímpares e compressão suave: arredonda os picos e \"cola\" a faixa.",
            "Dose geral" to "Multiplica a saturação de todas as bandas de uma vez (até 150%). Em 0% desliga sem perder o que foi ajustado.",
            "Mistura" to "Quanto do som saturado entra junto do original.",
            "Compensar volume" to "Mantém o volume parecido quando a saturação sobe.",
            "Avançado" to "Qualidade (sobreamostragem 2x ou 4x: 4x tem menos ruído nos agudos e gasta mais bateria), harmônicos " +
                "pares e ímpares e se a saturação vem antes ou depois do ganho da banda.",
        ),
        where = listOf(captureYes, sessionNo("No modo sessão a curva do EQ continua valendo, mas sem a saturação")),
        tip = "Só no EQ paramétrico. Fica salva junto com o preset do EQ. Comece com 30% a 50% numa banda e compare segurando \"ouvir sem\".",
    )

    val SPECTRUM_EXTENSION = InfoContent(
        title = "Extensão de espectro",
        icon = RIcons.SpectrumExt,
        body = "Música comprimida (MP3, streaming em qualidade baixa, áudio de vídeo) costuma vir sem os agudos mais altos: " +
            "o codec corta tudo acima de 15 ou 16 kHz para economizar. Este efeito recria esses agudos a partir da oitava " +
            "de baixo, com harmônicos que seguem a música, e devolve o \"ar\" e o brilho que faltavam.\n\n" +
            "No Automático, o Resonare acha sozinho onde a música corta e começa a recriar a partir da metade dessa " +
            "frequência. Se a música não tem corte (sem perda), ele usa a frequência do Manual.",
        points = listOf(
            "Começar em" to "Automático acha o corte da música; Manual usa a frequência que você escolher (7,6 kHz é a do ViPER4Android).",
            "Intensidade" to "Volume dos agudos recriados. Comece baixo: agudo recriado demais vira chiado.",
            "Avançado" to "Frequência manual, até qual harmônico criar e \"suavizar chiado\" (um filtro que tira o mais áspero).",
        ),
        where = listOf(captureYes, sessionNo("Não existe no modo sessão: recriar agudos não é um EQ")),
        tip = "Com o efeito ligado e a música tocando, o gráfico mostra a música e os agudos recriados. Em música sem perda, quase não precisa.",
    )

    val FET_COMPRESSOR = InfoContent(
        title = "Compressor FET",
        icon = RIcons.Fet,
        body = "Um compressor de uma banda só, rápido e com pegada, no espírito dos compressores de estúdio com transistor " +
            "(FET). Segura o que passa do limiar e deixa o som mais presente e constante. Diferente do compressor " +
            "multibanda, ele age no som inteiro de uma vez: é o que dá o \"punch\" de bateria e voz na frente.\n\n" +
            "O ponteiro mostra quanto ele está abaixando agora (redução de ganho).",
        points = listOf(
            "Compressão" to "O limiar: abaixo dele nada muda. Mais para a esquerda = comprime mais coisa.",
            "Razão" to "Quanto comprime o que passa: 4:1 = cada 4 dB acima viram 1. \"Tudo\" é o truque de apertar todos os botões juntos: agressivo e sujo.",
            "Mistura" to "Compressão paralela: abaixo de 100%, o som comprimido entra junto do original, que mantém os picos vivos.",
            "Avançado" to "Ataque, liberação, joelho e ganho (cada um com \"Auto\"), como o nível é medido e \"evitar estouro\".",
        ),
        where = listOf(captureYes, sessionNo("Não existe no modo sessão: o Android só oferece o compressor multibanda ali")),
        tip = "Comece pelo pronto \"Com pegada\". Se a música perder a vida, suba a compressão (para a direita) ou abaixe a mistura.",
    )

    val REVERB = InfoContent(
        title = "Reverberação",
        icon = RIcons.Reverb,
        body = "Coloca o som numa sala: as reflexões nas paredes formam uma \"cauda\" que continua depois de cada nota. " +
            "Uma reverb leve tira a sensação de som \"seco\" e de dentro da cabeça no fone; uma grande imita um salão ou uma igreja.\n\n" +
            "Diferente do convolver (que usa um arquivo .irs gravado numa sala de verdade), aqui a sala é ajustável e não precisa de arquivo.",
        points = listOf(
            "Tamanho da sala" to "Quanto a cauda dura. O gráfico mostra o tempo.",
            "Quantidade" to "Volume da reverb junto do som original. Pouco já faz diferença.",
            "Abafamento" to "Quanto os agudos morrem antes na cauda, como numa sala com cortinas e sofá.",
            "Largura" to "Quanto a cauda se abre para os lados. 0% deixa a reverb no centro.",
            "Avançado" to "Pré-atraso (separa a voz da cauda), som original e cortes de grave e agudo só na reverb.",
        ),
        where = listOf(captureYes, sessionNo("Não existe no modo sessão: o Android não deixa somar uma sala ali")),
        tip = "Comece por um pronto (\"Sala média\", \"Fora da cabeça\" para fone) e suba a quantidade aos poucos. Com o convolver ou o surround ligados, use pouca.",
    )

    val CLARITY = InfoContent(
        title = "Clarity",
        icon = RIcons.Clarity,
        body = "Deixa o som mais claro e com mais detalhe, como o ViPER Clarity.\n\n" +
            "Natural: realça os agudos de leve.\nBrilho: além disso, gera harmônicos e dá \"ar\" até em gravação abafada.\n" +
            "Presença: destaca a voz e o ataque dos instrumentos sem subir o chiado.",
        where = listOf(captureYes, sessionPartial("Natural e Presença entram na curva do EQ; o Brilho soa como o Natural")),
        tip = "Comece com 3 a 6 dB. Fone escuro ou abafado: Natural em 3 a 5 kHz. Voz e podcast: Presença em 2,5 a 3,5 kHz.",
    )

    fun compressor(sessionUnsupported: Boolean) = InfoContent(
        title = "Compressor multibanda",
        icon = RIcons.Compressor,
        body = "Divide o som em graves, médios e agudos e comprime cada parte sozinha: o que é baixo sobe, o que é alto " +
            "segura. Deixa o som mais \"cheio\" e constante, bom para ouvir com barulho em volta e no alto-falante do celular.\n\n" +
            "Nos ajustes avançados: limiar (a partir de onde comprime), razão (quanto comprime: 4:1 = cada 4 dB acima do " +
            "limiar viram 1) e ganho (sobe a banda depois de comprimir). Ataque curto segura picos; soltura longa soa mais natural.",
        where = listOf(
            captureYes,
            if (sessionUnsupported) sessionNo("Este aparelho não aceita o compressor no modo sessão")
            else sessionPartial("Depende do aparelho: alguns recusam"),
        ),
        tip = "Comece pelo \"Médio\". Se o som parecer \"respirar\" ou bombear, troque para \"Suave\".",
    )

    val LEVELER = InfoContent(
        title = "Volume uniforme",
        icon = RIcons.Leveler,
        subtitle = "Nivelador de volume por LUFS",
        body = "Deixa músicas, vídeos e apps com o mesmo volume: o que está baixo sobe devagar, o que está alto desce. " +
            "Ele mede o volume do jeito do Spotify, do YouTube e das TVs (LUFS, norma ITU-R BS.1770), que é o volume " +
            "que o ouvido sente, e não o pico do sinal.\n\n" +
            "Se algo fica muito mais alto de repente (propaganda, vídeo estourado), ele desce bem mais rápido, para não assustar.",
        points = listOf(
            "Entre músicas" to "Mede os últimos 3 s. Música baixa e música alta acabam no mesmo volume, mas o refrão continua " +
                "mais forte que a estrofe: a dinâmica de cada faixa fica.",
            "Constante" to "Mede os últimos 0,4 s e segura o volume quase o tempo todo. Bom para TV e vídeo à noite (diálogo " +
                "baixo e explosão alta ficam parecidos).",
            "Alvo" to "O volume que ele busca, em LUFS. -14 é o do Spotify e do YouTube; -16, o da Apple Music; -18 a -23, " +
                "mais baixo e com mais folga.",
            "Sobe até" to "O máximo que ele pode aumentar (para não subir demais um áudio muito baixo ou o chiado).",
            "Medidores" to "Na janela: o volume medido agora (LUFS), quanto ele está somando ou tirando e o volume que sai.",
        ),
        where = listOf(captureYes, sessionNo("Não existe no modo sessão: o Android não mede o volume ali")),
        tip = "Para ouvir música no aleatório ou trocar de app sem mexer no volume: \"Entre músicas\", alvo -16, velocidade " +
            "Normal. Com o limitador ligado, alvos acima de -12 podem ficar achatados.",
    )

    val DIALOGUE = InfoContent(
        title = "Realce de diálogo",
        icon = RIcons.Dialogue,
        body = "Deixa a fala mais clara em filmes, séries, vídeos e podcasts. Nos filmes a voz fica no centro e a trilha e os " +
            "efeitos ficam espalhados; o Resonare realça a faixa da voz (em volta de 2,5 kHz, onde ficam as consoantes) " +
            "no centro e pode abaixar o que está nos lados.",
        points = listOf(
            "Voz" to "Quanto a voz sobe (até +9 dB na faixa da fala).",
            "Fundo" to "Quanto a trilha e a ambiência (os lados) descem enquanto alguém fala (até -8 dB).",
            "Automático" to "Só age quando detecta fala no centro. Em música, silêncio ou som muito aberto, o realce recua " +
                "sozinho. Desligado, age o tempo todo.",
            "Medidor" to "Na janela: a barra \"Voz agora\" sobe quando ele detecta fala.",
        ),
        where = listOf(
            captureYes,
            sessionPartial("Só o realce fixo da voz (vira EQ); detectar a fala e abaixar o fundo ficam no modo captura"),
        ),
        tip = "Comece no \"Médio\". Filme com trilha alta: \"Forte\". Ouvindo música, deixe o automático ligado ou desligue o " +
            "efeito. Combina com o Volume uniforme em \"Constante\" para ver filme à noite.",
    )

    val GAME = InfoContent(
        title = "Modo jogo",
        icon = RIcons.Game,
        body = "Ajuda a ouvir o que importa no jogo: passos, recargas e sons ao longe ficam mais fáceis de ouvir, e as " +
            "explosões não abafam o resto. Não usa antecipação, então não soma atraso.",
        points = listOf(
            "Passos" to "Realça os agudos (acima de 1,5 kHz) e, mais ainda, o \"toc\" de cada passo (até +9 dB no ataque).",
            "Explosões" to "Segura os graves fortes (abaixo de 200 Hz): explosão e tiro grave não estouram nem cobrem o resto.",
            "Sons baixos" to "O que está baixo sobe (até +12 dB); o que já está alto não muda. O silêncio não sobe (sem chiado).",
            "Posição" to "Abre os lados de médios e agudos: fica mais fácil saber se o passo vem da esquerda ou da direita.",
            "Baixa latência" to "No modo captura, usa blocos de 5 ms e um buffer pequeno, que cresce sozinho se o som falhar. " +
                "Vale só enquanto o modo jogo está ligado.",
        ),
        where = listOf(
            captureYes,
            sessionPartial("Só a presença dos passos e um corte leve de graves (viram EQ); o resto fica no modo captura"),
        ),
        tip = "\"Competitivo\" para jogo de tiro com fone; \"Imersivo\" para jogo de história. O perfil \"Jogo\" já vem com ele " +
            "ligado. O modo sessão não atrasa nada, mas a maioria dos jogos não anuncia a sessão: no celular, use o modo captura.",
    )

    val LIMITER = InfoContent(
        title = "Limitador",
        icon = RIcons.Limiter,
        body = "Nenhum pico passa do teto, então o som não estoura. \"Ganho\" é o maximizador: deixa o som mais alto " +
            "sem estourar.\n\nSoltura curta = mais alto e mais \"apertado\"; longa = mais natural.",
        where = listOf(captureYes, sessionYes),
        tip = "Deixe ligado com teto em -1 dB: protege quando você reforça graves ou sobe o volume.",
    )

    val STEREO_IMAGE = InfoContent(
        title = "Imagem estéreo",
        icon = RIcons.StereoImage,
        body = "Alarga ou estreita o palco. O som é separado em \"centro\" (o que está igual nos dois lados: voz, bumbo, " +
            "baixo) e \"lados\" (o que difere: ambiência, reverberação, guitarras abertas). A largura sobe ou desce só os " +
            "lados, então a voz continua no mesmo lugar e com o mesmo volume.\n\n" +
            "A largura é separada em graves, médios e agudos. O normal é deixar o grave no centro (mais firme, sem " +
            "\"fase\" estranha) e abrir médios e agudos.",
        points = listOf(
            "Largura" to "Médios e agudos. 100% = original; 0% = mono; 200% = lados com o dobro.",
            "Graves" to "Largura dos graves. 0% = grave no centro (recomendado).",
            "Correlação" to "Medidor na janela: perto de +1 = quase mono; perto de 0 = bem aberto; negativo = fase invertida " +
                "(o som some ao tocar em mono, ex.: numa caixinha). Se ficar negativo, abaixe a largura.",
            "Avançado" to "Agudos separados dos médios e as frequências que dividem as faixas.",
        ),
        where = listOf(captureYes, sessionNo("Não existe no modo sessão: o Android não deixa misturar os canais ali")),
        tip = "Fone: \"Amplo\" abre o palco sem exagero. Ouvindo com um fone só (ou no alto-falante mono): \"Mono\". " +
            "Com o surround ou o crossfeed ligados, use pouca largura (eles já mexem no palco).",
    )

    val SPATIAL_EQ = InfoContent(
        title = "EQ espacial",
        icon = RIcons.SpatialEq,
        body = "Um EQ em que cada banda tem, além do ganho, a profundidade: põe aquela parte do som mais perto ou mais " +
            "longe de você.\n\n" +
            "Longe: a região da banda é mandada para uma sala virtual (o mesmo modelo de cabeça e de sala do surround) e o " +
            "som direto dela diminui. É assim que o ouvido percebe distância: menos som direto, mais sala. Aquela parte " +
            "sai de dentro da cabeça e vai para o fundo do palco.\n\n" +
            "Perto: a região fica mais seca e mais no centro. A reverberação e o espalhamento da gravação moram nos " +
            "\"lados\" do estéreo, e a banda tira parte dos lados só ali.\n\n" +
            "Inspirado no Spatial EQ da Riverflux Audio. O algoritmo deles não é público, então este é o nosso jeito de " +
            "fazer a mesma ideia.",
        points = listOf(
            "Mapa" to "Frequência na horizontal; profundidade na vertical (longe em cima, perto embaixo). Arraste os pontos. " +
                "A faixa clara em volta do ponto mostra a região que a banda pega.",
            "Profundidade" to "-100 = bem perto, 0 = normal, +100 = bem longe.",
            "Ganho" to "Como num EQ comum: sobe ou desce a região, -12 a +12 dB.",
            "Largura (Q)" to "Q baixo pega uma região larga; Q alto, uma faixa estreita.",
            "Sala" to "Tamanho da sala virtual do \"longe\": pequena (perto e seca), média ou grande (fundo e com mais eco).",
            "Medidores" to "A correlação desce quando o som abre (longe) e sobe quando ele vai para o centro (perto). " +
                "O espectro atrás do mapa ajuda a achar onde está a voz, o grave etc.",
        ),
        where = listOf(captureYes, sessionNo("Não existe no modo sessão: o Android não deixa misturar os canais nem usar sala virtual ali")),
        tip = "Comece por um pronto (\"Voz à frente\", \"Palco amplo\", \"Fora da cabeça\" para fone...) e segure \"ouvir sem este efeito\" para comparar. Funciona " +
            "melhor em fone e só em estéreo. Com o surround ligado, o que está longe vai ainda mais para o fundo.",
    )

    val MY_PRESETS = InfoContent(
        title = "Meus prontos",
        icon = RIcons.Save,
        body = "Guarde os ajustes deste efeito com um nome e volte para eles com um toque. Cada efeito tem a sua lista, " +
            "separada dos prontos do app (que não mudam).\n\n" +
            "Um pronto guarda só este efeito: o EQ, os outros efeitos, a correção do fone e o volume ficam como estão. " +
            "Usar um pronto também não liga nem desliga o efeito; a chave no topo da janela continua mandando.",
        points = listOf(
            "Salvar" to "O botão ao lado de \"Meus prontos\" (ou o de baixo da lista) guarda os ajustes que estão na janela agora. " +
                "Com o nome de um pronto que já existe, ele é substituído.",
            "Lista" to "Toque em \"Meus prontos\" para ver todos, com busca pelo nome. O ✓ marca o que bate com o som de agora.",
            "Mudar um pronto" to "Toque em ⋮ (ou segure o pronto) para salvar os ajustes atuais nele, renomear ou excluir. " +
                "Excluiu sem querer? Toque em Desfazer logo em seguida.",
            "Presets da aba EQ" to "Continuam guardando o som inteiro (EQ e todos os efeitos). Os prontos daqui são só do efeito.",
        ),
        tip = "Ficam salvos no aparelho e sobrevivem a fechar o app e a instalar uma versão nova por cima.",
    )

    val PRESETS_WITH_APP = InfoContent(
        title = "Prontos",
        icon = RIcons.Save,
        body = "Pontos de partida para este efeito numa lista só: os seus em cima e os que vêm com o app embaixo, em " +
            "grupos, cada um com uma frase de para que serve.\n\n" +
            "Um pronto mexe só neste efeito: o EQ, os outros efeitos, a correção do fone e o volume ficam como estão. " +
            "Usar um pronto também não liga nem desliga o efeito; a chave no topo da janela continua mandando.",
        points = listOf(
            "Do app" to "Toque para usar. Não dá para renomear nem apagar, mas você pode mudar os ajustes e salvar como seu.",
            "Seus" to "O botão ao lado de \"Prontos\" (ou o de baixo da lista) guarda os ajustes que estão na janela agora. " +
                "Toque em ⋮ (ou segure) para salvar por cima, renomear ou excluir.",
            "Busca" to "Procura pelo nome nos seus e nos do app. O ✓ marca o que bate com o som de agora.",
        ),
        tip = "Os seus ficam salvos no aparelho e sobrevivem a fechar o app e a instalar uma versão nova por cima.",
    )

    val DYNAMIC_EQ = InfoContent(
        title = "EQ dinâmico",
        icon = RIcons.DynamicEq,
        body = "Bandas de EQ que só agem quando precisam. Cada banda escuta a própria faixa e, quando o som dela passa do " +
            "limiar, corta (ou reforça) até o máximo que você escolheu. Quando o som volta, ela solta.\n\n" +
            "Exemplos: cortar o \"s\" ardido da voz (sibilância) só quando ele aparece; segurar o grave que embola só nas " +
            "notas fortes; e, no modo \"abaixo do limiar\", reforçar o grave só quando a música está baixa.",
        points = listOf(
            "Tipo" to "Sino (uma faixa em volta da frequência), Graves (tudo abaixo) ou Agudos (tudo acima).",
            "Limiar" to "Nível da faixa a partir do qual a banda age. Mais baixo = age mais vezes.",
            "Faixa" to "O máximo que ela corta (negativo) ou reforça (positivo).",
            "Ataque e soltura" to "Quão rápido a banda entra em ação e quão rápido ela solta. Sibilância: ataque curto (1 a 3 ms).",
            "Quando" to "Acima do limiar (o normal) ou abaixo dele (reforçar o que está baixo).",
            "Medidor" to "Com a captura ligada, a janela mostra quanto cada banda está agindo agora.",
        ),
        where = listOf(captureYes, sessionNo("Não existe no modo sessão: o Android não tem EQ que reage ao nível por faixa")),
        tip = "Comece por um pronto: \"Equilibrado\" serve para quase tudo, e a lista \"Prontos\" tem outros para fone cansativo, pratos, filmes etc. Para afinar, toque a música e " +
            "baixe o limiar até o medidor da banda mexer só nos trechos que incomodam.",
    )

    val CROSSFEED = InfoContent(
        title = "Crossfeed",
        icon = RIcons.Crossfeed,
        body = "No fone, cada ouvido só escuta o seu lado. O crossfeed passa um pouco de cada lado para o outro, como " +
            "numa caixa de som: músicas com instrumento só de um lado cansam menos.\n\n" +
            "Separação menor = mais mistura (som mais \"no meio\" da cabeça).",
        where = listOf(captureYes, sessionNo("Não existe no modo sessão")),
        tip = "Use só no fone. Comece pelo \"Padrão\"; o \"Jan Meier\" é o mais forte.",
    )

    val CONVOLVER = InfoContent(
        title = "Convolver",
        icon = RIcons.Convolver,
        body = "Aplica ao som uma \"resposta ao impulso\" (IR): a gravação de como uma sala, uma caixa de som ou um " +
            "fone soam. É o efeito dos arquivos .irs do ViPER4Android; também aceita .wav.\n\n" +
            "Com a IR de uma sala você ouve a música como se estivesse nela; com a de uma caixa de som ou de um fone, " +
            "o timbre dela. Importe pelo botão da janela, ou abra o .irs com o Resonare (\"Abrir com\").",
        points = listOf(
            "Mistura" to "Quanto do som convolvido entra. 100% = só ele; abaixe para misturar com o original (bom para salas e reverbs).",
            "Ganho" to "Volume do som convolvido. O Resonare já ajusta o volume de cada IR; use para afinar.",
            "Cross-channel" to "Mistura o outro canal antes da convolução (como no Viper). 100% = mono.",
            "Arquivos" to "IR mono, estéreo ou true stereo (4 canais), até 10 s, qualquer taxa (é convertida).",
        ),
        where = listOf(captureYes, sessionNo("Não existe no modo sessão: o Android não tem convolução no DynamicsProcessing")),
        tip = "IRs longas (salas grandes) gastam mais bateria. Presets do Viper que usam um .irs ligam o convolver " +
            "sozinhos quando o arquivo já está no app.",
    )

    val SURROUND = InfoContent(
        title = "Surround virtual",
        icon = RIcons.Surround,
        body = "No fone, o som parece tocar \"dentro da cabeça\". O surround virtual põe duas caixas de som virtuais " +
            "na sua frente, numa sala, e calcula como o som de cada uma chega em cada ouvido (o atraso e o filtro que a " +
            "cabeça e a orelha fazem, a HRTF). O palco abre e sai da cabeça, como ouvir caixas de som.\n\n" +
            "Simples: um modelo de cabeça, leve e com pouca mudança de timbre (é o \"Headphone Surround\" para quem " +
            "só quer abrir o palco). KEMAR: a HRTF medida num boneco de testes (KEMAR, do MIT Media Lab), que vem no " +
            "app. Arquivo SOFA: a sua própria HRTF (formato SOFA/AES69), se você tiver uma medição ou quiser testar outras.\n\n" +
            "Por padrão fica em pausa no alto-falante do celular (lá não faz sentido) e volta sozinho no fone.",
        points = listOf(
            "Intensidade" to "Leve, Médio ou Forte: abertura das caixas e quanto de sala.",
            "Mistura" to "Quanto do som virtualizado entra. 100% = só ele.",
            "Ângulo" to "Abertura das caixas virtuais (30° é o estéreo padrão). Mais = palco mais largo.",
            "Distância" to "Distância das caixas. Com sala, mais longe = mais sala e menos som direto.",
            "Tamanho da sala e sala" to "Sala pequena e seca até sala grande; \"Sala\" em 0% tira as reflexões (só a cabeça).",
            "Onde achar .sofa" to "sofacoustics.org/data/database (ARI, CIPIC, LISTEN, SADIE II, MIT KEMAR...). Use arquivos de HRIR " +
                "(\"SimpleFreeFieldHRIR\"). Importe pela janela ou abra o .sofa com o Resonare.",
        ),
        where = listOf(captureYes, sessionNo("Não existe no modo sessão: o Android não tem convolução no DynamicsProcessing")),
        tip = "Desligue o crossfeed com o surround ligado (o surround já mistura os lados). HRTF do KEMAR: Bill Gardner " +
            "e Keith Martin, MIT Media Lab (uso livre com citação). Leitura de SOFA: libmysofa (Christian Hoene, licença BSD).",
    )

    val SPEAKER = InfoContent(
        title = "Otimização de alto-falante",
        icon = RIcons.Phone,
        body = "Para o alto-falante do celular, que quase não toca grave: corta o grave que ele não reproduz (só " +
            "distorce e gasta volume), põe no lugar um grave \"virtual\" (harmônicos que o ouvido entende como grave) " +
            "e segura o grave forte antes de ele distorcer.\n\n\"Só no alto-falante\" deixa a otimização em pausa no fone.",
        where = listOf(captureYes, sessionPartial("Só o corte; grave virtual e proteção só no modo captura")),
        tip = "O corte certo depende do aparelho: comece em 150 Hz e suba até o grave parar de \"vibrar\" ou distorcer " +
            "no volume máximo. Combina com o reforço de graves em \"Alto-falante\".",
    )

    val OUTPUT = InfoContent(
        title = "Volume e balanço",
        icon = RIcons.Volume,
        body = "Volume: ganho final do Resonare (acima de 0 dB, o limitador segura os picos).\n\nBalanço: puxa o som " +
            "para um lado abaixando o outro, útil para fone com um lado mais fraco ou para ouvir melhor de um ouvido.",
        where = listOf(captureYes, sessionYes),
    )

    val CORRECTION = InfoContent(
        title = "Correção do fone (AutoEQ)",
        icon = RIcons.Headphones,
        body = "Escolha o modelo do seu fone e o Resonare aplica a correção medida pelo projeto AutoEQ, que deixa o " +
            "fone perto da curva de referência (Harman). O seu EQ continua valendo por cima dela.\n\n" +
            "Fica guardada no perfil da saída que está tocando: cada fone usa a sua correção. Presets não mexem nela.\n\n" +
            "\"Importar .txt\" aceita o ParametricEQ.txt do AutoEQ ou uma configuração do Equalizer APO. Dados do " +
            "AutoEQ (Jaakko Pasanen, licença MIT), embutidos no app: funciona sem internet.",
        where = listOf(
            Where(Support.YES, "Modo captura", "Correção exata"),
            sessionPartial("Os filtros estreitos ficam aproximados (o Android só aceita faixas)"),
        ),
        tip = "Se o seu fone não está no banco, teste um modelo irmão da mesma marca com cuidado: variações como Pro e Pro+ soam diferente.",
    )

    val HEARING = InfoContent(
        title = "Perfil auditivo",
        icon = RIcons.Ear,
        subtitle = "Não é exame médico",
        body = "Um teste de uns 5 minutos com bipes em cada ouvido mede em que frequências você ouve menos. " +
            "O Resonare compara com a curva de audição normal e monta um EQ para cada ouvido, que reforça só onde " +
            "você ouve menos (o lado que ouve pior recebe mais).\n\n" +
            "A medida é relativa: o ponto em que você ouve melhor vira o zero. Por isso não importa o volume em que " +
            "você ouve música depois, e o resultado não diz se a sua audição é \"boa\" ou \"ruim\".\n\n" +
            "Intensidade: quanto da diferença é compensada. 50% é o ponto de partida usado em aparelhos auditivos; " +
            "100% costuma soar brilhante demais. O reforço máximo é de +12 dB, e a pré-amplificação desce sozinha " +
            "para não estourar.\n\n" +
            "Fica guardado no perfil da saída que estava tocando no teste, junto da correção do fone, e presets não " +
            "mexem nele. Entra depois da correção do fone e antes do seu EQ. Se a correção (AutoEQ) estiver ligada " +
            "no teste, os bipes já saem corrigidos: o teste mede o seu ouvido, não o fone.",
        points = listOf(
            "Não é exame médico" to "É um ajuste de som. Se o teste mostrar muita diferença, ou um ouvido bem pior " +
                "que o outro, ou se você tiver zumbido ou dor, procure um otorrino ou fonoaudiólogo.",
            "Segurança" to "O volume de mídia vai para 50% durante o teste e volta ao seu no fim. O primeiro bipe é " +
                "baixo, nenhum passa de um teto fixo e todos começam e terminam suavemente, sem estalo.",
            "Como fazer" to "Lugar silencioso, com o fone que vai usar (ANC ligado, se tiver). Desligue Dolby Atmos e " +
                "Adapt Sound do sistema durante o teste. Responda \"Ouvi\" só quando tiver certeza.",
        ),
        where = listOf(
            Where(Support.YES, "Modo captura", "Uma curva exata para cada ouvido"),
            sessionPartial("Uma curva para cada ouvido, em faixas (aproximação bem próxima)"),
        ),
        tip = "Refaça o teste se trocar de fone ou se algo parecer estranho: cada fone tem o seu perfil.",
    )

    val OUTPUT_PROFILES = InfoContent(
        title = "Perfis por saída",
        icon = RIcons.Headphones,
        body = "Ligado: o que você ajusta fica guardado para a saída que está tocando (alto-falante, fone com fio, cada " +
            "fone Bluetooth), um som para cada perfil por conteúdo. Ao conectar ou desconectar, o Resonare troca " +
            "sozinho para os ajustes daquela saída. Uma saída nova começa com o som que estava tocando.\n\n" +
            "\"Usar aqui\" copia o perfil daquela saída para a atual. \"Esquecer\" apaga todos os perfis da saída.",
    )

    val CONTENT = InfoContent(
        title = "Perfis por conteúdo",
        icon = RIcons.Effects,
        body = "Cada perfil é um som separado, como no Dolby. Os prontos (Música, Filme e vídeo, Jogo, Voz e podcast) " +
            "começam com um ajuste pensado para aquele tipo de conteúdo, e o que você mexer fica guardado no perfil. " +
            "O Personalizado é o seu som de sempre.\n\nPresets e \"Zerar tudo\" mudam o som do perfil atual. A correção " +
            "do fone vale em todos os perfis da saída.",
    )

    val CONTENT_AUTO = InfoContent(
        title = "Troca automática de perfil",
        icon = RIcons.Effects,
        body = "Troca o perfil pelo app que está tocando. Ex.: Spotify vira Música, YouTube e Netflix viram Filme e " +
            "vídeo, jogos viram Jogo, Pocket Casts vira Voz e podcast. Se você escolher um perfil na mão, ele fica até " +
            "tocar outro app.\n\nPara saber qual app toca cada som, ajuda ter a permissão DUMP (a mesma do modo " +
            "captura). Sem ela, o Resonare só vê o tipo de áudio que o app declara.",
    )

    val SESSION = InfoContent(
        title = "Modo sessão",
        icon = RIcons.Wave,
        body = "Usa o efeito do próprio Android nos players que anunciam a sessão de áudio. É o caminho do Spotify, que " +
            "bloqueia a captura. Abra o player, dê play e veja se ele aparece na lista.\n\nAlguns efeitos não existem " +
            "neste modo (volume uniforme, crossfeed, Brilho, grave virtual), o diálogo e o modo jogo ficam só com a parte de EQ, e o EQ vai em faixas.",
        tip = "Se um player aparecer \"sem EQ\", feche ele (deslize nos recentes) e abra de novo.",
    )

    val CAPTURE = InfoContent(
        title = "Modo captura",
        icon = RIcons.Wave,
        body = "Captura o som dos outros apps, processa no núcleo C++ do Resonare e toca de novo. Tem todos os efeitos " +
            "e a curva exata. Spotify e Chrome bloqueiam a captura e ficam de fora (o Spotify usa o modo sessão). " +
            "Em \"Apps na captura\" você escolhe quais apps passam pelo Resonare: todos, só alguns ou todos menos " +
            "alguns. Os que ficam de fora tocam normal, sem efeito e sem som duplicado.",
        tip = "Com a permissão PROJECT_MEDIA o Android para de perguntar \"Iniciar gravação?\" toda vez.",
    )

    val MUTE = InfoContent(
        title = "Silenciar o som original",
        icon = RIcons.Volume,
        body = "No modo captura, o Resonare toca o som processado, mas o original continua tocando. Esta opção " +
            "silencia o original dos apps capturados, para você não ouvir os dois (som duplicado, com eco). " +
            "Precisa da permissão DUMP e de Android 12 ou mais novo.",
    )

    val RESET_ALL = InfoContent(
        title = "Zerar tudo",
        icon = RIcons.Reset,
        body = "Volta o perfil atual ao padrão: EQ plano; graves, clarity, diálogo, modo jogo, compressor, volume uniforme, crossfeed e " +
            "alto-falante desligados; volume 0 dB e balanço no centro; limitador de fábrica. A chave geral fica como está.",
    )

    // ---- Configuração inicial ----

    val NOTIFICATIONS = InfoContent(
        title = "Notificações e áudio",
        icon = RIcons.Bell,
        kicker = "PARA QUE SERVE",
        body = "Gravar áudio: o modo captura lê o som dos outros apps para processar. Nada é gravado nem enviado para " +
            "lugar nenhum.\n\nNotificações: o modo captura roda como serviço e mostra uma notificação fixa com o botão " +
            "Parar. Sem ela, o Android pode encerrar a captura.",
    )

    val BATTERY = InfoContent(
        title = "Bateria sem restrições",
        icon = RIcons.Battery,
        kicker = "PARA QUE SERVE",
        body = "A One UI da Samsung fecha apps em segundo plano para economizar bateria. O modo sessão (Spotify) só " +
            "funciona com o Resonare vivo, e a captura pode cair.\n\nToque em Liberar e escolha Permitir. Se o celular " +
            "abrir a lista de apps, procure o Resonare e marque \"Sem restrições\".",
    )

    val SAMSUNG = InfoContent(
        title = "Efeitos da Samsung",
        icon = RIcons.Settings,
        kicker = "DICA",
        body = "Dolby Atmos, Equalizador e Adapt Sound da Samsung disputam o áudio com o Resonare e mudam o som. Em " +
            "Qualidade de som e efeitos, desligue o Dolby Atmos, deixe o Equalizador em Normal e desligue o Adapt Sound.",
    )

    val ADVANCED = InfoContent(
        title = "Permissões avançadas",
        icon = RIcons.Shield,
        kicker = "PARA QUE SERVEM",
        body = "Duas permissões o Android não deixa nenhum app pedir sozinho, nem com a sua autorização: só o \"modo de " +
            "depuração\" do sistema pode dá-las. Elas são opcionais, mas melhoram muito o modo captura.\n\n" +
            "Há dois jeitos de dar, e você só precisa fazer uma vez (as permissões continuam depois de reiniciar o " +
            "celular e de atualizar o Resonare): sem computador, pelo Shizuku, ou com computador, pelo ADB.",
    )

    val DUMP = InfoContent(
        title = "Silenciar o som original (DUMP)",
        icon = RIcons.Volume,
        kicker = "PARA QUE SERVE",
        body = "No modo captura, o Resonare toca o som processado, mas o original continua tocando: sem esta " +
            "permissão você ouve os dois (som duplicado, com eco). Com ela, o app descobre quais apps estão tocando e " +
            "silencia o original deles. Também ajuda a troca automática de perfil. Precisa de Android 12 ou mais novo.",
    )

    val PROJECT_MEDIA = InfoContent(
        title = "Captura sem perguntar (PROJECT_MEDIA)",
        icon = RIcons.Wave,
        kicker = "PARA QUE SERVE",
        body = "Sem esta, o Android pergunta \"Iniciar gravação ou transmissão?\" a cada vez que você liga a captura. " +
            "Com ela, a captura liga direto.",
    )

    val SHIZUKU = InfoContent(
        title = "Shizuku",
        icon = RIcons.Shield,
        kicker = "COMO FUNCIONA",
        body = "1. Instale o Shizuku (gratuito, na Play Store).\n" +
            "2. Abra o Shizuku e siga \"Iniciar via Depuração sem fio\": ele pede para ativar as Opções do " +
            "desenvolvedor (Configurações > Sobre o telefone > Informações do software > toque 7 vezes em Número de " +
            "compilação) e a Depuração sem fio, e para parear com um código. Precisa estar num Wi-Fi.\n" +
            "3. Volte aqui, autorize o Resonare e toque em Liberar.\n\n" +
            "Depois de reiniciar o celular o Shizuku para, mas você só precisa dele de novo se quiser liberar outra vez.",
    )

    val ADB = InfoContent(
        title = "Como preparar o computador",
        icon = RIcons.Usb,
        kicker = "PASSO A PASSO",
        body = "1. No celular: Configurações > Sobre o telefone > Informações do software > toque 7 vezes em Número " +
            "de compilação. Isso libera as Opções do desenvolvedor.\n" +
            "2. Em Opções do desenvolvedor, ative a Depuração USB.\n" +
            "3. No computador, instale o Android Platform Tools (o programa adb) e ligue o celular no USB. Aceite a " +
            "pergunta \"Permitir depuração USB?\" no celular.\n" +
            "4. Rode os comandos num terminal (Prompt de Comando ou PowerShell, na pasta do adb).\n\n" +
            "Depois de rodar, volte para o Resonare: os itens viram ✓ sozinhos. Se um continuar pendente, feche o " +
            "Resonare e abra de novo.",
    )

    /** O quadro "É seguro?": o Aurélio quer este texto completo e claro. */
    val SAFETY = InfoContent(
        title = "É seguro? Pode estragar o celular?",
        icon = RIcons.Shield,
        kicker = "PERMISSÕES AVANÇADAS",
        subtitle = "É seguro, e não danifica o aparelho.",
        body = "",
        points = listOf(
            "Não é root" to "Não desbloqueia nada, não mexe no sistema, não apaga dados, não afeta a garantia nem o " +
                "Knox da Samsung. As atualizações do Android continuam normais.",
            "Recurso oficial do Android" to "A Depuração USB/sem fio é um recurso oficial do Android para " +
                "desenvolvedores, o mesmo que o Android Studio usa.",
            "Shizuku é aberto e conhecido" to "Gratuito e de código aberto (github.com/RikkaApps/Shizuku), usado há " +
                "anos por apps conhecidos como o RootlessJamesDSP. Ele só faz o que o computador faria pelo ADB.",
            "Só dois comandos, só para o áudio" to "O Resonare roda apenas os dois comandos mostrados nesta tela, nada " +
                "além disso. As duas permissões só servem para o áudio. O Resonare não envia nada para a internet.",
            "Dá para desfazer" to "Desinstalar o Resonare remove as duas permissões. Depois de liberar, você pode parar " +
                "ou desinstalar o Shizuku e desligar a Depuração sem fio.",
        ),
    )

    val USAGE_ACCESS = InfoContent(
        title = "Acesso aos dados de uso",
        icon = RIcons.Shield,
        kicker = "OPCIONAL",
        subtitle = "É seguro: é um acesso oficial do Android.",
        body = "Deixa o Resonare saber qual app está na tela. Ajuda quando dois apps tocam ao mesmo tempo e quando não " +
            "há a permissão DUMP. A troca automática funciona sem isso.",
        points = listOf(
            "Só o nome do app" to "O Resonare só lê o nome do app que está na tela, para escolher o perfil. Não lê " +
                "mensagens, telas, senhas nem o que você digita.",
            "Nada sai do celular" to "Nada é guardado nem enviado: o Resonare não tem permissão de internet.",
            "Sem root" to "Não é root, não mexe no sistema e não afeta a garantia. É o mesmo acesso que apps de " +
                "bem-estar digital usam (Configurações > Apps > Acesso especial > Acesso aos dados de uso).",
            "Reversível" to "Desligue na mesma tela quando quiser, ou desinstale o app.",
        ),
    )

    val COMBINATIONS = InfoContent(
        title = "Combinações",
        icon = RIcons.Combinations,
        body = "Alguns efeitos fazem a mesma coisa, ou o contrário um do outro. Ligados juntos, um desfaz o trabalho do " +
            "outro ou somam demais (grave embolado, som áspero, palco exagerado). O Resonare confere o que está ligado, " +
            "na ordem em que o som passa pelos efeitos, e avisa só quando a combinação dá problema de verdade.",
        box = InfoBox(
            "Ordem em que o som passa",
            listOf(
                "EQ + saturação", "EQ dinâmico", "Graves", "Clarity e extensão", "Válvula e fita", "Diálogo e jogo",
                "Palco e espaço", "Volume uniforme", "Compressores", "Alto-falante", "Volume", "Limitador",
            ),
            chain = true,
            note = "Um efeito recebe o som já mexido pelos anteriores: por isso a saturação antes do EQ dinâmico muda o que ele mede.",
        ),
        tip = "Nada muda sozinho: o aviso só sugere. \"Ignorar\" esconde aquela combinação até você mudar um dos efeitos. " +
            "Para desligar todos os avisos: Ajustes › Avisar sobre combinações.",
    )

    val ASSISTANT = InfoContent(
        title = "Assistente",
        icon = RIcons.Assistant,
        body = "Você diz o objetivo e ele liga os efeitos certos com os prontos do app, explicando cada escolha. Ele " +
            "funciona com regras guardadas no próprio app: não usa internet nem IA na nuvem, e nada sai do seu celular.",
        box = InfoBox(
            "Como ele decide",
            listOf(
                "Olha onde o som está saindo (fone ou alto-falante) e o modo (captura ou sessão).",
                "Escolhe os prontos de cada efeito pela intensidade (Sutil, Médio ou Forte).",
                "Desliga o que atrapalharia o objetivo e confere as combinações antes de te mostrar.",
                "Aplica no perfil de conteúdo que está em uso (Música, Filme, Jogo...).",
                "Não mexe no EQ, na correção do fone nem no perfil auditivo.",
            ),
        ),
        tip = "Segure \"ouvir como estava\" para comparar. Se não gostar, \"Desfazer\" volta tudo como antes; se gostar, " +
            "salve como preset para usar de novo.",
    )
}
