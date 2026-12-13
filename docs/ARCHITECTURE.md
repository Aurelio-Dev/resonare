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
- Hoje: pré-amplificação + até 32 bandas biquad (peaking, shelves, passa-baixa/alta),
  fórmulas do Audio EQ Cookbook (RBJ).
- Planejado, na ordem da cadeia (provisório):
  1. Pré-amplificação
  2. EQ paramétrico / gráfico (e importação de perfis AutoEQ)
  3. Reforço de graves (shelf dinâmico + harmônicos)
  4. Compressor / expansor multibanda
  5. Alargamento estéreo e surround virtual (crossfeed, HRTF)
  6. Convolução (impulsos `.wav`, como no Viper)
  7. Limitador final (proteção contra clipping)
- A ser resolvido: `setBands` aloca memória. Antes de rodar no thread de
  áudio, a troca de parâmetros precisa ser sem alocação e sem lock
  (ex.: buffer duplo com troca atômica).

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
- Thread de áudio sem alocação e sem lock bloqueante: os ajustes chegam numa
  "caixa de correio" que o thread de áudio só tenta ler (`try_lock`) no início
  de cada bloco. Isso ainda não suaviza a troca de coeficientes (pode haver um
  clique leve ao mexer); fica para a etapa de troca de parâmetros no núcleo.
- O som original continua tocando. Para não ouvir os dois, o
  `OriginalAudioMuter` descobre as sessões dos apps (`dumpsys audio`, precisa da
  permissão DUMP via ADB e Android 12+) e anexa nelas um `DynamicsProcessing`
  com ganho -200 dB e prioridade máxima. A captura pega o áudio antes desse
  efeito. Apps que bloqueiam captura não são silenciados (ficariam mudos).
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
