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
  2. Até 32 bandas biquad (peaking, shelves, passa-baixa/alta), fórmulas do
     Audio EQ Cookbook (RBJ).
  3. Reforço de graves (`bass.hpp`): soma uma cópia dos graves (passa-baixa
     Butterworth na frequência escolhida, 20 a 500 Hz) com ganho de até 18 dB.
     O modo dinâmico acompanha o nível dos graves e reduz o reforço quando o
     grave reforçado passaria de -6 dBFS (evita distorção, sobretudo no
     alto-falante do celular).
  4. Crossfeed para fone (`crossfeed.hpp`), estilo Bauer/bs2b: cada canal
     recebe uma cópia passa-baixa (1ª ordem, 300 a 1000 Hz) do canal oposto,
     e o canal direto ganha um realce de agudos; o resultado é normalizado
     para um som mono sair com o mesmo volume nos graves. Só em estéreo.
  5. Nivelador de volume (`leveler.hpp`): mede o volume com uma ponderação
     parecida com a K do LUFS (passa-alta em 100 Hz + shelf de +4 dB em
     1,5 kHz, média de ~400 ms) e leva o ganho devagar (dB/s) até o alvo.
     Sobe no máximo o ganho máximo escolhido, desce no máximo 12 dB, desce 4x
     mais rápido do que sobe e congela o ganho no silêncio (30 dB abaixo do
     alvo), para não puxar chiado.
  6. Compressor multibanda de 3 bandas (`compressor.hpp`): cruzamentos
     Linkwitz-Riley de 4ª ordem (graves | médios em 60 a 800 Hz, médios |
     agudos em 1 a 8 kHz) com passa-tudo na banda dos graves, para a soma
     voltar plana. Cada banda tem limiar, razão (joelho suave de 6 dB) e ganho
     de compensação; detector de pico ligado entre os canais, ataque e
     soltura comuns.
  7. Mistura liga/desliga do motor.
  8. Limitador final com antecipação de 1,5 ms (`limiter.hpp`): mínimo
     deslizante do ganho necessário + média móvel da mesma largura + soltura
     exponencial. Com os parâmetros parados, nenhuma amostra passa do teto.
     "Ganho" (drive) empurra o sinal contra o teto: é o maximizador. A
     antecipação é uma **latência fixa de 1,5 ms** que existe sempre (mesmo
     com o limitador desligado), para ligar/desligar não pular no tempo.
- Planejado (provisório): convolução (impulsos `.wav`, como no Viper),
  surround virtual. Graves psicoacústicos (harmônicos) ficam para a v2.
- Medidores (qualquer thread, atômicos): redução do limitador, ganho do
  nivelador e redução de cada banda do compressor.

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
  Mapeamento: pré-amp + ganho do maximizador vão no ganho de entrada; o EQ no
  pré-EQ (que só tem faixas de ganho fixo, sem filtros paramétricos: a curva do
  EQ gráfico ou paramétrico é calculada com os mesmos filtros do núcleo e vai
  em 31 faixas de 1/3 de oitava, ou 16/10 se o aparelho recusar); o compressor multibanda no MBC (3 bandas, mesmos cruzamentos e
  parâmetros; o Galaxy S25 recusa qualquer banda do MBC, então lá o compressor
  só existe no modo captura e o app avisa no cartão); o reforço de graves no pós-EQ (2 bandas, sem modo dinâmico); teto e
  soltura no limitador do Android (razão 10:1, ataque 1 ms, sem antecipação:
  um pico muito rápido ainda pode passar um pouco do teto). Crossfeed e
  nivelador não existem nesse modo (o efeito do Android não mistura canais
  nem tem controle de ganho lento).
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

Planejado (provisório): um formato JSON único para perfis, lido pelas duas
plataformas, com suporte a importar perfis do AutoEQ e do Equalizer APO.

## Integração contínua

`.github/workflows/ci.yml` compila e testa o núcleo em Linux e Windows, gera
o APK debug do Android e compila a DLL do Windows em cada pull request.
