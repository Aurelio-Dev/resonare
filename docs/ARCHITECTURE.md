# Arquitetura do Resonare

Este documento registra as decisões técnicas iniciais. Itens marcados com
**(provisório)** ainda podem mudar quando forem testados de verdade.

## Visão geral

```
                ┌──────────────────────────┐
                │  core/ (C++17, sem deps) │
                │  cadeia de efeitos DSP   │
                └─────────┬────────────────┘
                 API em C │ (resonare.h)
          ┌───────────────┴───────────────┐
          │                               │
   Android (JNI)                    Windows (APO)
   app Kotlin + Compose             DLL carregada pelo
   modo sessão / modo captura       motor de áudio do Windows
```

Um único núcleo garante que um perfil soe igual nas duas plataformas.
A API em C (`core/include/resonare/resonare.h`) isola as plataformas do C++
interno e mantém a ABI estável.

## Núcleo DSP (`core/`)

- C++17, CMake, nenhuma dependência externa, para compilar igual no NDK e no MSVC.
- Hoje, na ordem da cadeia:
  1. Pré-amplificação.
  2. Até 48 bandas biquad (peaking, shelves, passa-baixa/alta), fórmulas do
     Audio EQ Cookbook (RBJ).
  3. EQ dinâmico (`dynamic_eq.hpp`): até 8 bandas (sino, shelf de graves ou
     de agudos). Cada banda tem um filtro de detecção (passa-faixa de pico
     0 dB, passa-baixa ou passa-alta de 2ª ordem) e um filtro de processamento
     RBJ refeito a cada bloco de 32 amostras com o ganho do momento. O
     detector é de pico com retenção de ~2 períodos; a curva tem joelho de
     6 dB e razão 3:1 até o máximo (faixa), com ataque/soltura próprios.
     Modo "abaixo do limiar" reforça o que está baixo. Troca de tipo espera a
     banda zerar e o estado do filtro esvaziar (sem estalo).
  4. Reforço de graves (`bass.hpp`): soma uma cópia dos graves (passa-baixa
     Butterworth na frequência escolhida, 20 a 500 Hz) com ganho de até 18 dB.
     O modo dinâmico acompanha o nível dos graves e reduz o reforço quando o
     grave reforçado passaria de -6 dBFS (evita distorção, sobretudo no
     alto-falante do celular).
  5. Grave psicoacústico (`psycho_bass.hpp`): separa os graves abaixo do corte
     (Linkwitz-Riley 4ª ordem), tira o sub-grave (passa-alta em corte/4) e
     gera harmônicos com polinômios de Chebyshev T2..T5 sobre o sinal
     normalizado pelo envelope (o nível dos harmônicos acompanha o do grave,
     sem distorção dependente de volume). Os harmônicos são filtrados entre o
     corte e 6x o corte e somados aos agudos + grave original (nível
     ajustável). "Fundamental ausente": o ouvido ouve o grave que o fone não
     toca.
  6. Clarity (`clarity.hpp`): soma ao sinal uma parte filtrada dos agudos,
     com três modos (nomes do Viper entre parênteses): Natural (passa-alta de
     2ª ordem na frequência, 1,5 a 10 kHz), Brilho (OZone+: o Natural mais
     harmônicos pares de um retificador sobre os agudos, ~15 dB abaixo deles)
     e Presença (XHiFi: passa-faixa de uma oitava e meia em volta da
     frequência). Troca de modo por crossfade dos ganhos.
  7. Realce de diálogo (`dialogue.hpp`): meio/lados; o meio ganha um realce
     de presença em paralelo (passa-faixa RBJ de ganho 1 em 2,5 kHz, Q 0,8,
     até +9 dB) e os lados descem até -8 dB ("abaixar o fundo"). Detector de
     fala: energia da faixa 250 Hz-4 kHz do meio sobre a energia total
     (médias de 50 ms); razão de 0,35 a 0,7 vira confiança 0 a 1 (ataque
     30 ms, soltura 400 ms). Sem o adaptativo, age sempre. Em mono/multicanal
     cada canal é "meio".
  8. Modo jogo (`game_mode.hpp`): três faixas por LR4 em 200 Hz e 1,5 kHz
     (com passa-tudo; zerado = só fase). Graves: compressor rápido (limiar
     -24 dBFS, razão até 4:1, até -12 dB). Médios + agudos: compressão para
     cima (abaixo de -35 dBFS sobe metade da distância, até +12 dB, parando
     entre -65 e -75 dBFS). Agudos: +3 dB fixos e realce de transientes
     (envelope de pico rápido 1/40 ms sobre lento 50/300 ms, até +6 dB).
     Estéreo: lados de médios e agudos até +4,6 dB. Detectores ligados entre
     os canais; ganhos recalculados a cada 8 amostras e interpolados. Sem
     antecipação (não soma latência).
  9. Imagem estéreo (`stereo_image.hpp`): meio/lados (M/S); os lados são
     divididos em graves, médios e agudos por cruzamentos Linkwitz-Riley de
     4ª ordem (com passa-tudo de compensação, e o meio passa pelos mesmos
     passa-tudos para ficar em fase) e cada faixa tem sua largura (0 a 200%).
     Mono não muda. Um medidor de correlação estéreo (média de ~300 ms) na
     saída do motor ajuda a evitar fase invertida.
  10. EQ espacial (`spatial_eq.hpp`): até 6 bandas, cada uma com ganho (sino
     RBJ) e profundidade (-1 perto a +1 longe). A região da banda é medida por
     um passa-faixa RBJ de pico 0 dB (todas em paralelo, no sinal depois dos
     sinos). Longe: o som direto da região cai (x - 0,6·d·BP(x), -8 dB no
     máximo) e a região vai para um envio único, que passa por difusores
     (3 passa-tudos de Schroeder por lado, atrasos diferentes, para virar
     campo difuso) e por uma sala virtual montada com o código do surround
     (modelo de cabeça; pequena 1,2 m, média 2,5 m, grande 4,5 m) num
     `ConvolverStage` próprio, que só roda enquanto há envio ou cauda. Perto:
     os lados (S) da região caem até -16 dB. Profundidade em rampa por
     amostra; frequência, Q e ganho em escala log, recalculados por bloco.
  11. Convolver (`convolver.hpp`): resposta ao impulso (.irs do Viper ou
     .wav; mono, estéreo ou true stereo de 4 canais na ordem E->E, E->D,
     D->E, D->D) com convolução particionada **sem latência**: as primeiras
     64 amostras da IR são um FIR direto e o resto vai em segmentos FFT
     uniformes (overlap-save) de blocos 64, 1024 e 8192, cada um começando
     na posição igual ao próprio bloco (o atraso da FFT fica "escondido"). As
     partições antigas dos blocos grandes são somadas aos poucos a cada 64
     amostras, sem picos de CPU. A IR é preparada no thread de controle
     (reamostragem por sinc janelado, corte do silêncio final, normalização
     pela energia, FFT das partições; até 10 s) e entregue por ponteiro
     atômico; o áudio troca de IR com crossfade de 80 ms e a IR nova começa
     com a entrada subindo em rampa (sem degrau = sem estalo). A IR velha
     volta por uma fila atômica e é apagada no thread de controle: o áudio
     nunca aloca nem libera. Mistura, ganho e cross-channel com rampa. FFT
     real própria (`fft.hpp`, radix-2).
  12. Surround virtual para fone (`surround.hpp`): virtualização binaural de
     duas caixas de som. No thread de controle monta-se uma BRIR de 4 canais
     (true stereo) que toca num segundo `ConvolverStage`, sem latência e com
     crossfade ao trocar. A BRIR soma o som direto das caixas (a ±ângulo, à
     distância escolhida), as reflexões de uma sala retangular (fontes-imagem
     até a 3ª ordem, absorção de Sabine e agudos abafados a cada reflexão) e
     uma cauda difusa de ruído com decaimento exponencial (coerente nos
     graves). A cabeça vem de um modelo esférico (Brown-Duda: ITD + sombra
     da cabeça; modo "Simples", sem arquivo) ou de uma HRTF medida em SOFA
     (AES69), lida pela libmysofa (`core/sofa`, BSD) com a direção mais
     próxima numa só distância. Uma correção de timbre de fase mínima
     (cepstro, 1/3 de oitava) deixa o resultado plano em média e um ganho de
     compensação mantém o volume do som mono. A HRTF genérica embutida é a
     MIT KEMAR (Gardner e Martin, MIT Media Lab).
  13. Crossfeed para fone (`crossfeed.hpp`), estilo Bauer/bs2b: cada canal
     recebe uma cópia passa-baixa (1ª ordem, 300 a 1000 Hz) do canal oposto,
     e o canal direto ganha um realce de agudos; o resultado é normalizado
     para um som mono sair com o mesmo volume nos graves. Só em estéreo.
  14. Volume uniforme / nivelador (`leveler.hpp`): mede o volume em LUFS
     como a ITU-R BS.1770 (ponderação K com os coeficientes exatos da norma
     em qualquer taxa, blocos de 100 ms, soma dos canais, -0,691 dB): janela
     momentânea (400 ms, modo "Constante") ou curta (3 s, modo "Entre
     músicas"; nesse modo a momentânea manda quando passa a curta em mais de
     3 LU, para reagir a um salto). Leva o ganho devagar (dB/s) até o alvo.
     Sobe no máximo o ganho máximo escolhido, desce no máximo 12 dB, desce 4x
     mais rápido do que sobe (12x se a saída passaria o alvo em mais de
     10 LU: "susto") e congela o ganho no silêncio (abaixo de -70 LUFS ou
     30 dB abaixo do alvo), para não puxar chiado. `LoudnessMeter` é
     público (testes calibram com o seno de 997 Hz da norma: -3,01 LUFS).
  15. Compressor multibanda de 3 bandas (`compressor.hpp`): cruzamentos
     Linkwitz-Riley de 4ª ordem (graves | médios em 60 a 800 Hz, médios |
     agudos em 1 a 8 kHz) com passa-tudo na banda dos graves, para a soma
     voltar plana. Cada banda tem limiar, razão (joelho suave de 6 dB) e ganho
     de compensação; detector de pico ligado entre os canais, ataque e
     soltura comuns.
  16. Otimização de alto-falante (`speaker.hpp`): passa-alta Butterworth de
     4ª ordem no corte (80 a 300 Hz); grave virtual com os harmônicos de um
     retificador sobre a faixa cortada (f/3 a f), filtrados entre f e 4f; e
     proteção: cruzamento Linkwitz-Riley de 4ª ordem em 2,5x o corte, e a
     faixa de baixo é abaixada quando passaria de -9 dBFS.
  17. Volume de saída (-30 a +12 dB) e balanço (o lado oposto abaixa).
  18. Mistura liga/desliga do motor (volume e balanço também ficam de fora
     com a chave geral desligada).
  19. Limitador final com antecipação de 1,5 ms (`limiter.hpp`): mínimo
     deslizante do ganho necessário + média móvel da mesma largura + soltura
     exponencial. Com os parâmetros parados, nenhuma amostra passa do teto.
     "Ganho" (drive) empurra o sinal contra o teto: é o maximizador. A
     antecipação é uma **latência fixa de 1,5 ms** que existe sempre (mesmo
     com o limitador desligado), para ligar/desligar não pular no tempo.
- Pacote Viper (núcleo 0.14.0), quatro estágios a mais na mesma cadeia. A
  ordem completa fica: ... clarity → **extensão de espectro → válvula** →
  realce de diálogo ... surround → **reverberação** → crossfeed → nivelador →
  **compressor FET** → compressor multibanda → alto-falante ...
  - Extensão de espectro (`spectrum_extension.hpp`): gera harmônicos (Chebyshev
    T2..T4 sobre o sinal normalizado pelo envelope) da oitava logo abaixo do
    início, passa-alta no início e passa-baixa de suavização. No automático,
    uma FFT de 2048 pontos (Blackman-Harris, média de ~1 s) acha o corte da
    música (faixa "morta" 50 dB abaixo da referência de 4 a 6 kHz,
    arredondado em 250 Hz, 4 decisões iguais seguidas) e o início vira
    corte/2; sem corte, usa a frequência manual (7,6 kHz = a do Viper).
  - Simulador de válvula (`tube.hpp`): sobreamostragem 2x (Butterworth de 6ª
    ordem na subida e na descida) + ADAA de 1ª ordem para não criar alias;
    curva tanh (Macio/Quente) ou cúbica de joelho duro (Rasgado) com viés
    (harmônicos pares), volume automático referido a um seno de -12 dBFS, tom
    (prateleira de agudos depois da válvula), bloqueio de DC e mistura.
    `resonare_tube_harmonics` calcula o nível da 2ª à 5ª harmônica para a
    tela, com a mesma curva.
  - Reverberação (`reverb.hpp`): Freeverb (8 pentes com amortecimento + 4
    passa-tudos por lado, espalhamento estéreo de 23 amostras), pré-atraso
    até 100 ms e cortes de grave e agudo só na reverb. Mesmas escalas da
    Freeverb (sala ×0,28 + 0,7, amortecimento ×0,4, quantidade ×3), por isso
    a reverb do Viper importa quase igual. Os buffers só zeram ao ligar.
  - Compressor FET (`fet_compressor.hpp`): detector ligado entre os canais
    (Pico, Equilibrado ou Média), joelho suave, "Tudo" (20:1, joelho ≥ 8 dB e
    um pouco de saturação), ataque automático pelo fator de crista, liberação
    automática pela redução, joelho automático (18/razão, 2 a 12 dB), ganho
    automático (metade da redução parada com pico em 0 dBFS), "evitar
    estouro" (saturação suave acima de 0,9) e mistura paralela.
  - Os quatro só existem no modo captura.
- Saturação harmônica (núcleo 0.15.0): a ordem fica ... EQ → **saturação na
  curva** → EQ dinâmico ... válvula → **gravador de fita** → realce de diálogo ...
  - Saturação na curva (`eq_saturation.hpp`): cada banda do EQ paramétrico pode
    saturar só a faixa dela. Sobreamostragem 2x ou 4x (Butterworth de 6ª ordem);
    um filtro isola a faixa (sino → passa-faixa com o mesmo Q, prateleira grave/
    passa-baixa → passa-baixa, prateleira aguda/passa-alta → passa-alta), que
    passa por uma tanh com viés (Válvula: viés alto, pares; Fita: quase
    simétrica, ímpares e compressão suave) com ADAA. Soma-se só a diferença
    (saturado − faixa), então o resto do som não muda. "Dose geral" multiplica
    todas as bandas (0 a 150%), volume compensado referido a -20 dBFS na faixa.
    Só no paramétrico; as bandas vão para o núcleo à parte dos filtros
    (`resonare_set_eq_saturation`), e os filtros do EQ não mudam.
  - Gravador de fita (`tape.hpp`): pré-ênfase +6 dB em 3 kHz → tanh em 2x com
    ADAA → de-ênfase; inchaço do grave (40/55/90 Hz conforme 19/38/76 cm/s,
    com um vale pequeno acima), passa-baixa de 2ª ordem (11/16/20 kHz),
    mistura, chiado (ruído só com música tocando) e oscilação (wow e flutter
    por atraso modulado; em 0 não há atraso). `resonare_tape_meter` dá a
    compressão e os harmônicos para a tela.
  - Válvula, caráter "Duplo": dois estágios em série (Calor no 1º, Densidade
    no 2º, cada um com ADAA) e "Ar" (prateleira em 10 kHz na taxa
    sobreamostrada).
  - Os três só existem no modo captura.
- Planejado (provisório): o grave psicoacústico completo (para fone) fica para a
  v2; o do alto-falante é uma versão leve.
- Medidores (qualquer thread, atômicos): redução do limitador, ganho do
  nivelador e volume medido (LUFS), redução de cada banda do compressor e da
  proteção do alto-falante, ganho de cada banda do EQ dinâmico, correlação
  estéreo, atividade do realce de diálogo e ganhos do modo jogo; pico de
  entrada da válvula, corte e início da extensão de espectro, redução, entrada
  e saída do compressor FET.

### Troca de parâmetros (sem alocação, sem lock, sem estalos)

- Todos os parâmetros ficam numa struct (`EngineParams`). Os efeitos da v1
  entram como novos campos dela.
- Os `set*()` do motor podem ser chamados de um thread de controle (interface,
  JNI, APO) enquanto `process()` roda. Eles copiam a struct para um **buffer
  triplo sem lock** (`triple_buffer.hpp`); o thread de áudio pega a versão mais
  nova no início de cada bloco. Nenhum dos lados espera pelo outro nem aloca.
  Entre si, os `set*()` usam um mutex que o thread de áudio nunca toca.
- Cada mudança é aplicada com uma transição de `smoothingMs` (padrão 20 ms):
  - ganho, frequência e Q de uma banda andam até o valor novo (ganho em dB,
    frequência e Q em escala logarítmica). Os coeficientes são recalculados a
    cada 32 amostras e interpolados amostra a amostra entre esses pontos, então
    cada passo é um filtro válido e não há "degraus";
  - pré-amplificação e liga/desliga são rampas por amostra (desligar faz um
    fade para o som original);
  - o ganho dos graves usa uma curva em S (sem "canto" no começo e no fim da
    rampa, que já se ouviria num reforço grande); a frequência dos graves anda
    em escala log com coeficientes interpolados, como as bandas;
  - ganho, teto e liga/desliga do limitador são rampas por amostra;
  - no compressor, limiar, razão, ganho e liga/desliga são rampas por amostra
    e os cruzamentos andam em escala log com coeficientes interpolados; no
    crossfeed, corte e separação andam com coeficientes interpolados; o
    nivelador já anda poucos dB por segundo por natureza;
  - mudar a estrutura (tipo de filtro ou número de bandas) faz um crossfade
    entre a cadeia antiga e a nova, que rodam juntas só durante a transição.
- Antes do primeiro bloco, os parâmetros entram direto (não há som para estalar).
- Os testes do núcleo medem o estalo com um passa-alta de 8ª ordem em 10 kHz
  sobre um seno de 500 Hz: a troca suave fica centenas de vezes abaixo da
  instantânea. Também verificam que `process()`/`set*()` não alocam e rodam um
  teste com dois threads. O CI roda tudo também com ASan/UBSan e TSan.

## Android (`android/`)

Requisito: funcionar **sem root**. Isso limita como o app pode alcançar o áudio
de outros apps. Há dois caminhos, e o app deve oferecer os dois:

### Modo sessão (padrão)

- Players como Spotify, YouTube Music e Poweramp anunciam a sessão de áudio
  com `ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION`. O `AudioSessionReceiver`
  recebe esse anúncio.
- O app anexa o efeito nativo `DynamicsProcessing` (Android 9+) à sessão
  (`SessionEffectController`).
- Vantagem: zero latência extra e nenhuma permissão especial.
- Limite: só usa o que o `DynamicsProcessing` oferece (EQ multibanda,
  compressor multibanda, limitador). O núcleo C++ **não** roda nesse modo.
  Mapeamento: pré-amp + ganho do maximizador + volume vão no ganho de
  entrada, um por canal (é assim que o balanço funciona); o EQ no
  pré-EQ (que só tem faixas de ganho fixo, sem filtros paramétricos: a curva do
  EQ gráfico ou paramétrico é calculada com os mesmos filtros do núcleo e vai
  em 31 faixas de 1/3 de oitava, ou 16/10 se o aparelho recusar; o clarity, o
  corte do alto-falante e a parte fixa do realce de diálogo e do modo jogo
  entram somados nessa curva); o compressor multibanda no MBC (3 bandas, mesmos cruzamentos e
  parâmetros; o Galaxy S25 recusa qualquer banda do MBC, então lá o compressor
  só existe no modo captura e o app avisa no cartão); o reforço de graves no pós-EQ (2 bandas, sem modo dinâmico); teto e
  soltura no limitador do Android (razão 10:1, ataque 1 ms, sem antecipação:
  um pico muito rápido ainda pode passar um pouco do teto). Convolver, crossfeed,
  nivelador, os harmônicos do clarity "Brilho", o grave virtual e a proteção
  do alto-falante não existem nesse modo (o efeito do Android não mistura
  canais, não tem controle de ganho lento e não gera harmônicos).
  E só funciona nos players que anunciam a sessão.
- A sessão global 0 está obsoleta e não é confiável em aparelhos recentes,
  por isso não é usada.

### Modo captura (completo) (protótipo)

- Usa `AudioPlaybackCapture` (Android 10+): o app captura o áudio dos outros
  apps, processa com o núcleo C++ e toca de novo por um `AudioTrack`. É a
  mesma ideia do RootlessJamesDSP.
- Precisa do consentimento de `MediaProjection` (ou de uma permissão dada
  uma vez via ADB/Shizuku para não pedir de novo) e de um serviço em
  primeiro plano (`CaptureService`).
- Fluxo do áudio (`CaptureLoop`): `AudioRecord` (float 32 bits, ou PCM 16 bits
  se o aparelho não aceitar) lê blocos de 20 ms num `ByteBuffer` direto; o C++
  (`capture_processor.cpp`) processa no próprio buffer; o `AudioTrack` (baixa
  latência, `ALLOW_CAPTURE_BY_NONE`) toca. O próprio app fica fora da captura
  (`excludeUid`), para não virar microfonia.
- Baixa latência (modo jogo ligado com "Baixa latência"): blocos de 5 ms,
  buffer de saída começando em 15 ms (`setBufferSizeInFrames`) e crescendo
  um bloco a cada underrun até parar de falhar; a escrita não bloqueia e o
  excesso é descartado (o atraso não acumula). Ao entrar, o que estava
  esperando na captura é jogado fora. A troca é feita no próprio laço, sem
  reiniciar a captura.
- Thread de áudio sem alocação e sem lock: os ajustes da tela vão direto para
  o núcleo (`Engine::setParams`), que os aplica com transição suave (veja
  "Troca de parâmetros" acima). Mexer nos sliders não deve estalar.
- O som original continua tocando. Para não ouvir os dois, o
  `OriginalAudioMuter` descobre as sessões dos apps (`dumpsys audio`, precisa da
  permissão DUMP via ADB e Android 12+) e anexa nelas um `DynamicsProcessing`
  com ganho -200 dB e prioridade máxima. A captura pega o áudio antes desse
  efeito. Apps que bloqueiam captura não são silenciados (ficariam mudos).
- Sem computador: a configuração inicial também libera DUMP e PROJECT_MEDIA
  pelo **Shizuku** (app de código aberto que roda um serviço com as permissões
  do ADB, iniciado pela Depuração sem fio do Android 11+). O Resonare roda pelo
  Shizuku só `pm grant ... DUMP` e `appops set ... PROJECT_MEDIA allow`.
- Limites conhecidos: apps que proíbem captura (ex.: Spotify e Chrome,
  segundo o RootlessJamesDSP) ficam de fora, e há latência extra. Por isso o
  modo sessão continua necessário: ele cobre o Spotify.
- Como testar num aparelho: [TESTE-ANDROID.md](TESTE-ANDROID.md).

### Ideias para testar no futuro

- Spotify no modo captura: existe um patch (ReVanced, "Remove screen capture
  restriction") que tira o bloqueio de captura do app, como documenta o
  RootlessJamesDSP. Decisão do projeto: **não aplicar por enquanto**. Mexe no
  app de terceiros e viola os termos do Spotify. Por ora o Spotify usa só o
  modo sessão.

### Stack

- Kotlin, Jetpack Compose (Material 3), minSdk 29, targetSdk/compileSdk 36.
- Núcleo compilado com CMake pelo Gradle (`app/src/main/cpp`).
- Versões das ferramentas em `android/gradle/libs.versions.toml` (provisório:
  atualizar quando o projeto for aberto no Android Studio).

## Windows (`windows/`)

### Processamento: APO (provisório)

- Um APO (Audio Processing Object) é uma DLL COM carregada pelo motor de
  áudio do Windows (`audiodg.exe`). Ele processa todo o som de um dispositivo
  sem precisar de um driver de kernel. É o caminho do Equalizer APO.
- A instalação exige administrador: registrar a DLL e associá-la como efeito
  (SFX/MFX) aos dispositivos de saída no registro.
- Riscos: atualizações do Windows e alguns drivers de fabricante podem
  desligar APOs de terceiros, e o Windows 11 está migrando para a nova API
  de APOs. Vai ser preciso testar em máquinas reais.
- Alternativa, se o APO não der certo: um dispositivo de áudio virtual
  (driver) + captura e reprodução no dispositivo real. Dá mais controle, mas
  exige assinatura de driver pela Microsoft.
- Hoje a pasta `windows/apo` só tem a DLL ligando o núcleo. A classe COM
  (`CBaseAudioProcessingObject`) e o registro entram numa próxima etapa.

### App de controle

Em aberto (provisório): Compose Multiplatform reaproveitaria as telas do
Android; WinUI 3 em C# é o mais nativo. A comunicação com o
APO pode ser por arquivo de configuração observado pelo APO (como o
Equalizer APO faz) ou por memória compartilhada.

## Perfis

Android (app 0.11): os ajustes ficam guardados por **saída** e por **perfil
por conteúdo** (Música, Filme e vídeo, Jogo, Voz e podcast, Personalizado).
Cada saída tem um som para cada perfil; a correção do fone e o perfil
auditivo (app 0.19) são da saída e valem em todos os perfis dela. O perfil
auditivo guarda os limiares medidos no teste com bipes e vira um EQ por
ouvido: filtros com `channelMask` no núcleo (bit 0 = esquerda, bit 1 =
direita) e, no modo sessão, um pré-EQ por canal do DynamicsProcessing. Ordem
dos filtros: correção do fone, perfil auditivo, EQ do usuário. Um perfil ainda não usado começa com o ajuste pronto
(`ContentProfiles.template`). A troca automática (opcional) lê os players
ativos (`dumpsys audio`, com DUMP; sem DUMP, só o tipo de áudio) e, se o
usuário der o acesso de uso, o app da tela; a ordem de decisão é regra do
usuário > lista de apps conhecidos > categoria do app > tipo de áudio
(`ContentDetection`).

Planejado (provisório): um formato JSON único para perfis, lido pelas duas
plataformas, com suporte a importar perfis do AutoEQ e do Equalizer APO.

## Integração contínua

`.github/workflows/ci.yml` compila e testa o núcleo em Linux e Windows, gera
o APK debug do Android e compila a DLL do Windows em cada pull request.
