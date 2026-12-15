# Como testar o protótipo no Android

O protótipo tem dois modos, os dois sem root:

- **Modo sessão:** usa o efeito do próprio Android (`DynamicsProcessing`) nos
  players que anunciam a sessão de áudio. É o caminho do Spotify.
- **Modo captura:** captura o som dos outros apps, processa no núcleo C++ e toca
  de novo. Spotify e Chrome bloqueiam captura e ficam de fora.

Precisa de Android 10 ou mais novo. Silenciar o som original no modo captura
precisa de Android 12+.

## 0. Preparar o Galaxy S25 Ultra (One UI)

O aparelho de teste é um Samsung Galaxy S25 Ultra (Android 15/16 com One UI).
Antes de testar:

- **Desligue os efeitos da Samsung**, para o resultado ser só do Resonare:
  Configurações > Sons e vibração > Qualidade de som e efeitos > desligue
  **Dolby Atmos**, o **Equalizador** (deixe em Normal) e o **Adapt Sound**.
  Eles também usam efeitos de áudio e podem disputar a sessão com o Resonare.
- **Bateria sem restrição** para o Resonare: Configurações > Aplicativos >
  Resonare > Bateria > **Sem restrições**. A One UI fecha apps em segundo plano
  com força, e o modo sessão só funciona enquanto o app está vivo.
- **Teste primeiro nos alto-falantes**, depois em fone com fio/USB-C e por
  último no Bluetooth (Galaxy Buds etc.). O Bluetooth soma bastante latência
  por conta própria, então ele confunde a medição do atraso do modo captura.
- **Opções do desenvolvedor na Samsung:** Configurações > Sobre o telefone >
  Informações do software > toque 7 vezes em **Número de compilação**.
- **Android 15+:** durante a captura o sistema esconde as notificações (proteção
  de compartilhamento de tela). Se incomodar, em Opções do desenvolvedor ative
  **Desativar proteção de compartilhamento de tela** (o nome pode variar).

## 1. Instalar o APK

1. Abra o pull request no GitHub, aba **Checks**, job **Android (APK debug)**.
2. Em **Artifacts** (no resumo da execução), baixe `resonare-debug-apk` e
   descompacte. Dentro está o `app-debug.apk`.
3. Instale no celular: copie o arquivo e abra (permitindo "instalar apps
   desconhecidos"), ou com o celular ligado no PC:

   ```sh
   adb install -r app-debug.apk
   ```

   Desde o PR #3 os APKs do CI são assinados com a mesma chave de debug
   (`android/app/debug.keystore`), então cada versão nova instala **por cima**
   e mantém as permissões dadas via ADB. Se aparecer
   `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, é porque o app instalado veio de um APK
   antigo (chave diferente): desinstale uma vez
   (`adb uninstall dev.aurelio.resonare`), instale e refaça o passo 2.

## 2. Dar a permissão DUMP (uma vez, opcional mas recomendado)

> Desde a versão 0.4 do app, a tela **Configuração inicial** (abre sozinha na
> primeira vez e depois pelo botão **Permissões** da tela principal) pede
> notificações, áudio e bateria sem restrições, mostra o que já está ok e tem
> os comandos abaixo prontos com botão de copiar. Também dá para liberar as
> duas permissões **sem computador**, pelo app Shizuku (Depuração sem fio): o
> Resonare roda exatamente os dois comandos abaixo por ele.

Sem ela, o modo captura funciona, mas você ouve o som original **e** o
processado ao mesmo tempo (fica um som "duplicado"/com eco). Com ela, o app
descobre quais apps estão tocando e silencia o som original deles.

1. No celular, ative as Opções do desenvolvedor (veja o passo 0) e, dentro
   delas, a **Depuração USB**.
2. No PC, com o [Android platform-tools](https://developer.android.com/tools/releases/platform-tools)
   instalado e o celular conectado:

   ```sh
   adb shell pm grant dev.aurelio.resonare android.permission.DUMP
   ```

   Opcional, para o Android não pedir a autorização de captura toda vez:

   ```sh
   adb shell appops set dev.aurelio.resonare PROJECT_MEDIA allow
   ```

## 3. Testar o modo sessão com o Spotify

1. Abra o Resonare. Deixe **Modo sessão > Ligado** ativado.
2. Abra o Spotify e toque uma música. Volte para o Resonare.
3. Veja o cartão **Modo sessão**:
   - Se aparecer `com.spotify.music (sessão N): EQ aplicado`, o Spotify anuncia
     a sessão. Mexa no **60 Hz** até +12 dB: o grave tem que mudar na hora.
   - Se não aparecer nada, o Spotify não anunciou a sessão nesse aparelho.
     Nesse caso, no Spotify vá em Configurações > Reprodução e procure a opção
     **Equalizador** (abrir uma vez costuma fazer ele anunciar), toque de novo e
     confira.
4. Anote o resultado (aparece ou não, o EQ muda o som ou não) e o modelo do
   celular e versão do Android.

## 4. Testar o modo captura

Use um app que permite captura, por exemplo YouTube, YouTube Music, um podcast
ou um jogo. (Spotify e Chrome não funcionam nesse modo, é esperado.)

1. Toque algo no app.
2. No Resonare, toque em **Iniciar captura**. Aceite a permissão de áudio e,
   na tela de captura do Android, escolha **compartilhar a tela inteira**
   (no Android 14+ a opção "um app" não captura o áudio de todos os apps).
3. Confira:
   - O status mostra `Ligado · 48000 Hz · float 32 bits · bloco de 20 ms`
     (os números podem variar).
   - A barra **Sinal capturado** se mexe com a música. Se ficar parada, o app
     não está deixando capturar.
   - Com a permissão DUMP, a lista **Silenciando o som original de** mostra o
     app que está tocando.
4. Mexa nos controles: **60 Hz** em +12 dB deve reforçar o grave; **Efeito
   ligado** desligado deve voltar ao som normal. Sem estalos ao mexer.
5. Toque em **Parar captura** (ou "Parar" na notificação): o som original deve
   voltar normal.

### 4.1 Teste de suavidade (troca de parâmetros sem estalos)

Desde a versão 0.2.0 do núcleo, cada ajuste no modo captura entra com uma
transição de 20 ms. Para conferir, use uma música calma ou um tom puro (por
exemplo, um vídeo de "tom de 100 Hz" ou "1 kHz" no YouTube), de preferência
com fone com fio ou nos alto-falantes (o Bluetooth pode mascarar estalos):

1. Arraste o **60 Hz** rápido de -12 até +12 dB várias vezes. O grave deve
   subir e descer de forma contínua, sem "tic", "zíper" ou chiado.
2. Faça o mesmo com **3,6 kHz** e **14 kHz**, que é onde estalo aparece mais.
3. Mexa no **Pré-amp** de uma ponta à outra: o volume muda sem estalo.
4. Ligue e desligue **Efeito ligado** várias vezes seguidas: deve ser um fade
   rápido, não um corte seco.
5. Toque em **Zerar** com várias bandas em ±12 dB: tudo volta junto, sem pop.
6. Compare com o **modo sessão** no Spotify (o efeito do Android, que não foi
   alterado): se lá estalar e aqui não, é o esperado.

O resultado esperado é: resposta que parece imediata, mas sem nenhum ruído ao
mexer. Se ouvir estalo, diga em qual controle e se foi no fone, no alto-falante
ou no Bluetooth.

### 4.2 Reforço de graves e limitador (núcleo 0.3.0)

Os dois cartões novos, **Reforço de graves** e **Limitador**, valem nos dois
modos. No modo captura é o núcleo C++; no modo sessão (Spotify) é o efeito do
Android, que é mais simples (sem graves dinâmicos e com limitador sem
antecipação). O limitador já vem **ligado** com teto de -1 dB.

Roteiro no S25 Ultra (uns 10 minutos). Faça cada passo nos **alto-falantes** e
depois no **fone** (com fio/USB-C ou Bluetooth), porque os ajustes certos são
diferentes:

1. **Graves no fone.** Modo captura com uma música com grave (YouTube Music,
   por exemplo). Ligue o Reforço de graves, toque em **Fone** (60 Hz), ganho
   em +6 dB. O subgrave deve crescer sem embolar a voz. Arraste o **Até** de
   30 a 250 Hz: quanto mais alto, mais o "soco" e o médio-grave sobem.
2. **Graves no alto-falante.** Tire o fone, toque em **Alto-falante**
   (160 Hz), ganho em +9 dB, **Dinâmico** ligado. O som deve ficar mais
   encorpado sem o alto-falante "chiar"/vibrar feio nos graves fortes. Desligue
   o **Dinâmico** com o ganho alto e compare: sem ele a distorção deve aparecer
   antes.
3. **Maximizador.** Volume do celular em ~50%. No Limitador, suba o **Ganho**
   até +6 dB: o som fica mais alto e a barra **Redução agora** se mexe nos
   picos. Não pode haver estalo nem distorção "rasgada"; com ganho muito alto
   (+12 dB) é normal ficar "achatado" (sem dinâmica), mas sem estourar.
4. **Teto.** Com o ganho em +6 dB, desça o **Teto** de 0 até -12 dB: o volume
   cai junto, sem estalo.
5. **Soltura.** Com ganho alto, compare 10 ms (mais alto, pode "bombear") com
   300 ms (mais natural).
6. **Proteção.** Desligue o limitador, coloque Pré-amp e as bandas em +6 dB e
   graves em +12 dB: deve distorcer (clipping). Religue o limitador: a
   distorção forte some (fica só o volume limitado).
7. **Suavidade.** Arraste rápido os sliders novos e ligue/desligue os dois
   cartões várias vezes: nada de "tic" ou pop.
8. **Spotify (modo sessão).** Repita os passos 1, 3 e 4 no Spotify. Os graves e
   o ganho devem funcionar; ali o Android pode estalar um pouco ao mexer, isso
   é do efeito do sistema.

### 4.3 Compressor multibanda, nivelador e crossfeed (núcleo 0.4.0)

Três cartões novos, todos começam **desligados** (e o **Zerar tudo** volta
os três para desligado):

- **Compressor multibanda**: no modo captura roda no núcleo. No modo sessão
  (Spotify) usaria o compressor multibanda do próprio Android, mas o Galaxy
  S25 recusa esse ajuste: o cartão avisa e o resto do efeito (EQ, graves,
  limitador) continua funcionando.
- **Nivelador de volume** e **Crossfeed (fone)**: só no modo captura (o efeito
  do Android não tem como fazer igual).

Roteiro no S25 Ultra (uns 15 minutos):

1. **Compressor no alto-falante.** Modo captura, música com bastante variação
   (YouTube Music, por exemplo). Ligue o Compressor e toque em
   **Alto-falante**. O som deve ficar mais "cheio" e mais alto nos médios, sem
   o grave estourar o alto-falante. As três barras de redução devem se mexer.
2. **Presets.** Troque entre **Suave**, **Médio** e **Alto-falante** com a
   música tocando: muda sem estalo. Desligue e religue o cartão várias vezes:
   sem pop.
3. **Ajustes por banda.** Toque em **Ajustes por banda**. Em **Médios**,
   desça o **Limiar** até -40 dB e suba a **Razão** para 8:1: a voz fica bem
   "achatada" e a barra dos médios mostra bastante redução. Arraste **Graves
   até** e **Agudos de** de ponta a ponta: o som muda de forma contínua, sem
   estalo.
4. **Nivelador.** Desligue o compressor. Ligue o **Nivelador** (Normal).
   Toque um vídeo baixo (ou uma música antiga, mais baixa) e depois uma
   música atual (alta): em alguns segundos as duas devem ficar com volume
   parecido. A linha **Ganho agora** mostra quanto ele está subindo ou
   descendo. Em pausas/silêncio o ganho deve ficar parado (não pode subir o
   chiado). Compare **Lento** e **Rápido**.
5. **Crossfeed no fone.** Coloque o fone (QCY ou com fio). Procure uma música
   com instrumento só de um lado (Beatles antigos são o exemplo clássico, como
   "Taxman" ou "Come Together"). Ligue o **Crossfeed** em **Padrão**: o som
   "sai de dentro da cabeça" e o lado exagerado cansa menos. Compare **Chu Moy**
   e **Jan Meier** e arraste **Corte** e **Separação**: sem estalos.
6. **Tudo junto.** Ligue graves, compressor (Médio), nivelador e crossfeed ao
   mesmo tempo por uns minutos: sem falhas no som e sem esquentar o celular
   mais que o normal.
7. **Spotify (modo sessão).** Com o Spotify tocando, mexa no EQ: o som muda.
   Ligue o Compressor: no S25 aparece o aviso de que o aparelho não aceita o
   compressor nesse modo, e o EQ continua funcionando. Nivelador e crossfeed
   não fazem nada no Spotify (esperado).
8. **Zerar tudo.** Com tudo ligado, toque em **Zerar tudo**: os três cartões
   novos desligam, sem estalo.

## 5. Ajustes salvos, presets e perfis por saída (app 0.6.0)

Instale por cima da versão anterior (não desinstale). Na primeira abertura da
0.6.0 tudo começa no padrão, porque as versões antigas não salvavam nada.

1. **Salvar ao fechar.** Mude o EQ, ligue o reforço de graves e o compressor,
   desligue o modo sessão. Feche o app pelos recentes (deslize) e abra de novo:
   tudo tem que estar como você deixou, inclusive a chave geral e o modo sessão.
2. **Salvar ao atualizar.** Instale este mesmo APK por cima de novo
   (`adb install -r app-debug.apk` ou abrindo o arquivo). Abra: os ajustes
   continuam lá.
3. **Presets.** No cartão **Presets**, toque em **Salvar som atual**, aceite o
   nome sugerido ou digite um (ex.: "Rock"). Mude o som e salve outro
   ("Plano"). Toque em cada um: o som troca, com rampa e sem estalo, e o botão
   do preset tocando fica destacado. Mexa num slider: o destaque some ("Som
   atual não está salvo em nenhum preset").
4. **Substituir, renomear, apagar.** Salve de novo com um nome que já existe:
   o app avisa e o botão vira **Substituir**. Em **Gerenciar**, renomeie um
   preset (nome repetido ou vazio não é aceito) e apague outro (o som que está
   tocando não muda). Feche e abra o app: a lista continua igual.
5. **Perfis por saída.** Com **Cada saída lembra seus ajustes** ligado, o
   cartão mostra "Tocando em: Alto-falante do celular". Deixe um som bem
   diferente no alto-falante (ex.: médios altos). Conecte o QCY AilyBuds Pro:
   em até 3 segundos aparece "Tocando em: QCY AilyBuds Pro (Bluetooth)". Na
   primeira vez ele começa com o som do alto-falante; ajuste um som diferente
   (ex.: graves fortes).
6. **Troca automática.** Desconecte o fone (ou guarde no estojo): volta o som
   do alto-falante sozinho. Conecte de novo: volta o som do fone. Teste com o
   Spotify tocando (modo sessão) e com o modo captura ligado: a troca tem que
   ser suave, sem estalo. Se tiver fone com fio/USB-C, ele ganha um perfil
   próprio também.
7. **Usar aqui e Esquecer.** Na lista de saídas, **Usar aqui** copia o som de
   outra saída para a atual. **Esquecer** apaga o perfil daquela saída.
8. **Perfis desligados.** Desligue a chave dos perfis e conecte/desconecte o
   fone: o som não muda mais sozinho.
9. **Chave geral.** Desligue a chave geral no topo, troque de saída e aplique
   um preset: a chave continua desligada (preset e perfil não mexem nela).

## 6. Exportar e importar presets, incluindo do ViPER4Android (app 0.7.0)

Instale por cima (não desinstale): os presets da 0.6.0 continuam lá.

Arquivos de exemplo do Viper (feitos para este teste): abra no celular, no
Chrome, e use **⋮ > Baixar** (vão para a pasta Downloads):

- 2.7: https://github.com/Aurelio-Dev/resonare/raw/main/docs/exemplos/viper-2.7-exemplo.xml
- 2.5: https://github.com/Aurelio-Dev/resonare/raw/main/docs/exemplos/viper-2.5-exemplo.xml

(Enquanto o PR não entra na main, troque `main` por `claude/project-thread-wn3b75` no link.)
Se você tiver presets seus do Viper (pasta `ViPER4Android/Preset` ou um
backup), teste com eles também: é o teste que mais vale.

1. **Exportar para arquivo.** No cartão **Presets**, toque em **Exportar**.
   Deixe todos marcados e toque em **Salvar arquivo**. Escolha a pasta
   Downloads. Aparece "Presets exportados". O arquivo se chama
   `Resonare presets (N).resonare.json` (ou o nome do preset, se for um só).
2. **Compartilhar.** **Exportar**, desmarque todos menos um, **Compartilhar**.
   Mande para você mesmo no WhatsApp ou salve no Drive. O arquivo tem o nome
   do preset.
3. **Importar do Resonare.** Apague um dos presets (Gerenciar > Apagar). Toque
   em **Importar** e escolha o arquivo do passo 1. Abre um relatório com cada
   preset; os que já existem aparecem com o aviso "entra como Nome (2)" (nada é
   substituído). Toque em **Importar N**: o apagado volta, e os repetidos
   ganham "(2)".
4. **Importar do Viper 2.7.** **Importar** > `viper-2.7-exemplo.xml`. O
   relatório tem que mostrar: ≈ EQ de 10 bandas convertido para 5; ✓ ViPER
   Bass +6 dB abaixo de 60 Hz; ≈ Playback Gain virou o nivelador; ✓ teto do
   limitador em -0,9 dB; ✗ Ignorado: Convolver (Exemplo.irs) e ViPER-DDC
   (Exemplo.vdc). Toque em **Importar e usar**: o som muda na hora (graves e
   agudos realçados, formato de V) e o preset fica destacado na lista.
5. **Importar do Viper 2.5.** Mesmo caminho com `viper-2.5-exemplo.xml`:
   agudos realçados, crossfeed Chu Moy ligado, ✗ Clarity e Reverberação
   ignorados. **Só importar** salva sem trocar o som.
6. **Abrir com.** No app **Meus Arquivos** da Samsung, toque num dos arquivos
   (ou segure > **Abrir com**/**Compartilhar** > Resonare). O Resonare abre
   direto no relatório de importação. Teste também abrindo o arquivo que você
   mandou no WhatsApp.
7. **Arquivo errado.** Tente importar uma foto ou um .irs: aparece uma
   mensagem dizendo o motivo, sem travar e sem salvar nada.
8. **Vários de uma vez.** Em **Importar**, segure para marcar vários arquivos
   (os dois exemplos + o .resonare.json): um relatório só, com todos.

## 7. EQ com mais bandas e EQ paramétrico (app 0.8.0)

1. **Migração (instale por cima da 0.7.0, sem desinstalar).** Abra o app: o EQ
   tem que aparecer no modo **Gráfico**, com **5 (clássico)** escolhido e os
   mesmos valores de antes. Abra um preset salvo e um perfil de saída (fone e
   alto-falante): mesmos valores, mesmo som.
2. **Trocar o número de bandas.** Com uma curva qualquer no 5 (clássico), toque
   em **31**: os controles mudam, mas a curva desenhada e o som ficam
   praticamente iguais (pode aparecer "diferença máxima X dB"). Teste 10, 15 e
   25 também. Mexa nos controles verticais arrastando para cima/baixo; toque
   duas vezes num controle para ele voltar a 0 dB. Com 25 ou 31, a fileira
   rola para o lado.
3. **Paramétrico.** Toque em **Paramétrico**: aparecem 5 bandas planas. Escolha
   uma banda (pelos botões ou tocando no ponto da curva), troque o tipo (Sino,
   Prateleira grave/aguda, Passa-baixa, Passa-alta), a frequência, o ganho e o
   Q. Ex.: Passa-alta em 200 Hz tira o grave todo; Sino em 3 kHz, -10 dB e Q 8
   faz um corte estreito. Adicione bandas até 16 e remova algumas. Desligue uma
   banda: o ponto fica cinza e o som volta como se ela não existisse.
4. **Voltar e copiar.** Volte para **Gráfico**: o que estava lá continua igual
   (os dois EQs ficam guardados). **Copiar para o paramétrico** leva as bandas
   mexidas do gráfico para o paramétrico com o mesmo som.
5. **Modo sessão (Spotify).** Com o Spotify tocando, mexa nos dois modos: o som
   tem que acompanhar. O cartão do EQ mostra "a curva vai em N faixas": o
   esperado é **31**. Se aparecer 16 ou 10, o S25 recusou as 31 faixas (me
   mande o log).
6. **Modo captura.** O mesmo teste do item 3 com o modo captura (YouTube, por
   exemplo). Trocar de 5 para 31 bandas ou de Gráfico para Paramétrico com
   música tocando não pode estalar.
7. **Importar do Viper.** Importe os exemplos de `docs/exemplos/`: o relatório
   deve dizer "EQ de 10 bandas foi para o EQ gráfico de 10 bandas" (antes era
   convertido para 5). Se tiver um preset de 31 bandas seu, importe também.
8. **Salvar e reabrir.** Salve um preset no modo paramétrico, feche o app
   (deslize nos recentes), abra de novo e aplique: tem que voltar igual.

Obs.: um preset exportado pela 0.8.0 aberto num app 0.7.0 vem com o EQ plano
(o formato do EQ mudou); o resto dos ajustes vem certo.

## 8. Correção do fone com o AutoEQ (app 0.9.0)

O cartão novo **Correção do fone (AutoEQ)** fica logo acima do Equalizador. A
correção vem do projeto AutoEQ (6.032 fones medidos, licença MIT) e já está
dentro do app: funciona sem internet. Ela entra *antes* do seu EQ, que
continua livre por cima.

1. **Buscar o seu fone.** Conecte o QCY AilyBuds Pro e toque em **Buscar meu
   fone**: a busca já começa com o nome do Bluetooth. O AilyBuds Pro (sem o +)
   não foi medido; o banco tem o **QCY HT10 AilyBuds Pro+** (ANC off e ANC on).
   Eles devem aparecer como resultado. Teste também buscas que não existem
   (ex.: "QCY T99" mostra outros QCY como "parecidos"; "xyzzy" mostra a
   mensagem de nada encontrado) e outras como "galaxy buds2 pro" ou
   "airpods pro 2".
2. **Aplicar.** Escolha **QCY HT10 AilyBuds Pro+ (ANC off)**. O cartão mostra o
   nome, "AutoEQ · medição Regan Cipher · 10 filtros · pré-amp -6,5 dB" e a
   curva da correção. O som fica um pouco mais baixo (é a pré-amp negativa,
   que evita distorção) e com graves e agudos mais presentes. Ligue e desligue
   **Correção ligada** com música tocando: tem que trocar sem estalo. Diga se,
   no seu ouvido, ficou melhor ou pior: como é o Pro+, pode não combinar 100%.
3. **Seu EQ por cima.** Mexa no EQ gráfico ou paramétrico: a curva do cartão do
   EQ mostra só o seu ajuste, e a correção continua valendo junto.
4. **Perfil por saída.** Com a correção escolhida no fone, desconecte o
   Bluetooth (vai para o alto-falante): o cartão fica sem correção. Conecte de
   novo: a correção do QCY volta sozinha.
5. **Presets não mexem na correção.** Salve um preset no fone, vá para o
   alto-falante e aplique esse preset: ele não traz a correção do fone. Volte
   ao fone e aplique um preset qualquer: a correção do QCY continua.
6. **Importar .txt.** Copie para o celular o arquivo
   `docs/exemplos/QCY HT10 AilyBuds Pro+ (ANC off) ParametricEQ.txt` (ou baixe
   qualquer ParametricEQ.txt do site do AutoEQ, ou use uma configuração do
   Equalizer APO). No cartão, **Importar .txt**: aparece a curva e o botão
   **Usar**. Abrindo o mesmo arquivo pelo "Abrir com" ou pelo **Importar** dos
   presets, aparece **Usar como correção do fone** e **Importar como preset**
   (este vai para o EQ paramétrico).
7. **Modo sessão (Spotify) e modo captura.** A correção tem que funcionar nos
   dois. No modo sessão os filtros estreitos ficam aproximados (o cartão
   avisa). Com o EQ gráfico de 31 bandas mais a correção, o modo captura não
   pode engasgar nem estalar.
8. **Reabrir.** Feche o app (deslize nos recentes) e abra: a correção continua
   lá, no perfil do fone.

## 9. Clarity, otimização de alto-falante, volume e balanço (app 0.10.0)

Três cartões novos: **Clarity (agudos e presença)** logo abaixo do Reforço de
graves, e **Otimização de alto-falante** e **Volume e balanço** logo acima do
Limitador. Desligue o Dolby Atmos/EQ/Adapt Sound da Samsung antes.

1. **Clarity no fone (modo captura).** Ligue a captura, toque uma música no
   YouTube Music ou Samsung Music e ligue o Clarity em **Natural**, 4 dB,
   4 kHz: os agudos ficam mais claros, os graves não mudam. Troque para
   **Brilho** e **Presença** com a música tocando: tem que trocar sem estalo.
   O Brilho dá "ar" (mais forte em música abafada); a Presença puxa a voz para
   frente. Mexa no ganho e na frequência e diga se algum chiado ou aspereza
   (sibilância) ficou incômodo, e com qual valor.
2. **Clarity no Spotify (modo sessão).** No Spotify, Natural e Presença têm que
   mudar o som igual ao modo captura (entram na curva do EQ). O Brilho no
   Spotify soa como o Natural (o cartão avisa).
3. **Otimização de alto-falante.** Sem fone, no alto-falante do S25, ligue a
   otimização com 150 Hz, grave virtual 50% e proteção ligada. Ponha uma música
   com grave forte no volume máximo: o grave tem que parar de "vibrar" ou
   distorcer e o som geral fica mais alto e limpo. Suba o corte (180, 220 Hz)
   e diga a partir de qual valor ficou melhor no S25. Desligue e ligue o
   **Grave virtual** (0% e 100%) e diga se dá para perceber o grave. Com a
   proteção ligada, a barra **Proteção agora** mexe nos graves fortes.
4. **Só no alto-falante.** Com a otimização ligada, conecte o QCY: o cartão
   diz "otimização em pausa" e o grave do fone fica normal (sem corte).
   Desconecte: volta a valer no alto-falante. (Com os perfis por saída
   ligados, o fone tem o próprio perfil; teste também com os perfis
   desligados.)
5. **Alto-falante no Spotify.** No modo sessão só o corte vale (o cartão
   avisa). O grave abaixo do corte tem que sumir também no Spotify.
6. **Volume e balanço.** Com música tocando, desça o volume para -10 dB e
   suba para +6 dB (com o limitador ligado não pode estourar). Puxe o balanço
   para a esquerda e para a direita: o lado oposto abaixa, sem estalo. Teste
   nos dois modos (Spotify e captura). Desligue a chave geral: o volume e o
   balanço voltam ao original.
7. **Presets e Viper.** Salve um preset com Clarity, alto-falante, volume e
   balanço e aplique outro e volte: tudo volta. Importe de novo
   `docs/exemplos/viper-2.5-exemplo.xml` e `viper-2.7-exemplo.xml` (e os seus
   arquivos do Viper, se tiver): Clarity, volume de saída, balanço e
   otimização de alto-falante agora entram (com ≈), em vez de aparecer como
   ignorados.
8. **Reabrir e Zerar tudo.** Feche e abra o app: os ajustes novos continuam.
   "Zerar tudo" desliga Clarity e alto-falante e volta o volume a 0 dB e o
   balanço ao centro.

## 10. Perfis por conteúdo (app 0.11.0)

Cartão novo **Perfis por conteúdo**, logo abaixo de "Zerar tudo". O topo do
app mostra o perfil atual ("Perfil: Música (automático)").

Como funciona: cada perfil (Música, Filme e vídeo, Jogo, Voz e podcast,
Personalizado) é um som separado. Com os perfis por saída ligados, **cada
saída tem os seus perfis** (Música no QCY é diferente de Música no
alto-falante), e a correção do fone (AutoEQ) vale em todos os perfis da
saída. Presets e "Zerar tudo" mudam o som do perfil atual. Quem atualiza
continua no **Personalizado**, com o mesmo som de antes.

1. **Atualizar sem mudar o som.** Instale por cima: o app abre em
   Personalizado e o som é o mesmo da versão 0.10 (EQ, correção do QCY,
   presets e perfis por saída intactos).
2. **Perfis prontos.** Com música tocando (Spotify ou captura), toque em
   Música, Filme e vídeo, Jogo e Voz e podcast: cada um muda o som, sem
   estalo. Voz corta o ronco dos graves e puxa a voz; Filme liga o nivelador
   e o compressor suave; Jogo realça 2 a 8 kHz (passos). Diga quais ficaram
   bons e quais exagerados.
3. **Cada perfil lembra o seu som.** Em Música, mexa no EQ (ex.: +3 dB em
   62 Hz). Vá para Personalizado: volta o seu som de sempre. Volte para
   Música: o +3 dB está lá. "Voltar ao ajuste pronto" desfaz (pede
   confirmação) e mantém a correção do fone, volume e balanço.
4. **Junto com os perfis por saída.** No QCY, em Música, deixe um som. Desconecte:
   o alto-falante entra no perfil Música dele (se nunca usou, começa pronto,
   sem a correção do fone). Conecte de novo: volta a Música do QCY, com a
   correção. Desligue "Cada saída lembra seus ajustes" e confira que os
   perfis por conteúdo continuam funcionando (valendo para qualquer saída).
5. **Troca automática.** Ligue "Trocar sozinho pelo app que está tocando"
   (com a permissão DUMP já dada). Toque no Spotify: em uns 5 segundos vira
   **Música** e a linha mostra "Tocando: Spotify → Música (app conhecido)".
   Pause e abra um vídeo no YouTube: vira **Filme e vídeo**. Abra um jogo com
   som: vira **Jogo** (pela categoria do app na loja). Se tiver o Pocket
   Casts, um podcast vira **Voz e podcast**. Podcast no Spotify conta como
   Música (o app é de música); dá para mudar com uma regra.
6. **Regras por app.** Na linha "Tocando", toque em **Mudar** e escolha outro
   perfil (ex.: YouTube → Música): a regra aparece em "Regras dos apps" e vale
   na hora. Teste também "Não trocar" e "Remover".
7. **Escolha manual.** Com a troca automática ligada e o YouTube tocando,
   escolha Jogo na mão: ele fica em Jogo enquanto o YouTube tocar. Toque
   outro app (Spotify): volta a trocar sozinho.
8. **Acesso de uso (opcional).** Sem ele a troca automática já funciona. Se
   quiser testar: no quadro "Opcional: acesso aos dados de uso", toque em
   **Liberar pelo Shizuku** (ou "Abrir configuração" e ligue o Resonare). Com
   o Spotify tocando em segundo plano e o YouTube aberto na tela, os dois
   tocando, ele deve escolher Filme e vídeo (o app da tela ganha).
9. **Notificações não trocam.** Com a troca automática ligada, receba uma
   notificação ou mensagem: o perfil não pode mudar.
10. **Reabrir.** Feche e abra o app: perfil atual, troca automática, regras e
    o som de cada perfil continuam.

Se algo trocar errado, mande o log:
`adb logcat -d -s Resonare AndroidRuntime` (as trocas aparecem como
"Perfil Música (automático)").

## 11. Nova interface (app 0.12.0)

A tela longa de cartões virou **5 abas** na barra de baixo (Início, EQ,
Efeitos, Saída, Ajustes), em tema escuro, como no Figma. Os textos
explicativos saíram da tela: cada função tem um **ⓘ**, e tocar nele (ou
segurar a opção) abre uma janela com o que ela faz, onde funciona (captura
ou sessão) e uma dica. O som e os ajustes salvos não mudam.

1. **Atualizar sem perder nada.** Instale por cima: presets, perfis, correção
   do QCY e o som continuam iguais. A configuração inicial **não** abre de
   novo (só na primeira instalação).
2. **Início.** O botão redondo liga e desliga tudo (som original quando
   desligado; ligar reconecta o Spotify). Confira a saída (QCY com ícone de
   Bluetooth), o selo no canto ("Captura ativa" / "Modo sessão"), o preset
   com a curva (tocar abre a aba EQ), os perfis em chips com "Automático" e
   os 6 blocos de efeitos: a chave liga e desliga; tocar no bloco abre a
   janela de ajuste do efeito.
3. **EQ.** Seletor de preset (abre a lista: aplicar, Gerenciar para
   renomear/apagar, Salvar som atual, Importar, Exportar), botão de salvar e
   botão de zerar o EQ. Gráfico com a curva roxa e, se a correção AutoEQ
   estiver ligada, a correção tracejada em ciano. "Gráfico | Paramétrico",
   o menu "10 bandas" (troca sem mudar o som), as bandas (toque duplo volta a
   0) e o pré-amp.
4. **Efeitos.** Lista em Tom, Dinâmica e Espaço, com resumo, ⓘ e chave.
   Tocar abre a janela de ajuste; no compressor, "Ajustes avançados" fica
   recolhido. Com a captura ligada, os medidores (redução do compressor e do
   limitador, ganho do nivelador) aparecem na janela.
5. **Janelas de informação.** Toque no ⓘ de alguns efeitos e segure um
   efeito da lista: abre a janela com "Onde funciona" (✓ captura, ✕ ou ≈
   sessão). No compressor do S25 deve aparecer que o modo sessão não aceita.
6. **Saída.** Saída atual, correção do fone (chave, Trocar modelo, Importar
   .txt), Volume e balanço, Otimização de alto-falante e Perfis por saída.
7. **Ajustes.** Modo captura (Iniciar/Parar, sinal, Silenciar o som
   original), Modo sessão (lista de players com "EQ aplicado"), troca
   automática de perfil e regras dos apps, importar/exportar, Permissões,
   "Zerar tudo" (agora pede confirmação) e Sobre.
8. **Configuração em passos.** Em Ajustes > Permissões: passo 1 Essenciais
   (Permitir, Liberar bateria, config. de som), passo 2 Avançadas com as
   abas "Sem computador" (Shizuku em 4 passos, mostrando em qual você está)
   e "Com computador" (comandos ADB com Copiar), o quadro **"É seguro?"**
   (abre o texto completo) e o resumo final. Para ver as boas-vindas da
   primeira vez: Configurações do Android > Apps > Resonare > Armazenamento >
   Limpar dados (isso apaga presets e ajustes; exporte antes se quiser).

### 11.1 Ajustes finos (app 0.12.1)

1. **Efeitos**: as linhas **Nivelador de volume** e **Crossfeed** têm a mesma
   altura das outras. O selo laranja **captura** aparece na linha de baixo, antes
   do resumo (ex.: `captura  Alvo −16 dB · Lento`).
2. **Início**: os perfis aparecem com nomes curtos (**Música, Filme, Jogo, Voz,
   Pessoal**), todos visíveis sem cortar nas bordas. Tocar em cada um troca o
   perfil; em **Ajustes** os nomes completos continuam iguais.
3. Com a fonte do sistema bem grande, os perfis quebram para uma segunda linha
   em vez de sumir pela borda.

## 12. Convolver com arquivos .irs do Viper (app 0.13.0)

O convolver aplica uma "resposta ao impulso" (IR): a gravação de como uma
sala, uma caixa de som ou um fone soam. **Só funciona no modo captura** (no
Spotify, que usa o modo sessão, ele não existe).

**Arquivos para testar.** No repositório, pasta `docs/exemplos/` (abra no
GitHub, clique no arquivo e em "Download raw file"):

- `sala-pequena.irs`: sala pequena, 0,6 s, estéreo, 44,1 kHz. Dá para ouvir
  bem a diferença.
- `caixas-true-stereo.wav`: 4 canais (true stereo), duas caixas de som na
  frente. Efeito sutil: o som sai um pouco "de dentro da cabeça".
- `dirac.irs`: não muda nada no som. Serve para conferir que ligar e
  trocar não estala nem muda o volume.
- `viper-convolver-exemplo.xml`: preset do Viper 2.5 que usa
  `sala-pequena.irs` (cross-channel 20%).

IRs de verdade, feitas para o Viper:

- Coleção com ~390 IRs no XDA ("Collection of convolver samples for
  ViPER4Android"): https://forum.xda-developers.com/t/collection-of-convolver-samples-around-390-for-viper4android.3140299/
- Repositório no GitHub com IRs em .irs: https://github.com/eedeidk/PulseAudio-IRSs
- Se você ainda tem a pasta `ViPER4Android/Kernel` de antigamente no
  celular, os arquivos dela servem direto.

Passos:

1. Instale o APK por cima. Ligue o **modo captura** (Ajustes) e toque uma
   música no Samsung Music ou YouTube (não no Spotify).
2. **Efeitos > Espaço > Convolver.** Toque no ⓘ: a janela deve explicar o
   efeito e mostrar ✓ modo captura e ✕ modo sessão.
3. Toque no convolver para abrir a janela. **Importar .irs / .wav** e escolha
   `sala-pequena.irs`. Deve aparecer na lista com "600 ms · estéreo ·
   44,1 kHz", escolhida (✓), o convolver ligado e o aviso em ciano
   "Tocando sala-pequena ...". Ouça a sala; desligue e ligue a chave:
   **não pode estalar**.
4. **Mistura:** em 100% só o som da sala; vá baixando até 30-40%, deve
   misturar com o original. **Ganho:** sobe e desce o som da sala.
5. **Trocar de IR tocando:** importe `caixas-true-stereo.wav` e `dirac.irs`
   e toque em cada um na lista com a música tocando. A troca deve ser suave
   (crossfade), sem estalo. Com o `dirac.irs`, mistura 100% e ganho 0 dB, o
   som deve ficar **igual** ao do convolver desligado.
6. **"Abrir com":** no gerenciador de arquivos (Meus Arquivos), toque e
   segure um `.irs`, "Abrir com" > Resonare. Ele entra no acervo, fica
   escolhido e o convolver liga (aparece um aviso embaixo da tela).
7. **Preset do Viper:** apague a `sala-pequena` da lista (✕). Em EQ >
   Importar, abra `viper-convolver-exemplo.xml`: o relatório deve dizer (≈)
   que o arquivo "sala-pequena.irs" ainda não está no app. Aplique o preset:
   a janela do convolver avisa que o arquivo falta. Importe o
   `sala-pequena.irs` de novo: ele aparece já escolhido; ligue a chave.
   Agora importe o preset outra vez: o relatório deve dizer (✓) "Convolver
   ligado com sala-pequena.irs (cross-channel 20%)".
8. **IR longa:** teste uma IR grande da coleção (sala/catedral de 3 a 5 s)
   por alguns minutos. Não pode falhar o som nem esquentar demais. Se
   falhar, me diga qual arquivo era.
9. **Sem captura:** pare o modo captura e abra o convolver: deve aparecer o
   aviso "O convolver só toca no modo captura".

Log, se algo der errado:

```sh
adb logcat -d -s Resonare AndroidRuntime
```

## 13. Surround virtual para fones (app 0.14.0)

O surround virtual faz o som do fone parecer vir de duas caixas de som na
sua frente, numa sala, em vez de "dentro da cabeça". **Só funciona no modo
captura** e, por padrão, só no fone (no alto-falante do celular ele pausa).

**HRTF** é o "molde" da cabeça e das orelhas que o efeito usa:

- **Simples:** uma cabeça calculada, sem arquivo. Funciona para todo mundo.
- **KEMAR:** HRTF medida num manequim do MIT, já vem no app.
- **Arquivo SOFA:** uma HRTF medida que você baixa e importa (.sofa).

**Arquivos .sofa para testar** (todos são HRTF de dois ouvidos):

- Pasta de testes da libmysofa no GitHub (clique no arquivo e em
  "Download raw file"): https://github.com/hoene/libmysofa/tree/main/tests
  - `MIT_KEMAR_large_pinna.sofa` (1,2 MB): o KEMAR com orelha grande.
  - `FHK_HRIR_L2354.sofa` (2,4 MB): 2.354 direções, 44,1 kHz.
  - `D1_48K_24bit_0.3s_FIR_SOFA.sofa` (11 MB): manequim do SADIE II, 48 kHz.
- SADIE II (Universidade de York, 20 pessoas e manequins), cada um num .zip
  com o .sofa dentro: https://www.york.ac.uk/sadie-project/database.html
  (por exemplo `H3_HRIR_SOFA.zip`; descompacte e importe um `.sofa` de
  44 ou 48 kHz).
- Acervo geral (ARI, CIPIC, SADIE, TU Berlin...):
  https://sofacoustics.org/data/database/
- Para testar o erro, importe também qualquer arquivo que não seja SOFA
  (por exemplo um `.irs` renomeado para `.sofa`).

Passos:

1. Instale o APK por cima. Conecte o **QCY AilyBuds Pro**, ligue o **modo
   captura** e toque uma música no Samsung Music ou YouTube (não no
   Spotify). Deixe o crossfeed e o convolver desligados para começar.
2. **Efeitos > Espaço > Surround virtual.** Toque no ⓘ: a janela deve
   explicar o efeito, mostrar ✓ modo captura e ✕ modo sessão, dizer onde
   baixar .sofa e dar os créditos do KEMAR e da libmysofa.
3. Toque no surround para abrir a janela e ligue a chave. HRTF **Simples**,
   Intensidade **Médio**. Deve aparecer em ciano "Tocando com Modelo de
   cabeça". O som deve sair da frente, mais "de fora da cabeça", **sem
   estalo** ao ligar e desligar e **sem mudar muito o volume**. Voz no
   centro continua no centro.
4. **Intensidade:** passe por Leve, Médio e Forte com a música tocando.
   Forte = palco mais aberto e mais sala. A troca deve ser suave.
5. **Mistura:** em 100% só o surround; em 0% igual ao desligado.
6. **KEMAR:** escolha KEMAR. Deve aparecer "Tocando com KEMAR (MIT)". Compare
   com o Simples: o KEMAR costuma soar mais "real" para uns e mais estranho
   para outros (depende da sua orelha). Me diga qual preferiu.
7. **Arquivo SOFA:** escolha "Arquivo SOFA" > **Importar .sofa** e escolha
   `MIT_KEMAR_large_pinna.sofa`. Ele aparece na lista com "710 direções ·
   44,1 kHz · 1,4 m", escolhido (✓), e o aviso "Tocando com ...". Importe
   também o `FHK_HRIR_L2354.sofa` e o SADIE (48 kHz) e toque em cada um na
   lista com a música tocando: troca suave, sem estalo.
8. **Arquivo inválido:** importe o arquivo que não é SOFA: deve aparecer um
   aviso dizendo que não é um SOFA válido, e o app não pode fechar.
9. **"Abrir com":** no Meus Arquivos, toque e segure um `.sofa` > "Abrir
   com" > Resonare (ou Compartilhar > Resonare). Ele entra na lista, fica
   escolhido e o surround liga (aviso embaixo da tela). Se o Resonare não
   aparecer no "Abrir com", me avise e use o botão Importar.
10. **Apagar:** toque no ✕ do arquivo escolhido. A janela deve avisar que o
    arquivo não está no app; o som fica seco (sem surround) até escolher
    outro.
11. **Avançado** (abra "Ângulo · distância · ..."):
    - **Ângulo** 10° = caixas quase juntas; 90° = caixas dos lados.
    - **Distância** 0,5 m = caixas perto; 5 m = longe.
    - **Tamanho** Pequena/Média/Grande e **Sala** 0% (seco, só a cabeça) a
      100% (muita sala).
    - **Ganho** sobe e desce o volume do surround.
    Ao mexer, o som muda depois de um instante, sem estalo. Ao mexer em
    ângulo, tamanho ou sala, a Intensidade vira "Personalizado".
12. **Só em fones:** com a chave "Só em fones (pausa no alto-falante)"
    ligada, desconecte o fone: no alto-falante o surround pausa (aviso
    "Tocando no alto-falante do celular: surround em pausa"). Reconecte: ele
    volta sozinho. Desligue a chave e teste no alto-falante (só por
    curiosidade; foi feito para fone).
13. **Crossfeed junto:** ligue o crossfeed com o surround ligado: deve
    aparecer a dica de que ele costuma sobrar.
14. **Preset do Viper:** se você tiver um preset do ViPER4Android com
    "Headphone Surround+" ligado, importe em EQ > Importar. O relatório deve
    dizer (≈) que ele virou o surround virtual "Simples" com a intensidade
    (nível 0-1 = Leve, 2 = Médio, 3-4 = Forte).
15. **Uso longo:** deixe o surround ligado com um SOFA e sala Grande por
    alguns minutos (e junto com o convolver, se quiser): não pode falhar o
    som nem esquentar demais.
16. **Sem captura:** pare o modo captura e abra o surround: deve aparecer o
    aviso "O surround só toca no modo captura".

Log, se algo der errado:

```sh
adb logcat -d -s Resonare AndroidRuntime
```

## 14. Imagem estéreo, grave psicoacústico e EQ dinâmico (app 0.15.0)

Três efeitos novos da v2. **Os três só funcionam no modo captura** (no
Spotify, que usa o modo sessão, eles ficam desligados). Ficam na aba
**Efeitos**: Grave psicoacústico em **Tom**, EQ dinâmico em **Dinâmica** e
Imagem estéreo em **Espaço**.

Preparação: instale o APK por cima, conecte o **QCY AilyBuds Pro**, ligue o
**modo captura** e toque uma música no Samsung Music ou YouTube (não no
Spotify). Deixe surround, crossfeed e convolver desligados para começar.

### Imagem estéreo (Efeitos > Espaço)

1. Toque no ⓘ: a janela explica centro/lados, mostra ✓ modo captura e
   ✕ modo sessão e explica o medidor de correlação.
2. Abra a janela e ligue a chave. Palco **Amplo** (padrão): o som abre para
   os lados, **a voz continua no centro com o mesmo volume** e o grave
   continua firme. Sem estalo ao ligar e desligar.
3. Passe pelos prontos com a música tocando: **Grave no centro** (quase igual
   ao original), **Amplo**, **Muito amplo** (bem aberto) e **Mono** (tudo no
   meio; bom para quem ouve com um fone só). Trocas suaves.
4. **Largura:** 0% = mono, 100% = original, 200% = bem aberto. Ao mexer, o
   pronto vira "Personalizado".
5. **Graves:** "Centro" (0%) deixa o grave no meio; suba para 100% e compare.
6. **Correlação:** com a captura ligada aparece o medidor. Música normal fica
   entre +0,3 e +0,9; em Mono vai para +1,00; em 200% desce. Se ficar
   **negativo** (laranja), o aviso pede para abaixar a largura.
7. **Avançado** ("Agudos separados · divisão das faixas"): Agudos com largura
   própria; "Graves até" e "Agudos de" mudam onde as faixas se dividem.
8. Ligue o surround (ou o crossfeed) junto com largura acima de 130%: deve
   aparecer a dica de usar pouca largura junto com eles.

### Grave psicoacústico (Efeitos > Tom)

Melhor com uma música de grave forte (hip-hop, eletrônica) e volume médio.

9. Toque no ⓘ: explica a "fundamental ausente", ✓ captura e ✕ sessão.
10. Ligue no pronto **Fone** (abaixo de 90 Hz, 50%, até o 3º harmônico).
    O grave deve parecer mais presente e "na cara", sem o fone distorcer.
    Sem estalo ao ligar/desligar.
11. **Intensidade** 0% = igual ao desligado; suba aos poucos até 100%.
12. **Harmônicos até o** 2º (mais limpo) ... 5º (mais punch). Troca suave.
13. **Grave original** em 0%: some o grave de verdade e fica só o "virtual";
    o grave ainda deve ser percebido (mais fino). Volte para 100%.
14. **Alto-falante:** desconecte o fone e escolha o pronto **Alto-falante**
    (160 Hz, grave original 40%): no alto-falante do celular o grave deve
    aparecer mais, sem o celular "chiar" ou vibrar.
15. Ligue o **reforço de graves** junto: aparece a dica de abaixar um dos dois.

### EQ dinâmico (Efeitos > Dinâmica)

Para testar a sibilância, use uma voz com muito "s" (podcast, rap, ou uma
música com voz feminina aguda). Para o grave, uma música de grave forte.

16. Toque no ⓘ: explica tipo, limiar, faixa, ataque e soltura, ✓ captura,
    ✕ sessão.
17. Ligue a chave. Pronto **Equilibrado** (3 bandas: graves 120 Hz, sino
    3 kHz e sibilância 7 kHz). Cada banda mostra o resumo (ex.: "Sino 7 kHz ·
    corta até -6 dB acima de -32 dB") e, com a captura ligada, o medidor
    **Agindo** em ciano mexendo só quando a faixa passa do limiar. O som não
    deve "bombear" nem estalar.
18. **Sibilância:** escolha o pronto "Sibilância" com a voz tocando: o "s"
    fica menos ardido, o resto da voz igual. O medidor pula nos "s".
19. Toque numa banda para abrir o editor:
    - **Tipo** Sino / Graves / Agudos (troca sem estalo, mesmo tocando).
    - **Frequência** (ou "Até" / "A partir de") e **Q** (só no sino).
    - **Limiar**: baixe até o medidor mexer mais; suba até ele parar.
    - **Faixa**: negativo corta, positivo reforça (o medidor fica roxo).
    - **Ataque** curto (1 ms) = pega o "s" na hora; longo (100 ms) = mais suave.
    - **Soltura** curta volta rápido; longa segura o corte.
20. **Volume baixo** (modo "Abaixo do limiar"): abaixe o volume da música no
    próprio app de música: o grave é reforçado nas partes baixas e para de
    reforçar nas fortes.
21. **Adicionar banda** até 8 (na 8ª o botão fica apagado), desligue uma banda
    pela chave dela e remova uma pelo editor ("Remover banda"). Sem estalo.
22. Feche e abra o app (ou reinicie o celular): os três efeitos voltam como
    estavam. Salve um preset com eles ligados, mude tudo, aplique o preset:
    volta igual.

### Viper e modo sessão

23. **Preset do Viper:** se tiver um preset do ViPER4Android RE com Stereo
    Imager, Psychoacoustic Bass ou Dynamic EQ (ou um antigo com Field
    Surround), importe em EQ > Importar. O relatório deve dizer (≈) que eles
    viraram a imagem estéreo, o grave psicoacústico e o EQ dinâmico.
24. **Sem captura:** pare o modo captura e abra cada um dos três: deve
    aparecer o aviso "... só toca no modo captura" (em laranja).
25. **Uso longo:** deixe os três ligados juntos com o surround por alguns
    minutos: o som não pode falhar nem o celular esquentar demais.

Log, se algo der errado:

```sh
adb logcat -d -s Resonare AndroidRuntime
```

## 15. Volume uniforme, realce de diálogo e modo jogo (app 0.16.0)

Três itens da v2. O **Volume uniforme** é o antigo Nivelador, agora medindo o
volume em LUFS (como Spotify, YouTube e TVs). O **Realce de diálogo** e o
**Modo jogo** ficam numa seção nova da aba **Efeitos**, "Filme e jogo", e
funcionam nos dois modos (no modo sessão só a parte de EQ).

Preparação: instale o APK por cima, conecte o **QCY AilyBuds Pro** e ligue o
**modo captura**.

### Volume uniforme (Efeitos > Dinâmica)

1. A linha agora se chama **Volume uniforme** (no Início, "Vol. uniforme").
   Toque no ⓘ: explica LUFS, os modos "Entre músicas" e "Constante", o alvo,
   ✓ modo captura e ✕ modo sessão.
2. Se ele já estava ligado antes da atualização, abre em **Constante** (era
   o jeito antigo; o som não muda). Troque para **Entre músicas**.
3. Com a captura ligada e música tocando aparecem os medidores **Medido**
   (volume da música em LUFS), **Ganho agora** e a frase "Saída perto de
   ... (alvo ...)". Música comercial costuma medir entre -14 e -8 LUFS.
4. **Entre músicas:** monte uma fila no Samsung Music (ou YouTube) com uma
   música bem baixa (gravação antiga, acústico) e uma bem alta (eletrônica,
   rock atual). Ao trocar de uma para a outra o volume deve acabar parecido
   em alguns segundos, mas dentro de cada música o refrão continua mais forte
   que a estrofe (a dinâmica não some).
5. **Susto:** com uma música baixa tocando há um tempo, abra um vídeo bem
   alto (ou propaganda): o volume deve descer rápido, em menos de 1 a 2 s.
6. **Constante:** compare com o mesmo vídeo/filme: segura mais o volume o
   tempo todo (bom à noite). **Alvo**: -14 fica mais alto, -23 mais baixo.
7. Silêncio entre faixas: o ganho não deve subir o chiado (o medidor mostra
   "silêncio").

### Realce de diálogo (Efeitos > Filme e jogo)

Use um filme ou série com trilha alta (Netflix bloqueia a captura; use o
YouTube, Prime Video ou um vídeo no Samsung Music/Galeria).

8. Toque no ⓘ: explica voz, fundo e automático; ✓ captura e "parcial" no
   modo sessão.
9. Ligue no **Médio**: a fala fica mais clara e à frente. Sem estalo ao
   ligar e desligar. **Forte** realça mais e abaixa mais o fundo; **Leve**,
   pouco.
10. **Voz agora** (medidor): sobe quando alguém fala e desce na música ou no
    silêncio. Toque uma música: com o **automático** ligado, o realce recua
    (a barra fica baixa) e a música não deve mudar muito.
11. Desligue o automático: o realce fica sempre ligado (a música fica mais
    "na cara" na região da voz).
12. **Fundo** em 0 e em 100: com fala, a trilha e a ambiência descem quando
    está alto. **Voz** de 0 a 100: o valor mostra até +9 dB.
13. Ligue o Clarity em Presença junto: aparece a dica de abaixar um dos dois.

### Modo jogo (Efeitos > Filme e jogo)

Use um jogo com passos e tiros (ex.: Free Fire, CoD Mobile, PUBG) com o fone.

14. Toque no ⓘ: explica passos, explosões, sons baixos, posição e baixa
    latência; ✓ captura e "parcial" no modo sessão.
15. Ligue no **Equilibrado**: passos e sons ao longe ficam mais fáceis de
    ouvir, explosões não abafam o resto. Sem estalo.
16. Com a captura ligada aparecem **Passos** (pula a cada passo/tiro),
    **Explosões** (fica negativo nas explosões) e **Baixos** (positivo nos
    trechos calmos).
17. **Competitivo** (passos e sons baixos fortes) e **Imersivo** (quase
    natural). **Posição** em 100: esquerda e direita mais marcadas.
18. **Baixa latência:** com o modo jogo ligado, a nota mostra "Atraso do
    Resonare agora: ~X ms (baixa latência)", em geral 20 a 40 ms. Desligue a
    chave "Baixa latência": volta para ~60 a 80 ms. Toque o jogo por alguns
    minutos com ela ligada: se o som falhar no começo, o buffer cresce
    sozinho e a falha deve parar (o número de ms sobe um pouco).
    Compare o atraso entre o som de um tiro e a imagem com e sem ela.
19. **Perfis:** se nunca usou o perfil **Jogo** neste fone, escolha Jogo no
    Início: o modo jogo já vem ligado (sem o compressor). **Filme** e **Voz**
    novos vêm com o realce de diálogo ligado. (Perfis já usados mantêm o que
    você tinha; em Ajustes > "Voltar perfil ao ajuste pronto" o perfil atual
    pega o pronto novo.)

### Modo sessão, Viper e geral

20. **Spotify (modo sessão):** pare a captura, ligue o realce de diálogo no
    Forte num podcast do Spotify: a voz fica mais clara (realce fixo; o aviso
    laranja explica que detectar a fala e abaixar o fundo são da captura).
    Ligue o modo jogo: agudos sobem de leve e graves descem de leve.
21. **Preset do Viper** com Playback Gain Control: o relatório diz que virou
    o Volume uniforme "Constante"; com LUFS (Viper RE): "Entre músicas".
22. Feche e abra o app: tudo volta como estava. Salve um preset com os três
    ligados, mude tudo, aplique o preset: volta igual.
23. **Uso longo:** deixe os três ligados juntos por alguns minutos: o som não
    pode falhar (fora o começo da baixa latência) nem o celular esquentar.

Log, se algo der errado:

```sh
adb logcat -d -s Resonare AndroidRuntime
```

## 16. Analisador de espectro, A/B e corte de 24 dB/oitava (app 0.17.0)

Primeiro pacote inspirado no Spatial EQ: um **analisador de espectro** (o som
de verdade, antes e depois do Resonare), a **comparação A/B** do EQ e a
**inclinação de 24 dB/oitava** no passa-baixa/passa-alta do paramétrico.

Preparação: instale o APK por cima, conecte o fone e ligue o **modo
captura**. Toque uma música que você conhece bem (Samsung Music ou YouTube).

### Analisador na aba EQ

1. Na aba **EQ**, o cartão da curva tem uma linha nova **Analisador** com
   chave e um botão de expandir. Toque no ⓘ: explica antes/depois, a escala
   de 1/24 de oitava, ✓ modo captura e ✕ modo sessão.
2. Com a música tocando, atrás da curva do EQ aparecem a área **ciano**
   (depois: o que sai do Resonare) e uma linha **clara** (antes: o que chega
   do app). A legenda mostra "Antes" e "Depois". O desenho mexe suave, ~30
   vezes por segundo, sem travar a tela nem falhar o som.
3. Suba bastante uma banda dos graves (ex.: 62 Hz em +10 dB): a área ciano
   sobe nessa região e a linha clara não. Faça o mesmo nos agudos.
4. Desligue a chave geral (Início): as duas ficam praticamente iguais.
5. Pare a captura: o espectro some e aparece a nota pedindo o modo captura.
6. Desligue a chave **Analisador**: só a curva do EQ, como antes.

### Tela cheia

7. Toque no botão de expandir. Abre a tela **Analisador** (voltar pelo
   botão do topo ou pelo gesto de voltar).
8. **Espectro:** maior, com grade de dB e a curva do EQ (roxa) por cima.
   Toque ou arraste no gráfico: aparece uma linha com a frequência e o nível
   antes, depois, a diferença e o ganho do EQ naquele ponto. Toque de novo
   para esconder.
9. **Mostrar:** Antes, Depois ou Os dois. **Velocidade da queda:** Rápida
   (mexe a cada batida), Média, Lenta (média, melhor para ajustar o EQ).
   **Linha de picos** liga/desliga a linha fina que segura os picos.
10. **Cascata 3D:** os últimos ~2,5 s em perspectiva, o mais novo na frente.
11. **Espectrograma:** o tempo descendo, frequência na horizontal e a cor é o
    nível (escuro = baixo, roxo, ciano, branco = forte).
12. **Pausar** congela o desenho; **Continuar** volta.
13. **Nível na saída:** barras E e D (média e traço de pico, em dBFS; fica
    laranja se passar de -1 dBFS) e **C** (correlação: perto de +1 em
    música normal; ligue a Imagem estéreo larga e veja cair).
14. Feche o app e abra de novo: as escolhas do analisador (mostrar,
    velocidade, picos, visualização) continuam.

### Bateria e desempenho

15. Deixe a tela cheia aberta uns 5 minutos com música: o som não pode
    falhar nem o celular esquentar mais que o normal.
16. Vá para outra aba (ou bloqueie a tela) por alguns minutos: o analisador
    para sozinho (não gasta nada fora da tela).

### Curva presa no topo (aba EQ)

16a. Na aba EQ, role a tela para baixo até as bandas: o cartão da curva fica
     preso no topo, menor, com o espectro ainda rodando. Na versão menor ficam
     só as legendas, o ícone do analisador (liga/desliga) e o de tela cheia.
16b. Arraste as bandas do gráfico (e no paramétrico, toque nos pontos da
     curva): a curva e o espectro mudam ali em cima enquanto você ajusta.
16c. Role de volta ao topo: a curva volta ao tamanho normal com a linha do
     Analisador.

### Analisador nos efeitos

16d. Aba **Efeitos**: no topo há um ícone do analisador que abre a tela cheia.
16e. Abra **Reforço de graves**: no topo da janela há um mini analisador
     (antes/depois). Com o efeito ligado aparece o botão **Segure para ouvir
     sem este efeito**: segurando, ele fica laranja, o grave reforçado some
     (de ouvido e no desenho); soltando, volta. A chave do efeito não muda.
16f. Repita no **Clarity**, **Realce de diálogo** e **Otimização de
     alto-falante** (mini analisador) e no **Compressor**, **Limitador** e
     **Imagem estéreo** (barras de nível E/D e correlação no lugar do
     espectro). No Limitador, segurando, o pico na barra deve subir.
16g. Feche a janela segurando o botão (arraste para baixo): o efeito tem que
     voltar sozinho.
16h. Modo sessão (Spotify): o botão de segurar também funciona; o desenho
     fica vazio.

### Comparar A/B (aba EQ)

17. Abaixo da curva há o cartão **Comparar A/B**. Toque no ⓘ.
18. Com o EQ como você gosta (lado **A**), toque em **B**: o som não muda
    (B começa igual) e a frase diz "A e B iguais".
19. No B, mude bastante o EQ (outra curva, outro pré-amp). Alterne A e B:
    troca na hora, sem estalo, e a curva e os controles acompanham. Com o
    analisador ligado dá para ver a diferença.
20. Ligue um efeito (ex.: Graves) estando no B e volte para o A: o efeito
    continua ligado (o A/B só troca o EQ).
21. **Copiar A → B** (ou B → A) deixa os dois iguais.

### 24 dB/oitava (EQ paramétrico)

22. No paramétrico, escolha uma banda e mude o tipo para **Passa-alta**:
    aparece **Inclinação** com 12 e 24 dB/oitava. No Sino e nas prateleiras
    não aparece. Toque no ⓘ do tipo de filtro: explica a inclinação.
23. Passa-alta em 100 Hz: com **24 dB/oitava** a curva cai bem mais rápido
    abaixo de 100 Hz que com 12, e o grave some mais (sem mexer nos médios).
    O chip da banda mostra "·24". Mesmo teste com **Passa-baixa** em 5 kHz.
24. Suba o Q do corte de 24: aparece um pico no corte, como no de 12.
25. Salve um preset com o corte de 24, mude, aplique de novo: volta com 24.
    Exporte e importe o arquivo .resonare.json: continua 24.
26. **Spotify (modo sessão):** o corte de 24 também vale (na aproximação em
    faixas). O analisador fica sem desenho, como dito no ⓘ.

Log, se algo der errado:

```sh
adb logcat -d -s Resonare AndroidRuntime
```

## 17. EQ espacial: perto e longe por banda (app 0.18.0)

Segundo pacote inspirado no Spatial EQ: um efeito novo, **EQ espacial**, em
que cada banda tem ganho e **profundidade** (perto <-> longe). Só no modo
captura e em estéreo.

Preparação: instale o APK por cima, conecte o **fone** e ligue o **modo
captura**. Desligue o surround, a imagem estéreo e o crossfeed para ouvir só
o efeito novo. Use uma música que você conhece bem, com voz, e de
preferência uma gravação ao vivo também.

### Onde fica

1. Aba **Efeitos**, grupo **Espaço**: há a linha nova **EQ espacial** (entre
   Imagem estéreo e Surround), com o selo de captura. O contador do topo
   passa a contar 1 efeito a mais.
2. Toque no ⓘ: explica perto/longe, cita a inspiração na Riverflux, mostra
   ✓ modo captura e ✕ modo sessão.
3. Abra o efeito e ligue a chave. No topo da janela ficam as barras de nível
   E/D, a **correlação (C)** e o botão **Segure para ouvir sem este efeito**.

### Mapa

4. O mapa mostra a frequência na horizontal e a profundidade na vertical:
   **Longe** em cima (roxo), **Normal** na linha tracejada, **Perto** embaixo
   (ciano). Com música tocando, o espectro aparece fraco ao fundo.
5. Cada banda é um ponto numerado, com uma faixa clara mostrando a região
   que ela pega. Arraste um ponto para os lados (muda a frequência) e para
   cima/baixo (profundidade). O som muda enquanto você arrasta, sem estalo.
   O cartão da banda abre/realça ao tocar no ponto.
6. Arrastar fora dos pontos rola a janela normalmente (não mexe em nada).

### Prontos e sala

7. **Voz à frente:** a voz fica mais "na sua cara" e seca; pratos e ar vão
   um pouco para trás. Segure "ouvir sem" para comparar.
8. **Palco amplo:** grave firme no centro e médios/agudos se abrem para fora
   da cabeça. A correlação (C) deve cair um pouco em relação ao "ouvir sem".
9. **Ao vivo** (sala grande): som mais distante, com sala. Em gravação ao
   vivo fica natural; em estúdio fica com cara de show.
10. **Grave na cara** (sala pequena): grave mais presente e centrado.
11. **Sala do "longe":** troque Pequena, Média e Grande com uma banda bem
    longe (+100): pequena = perto e seco, grande = fundo e com eco. A troca
    não pode estalar nem cortar o som.

### Bandas

12. **Adicionar banda** (até 6): a banda nova aparece num lugar vazio do
    mapa, em Normal e 0 dB (não muda o som até você mexer).
13. Abra o cartão de uma banda: **Profundidade** (-100 a +100, "Perto 80",
    "Normal", "Longe 60"), **Ganho** (±12 dB, aparece também embaixo do
    ponto no mapa), **Frequência** e **Largura (Q)** (Q alto = faixa estreita
    no mapa). A chave da banda desliga só ela (ponto cinza).
14. Uma banda em **Longe 100** com Q baixo em 2 kHz: a região vai para trás
    e sai de dentro da cabeça. Em **Perto 100**: a mesma região fica seca e
    no meio (some o "espalhado" dos lados).
15. **Remover banda** tira o ponto do mapa.

### Junto com outros efeitos

16. Ligue o **Surround**: aparece um aviso na janela do EQ espacial; o que
    está longe vai ainda mais para o fundo. Nada pode estalar ou falhar.
17. Ligue tudo junto (EQ espacial com 6 bandas, surround, convolver,
    imagem estéreo) por alguns minutos: o som não pode falhar (picotar).

### Salvar e trocar

18. Feche e abra o app: bandas, sala e chave continuam.
19. Salve um preset com o EQ espacial, mude, aplique de novo: volta igual.
    Exporte e importe o .resonare.json: continua igual.
20. **Spotify (modo sessão):** o EQ espacial não toca (o aviso da janela diz
    isso). O resto continua como antes.
21. **Alto-falante do celular:** funciona, mas o efeito é bem menor (é feito
    para fone).

Log, se algo der errado:

```sh
adb logcat -d -s Resonare AndroidRuntime
```

Ao ligar o efeito deve aparecer `EQ espacial: sala medium (código 0)`.

## 18. Perfil por teste auditivo (app 0.19.0)

Último item da v2: um teste com bipes em cada ouvido que gera um **EQ para
cada ouvido**, reforçando só onde você ouve menos. Funciona nos modos
captura e sessão. Não é exame médico.

Preparação: instale o APK por cima, vá para um lugar **silencioso** e
conecte o **fone** que você usa (AilyBuds Pro; ANC ligado). Desligue Dolby
Atmos e Adapt Sound do sistema (Configurações > Sons e vibração > Qualidade
e efeitos de som). Deixe uma música tocando no Samsung Music ou no YouTube
para ver se o teste pausa a música.

### Onde fica

1. Aba **Saída**: logo abaixo da correção AutoEQ há o cartão novo **Perfil
   auditivo**, com ⓘ e o botão **Fazer o teste**.
2. Toque no ⓘ: diz que **não é exame médico**, explica a medida relativa e
   a intensidade, e mostra ✓ modo captura e ≈ modo sessão.
3. Com o som no **alto-falante do celular**, o botão fica desligado e aparece
   o aviso para conectar o fone.

### O teste

4. **Fazer o teste** abre a tela cheia com as instruções e o quadro **"Não é
   exame médico"** (tocar abre o texto completo). Se a correção AutoEQ
   estiver ligada, aparece o aviso de que os bipes já saem corrigidos.
5. **Começar**: a música pausa sozinha e o volume de mídia vai para 50%
   (olhe a barra de volume depois). Tocam 3 bipes **só no ouvido
   esquerdo**: responda **Esquerdo**. Teste também responder Direito, Nos
   dois e Não ouvi: cada um mostra uma dica. **Tocar de novo** repete.
6. Os bipes: em cada etapa aparece o ouvido e a frequência, o círculo acende
   enquanto toca ("Escute…") e só depois os botões **Ouvi** / **Não ouvi**
   liberam. Nenhum bipe pode estalar, nem ser alto ou desconfortável. Às
   vezes não toca nada de propósito (responda Não ouvi).
7. **Pausar** / **Continuar** no meio: repete a mesma etapa.
8. Mexa no **volume** do celular no meio do teste: aparece o aviso de que a
   frequência recomeçou, e o volume volta para 50%.
9. **Sair** no meio pede confirmação; ao sair, o volume volta ao seu e a
   música pode voltar a tocar.
10. Desconecte o fone Bluetooth no meio: o teste para com o aviso de que a
    saída mudou.
11. O teste inteiro leva uns 5 minutos (o esquerdo, depois o direito; 1 kHz
    é medido duas vezes em cada ouvido).

### Resultado

12. O gráfico **"Quanto você ouve menos"**: azul ✕ esquerdo, vermelho ○
    direito; 0 dB em cima = sem diferença, mais para baixo = ouve menos.
    Embaixo, a **compensação** (curva de EQ de cada ouvido).
13. **Intensidade** (padrão 50%) muda a curva de compensação na hora.
14. Avisos: se você disse "Ouvi" nas pausas sem bipe, se as duas medidas de
    1 kHz ficaram longe, se não ouviu nem no nível mais alto, ou, com
    diferença grande, a sugestão de procurar um especialista. Sem nada
    disso aparece "Respostas consistentes".
15. **Salvar e usar**: o volume volta ao seu, e o cartão mostra a data, o
    fone, a curva e a intensidade. O Início mostra "Perfil auditivo" no
    resumo.

### Som

16. **Modo captura**, música conhecida: ligue/desligue a chave do cartão.
    Com perda nos agudos, eles ficam mais presentes; o ouvido que ouve pior
    recebe mais. O volume geral cai um pouco (a pré-amplificação desce o
    mesmo tanto do maior reforço; o cartão mostra quanto). Trocar a
    intensidade não pode estalar.
17. **Spotify (modo sessão)**: a mesma coisa, com uma curva para cada
    ouvido. Se o Spotify perder o EQ depois de salvar o perfil, me mande o
    log.
18. Para conferir os lados: ponha a intensidade em 100% e use o **balanço**
    da aba Saída só num lado de cada vez; o lado com mais reforço deve soar
    mais brilhante.

### Saídas, presets e salvar

19. O perfil é da saída: troque para o alto-falante. Com "perfis por
    saída" ligado e o alto-falante já com ajustes próprios, o cartão fica
    sem perfil; se ele aparecer, vem o aviso de que no alto-falante o perfil
    fica parado (não muda o som). Volte ao fone: o perfil volta e vale de
    novo.
20. Aplique um preset, troque de perfil por conteúdo: o perfil auditivo
    continua. Exporte um preset: o arquivo não leva o perfil.
21. Feche e abra o app: perfil, chave e intensidade continuam.
22. **Refazer teste** troca o perfil ao salvar; **Apagar** pede confirmação.

Log, se algo der errado:

```sh
adb logcat -d -s Resonare AndroidRuntime
```

## 19. Janelas dos efeitos com altura fixa e lista sem ⓘ (app 0.19.1)

1. Aba **Efeitos**: as linhas não têm mais o ⓘ. O resumo de cada linha ganhou espaço
   (ex.: EQ dinâmico mostra "1 banda · Sibilância" inteiro).
2. **Segure** uma linha: a informação do efeito abre como antes. Tocar abre a janela de ajuste,
   e o ⓘ continua no cabeçalho dela.
3. Abra o **EQ dinâmico** e troque entre Equilibrado, Sibilância, Grave embolado e Volume baixo:
   a janela fica sempre na mesma altura. Com 3 bandas, as que não cabem aparecem rolando para baixo.
4. **Adicionar banda** e tirar uma banda também não mudam a altura.
5. Abra outros efeitos (Reforço de graves, Limitador, Surround) e, na aba **Saída**, Volume e
   Otimização: todas as janelas abrem na mesma altura, com uma faixa da lista à mostra em cima.
6. Arrastar a janela para baixo ainda fecha.
7. Janelas de informação: toque no ⓘ dentro do **EQ espacial** (texto longo). A janela para na
   mesma altura das janelas de efeito, sem subir até a barra de status; o resto do texto rola.
   Um ⓘ de texto curto (ex.: um item da aba Ajustes) abre só do tamanho do texto.
8. Aba **EQ** → lista de **Presets**: também para nessa altura quando há muitos presets.

## 20. Predefinições de EQ do app (app 0.20.0)

1. Aba **EQ** → toque no seletor **Preset**. A lista tem "Seus presets" em cima (com Salvar,
   Importar e Exportar) e, embaixo, "Do app · Gêneros" (Rock, Pop, R&B, Hip-hop, Eletrônica,
   Jazz, Clássica, Acústico) e "Do app · Ajustes rápidos" (Reforço vocal, Reforço de graves,
   Redução de graves, Reforço de agudos, Podcast, Volume baixo, Noturno). Cada uma tem uma linha
   dizendo como soa.
2. Com o gráfico em **10 bandas**, toque em **Rock**: as bandas mudam, a curva aparece no gráfico,
   o pré-amp desce (cerca de -4,5 dB) e a linha do Rock fica marcada com ✓. Feche a janela: o
   seletor mostra "Rock", e a aba **Início** também.
3. Troque para **31 bandas** e toque em **Rock** de novo: a curva tem o mesmo formato, só mais
   detalhada. Faça o mesmo com **5 (clássico)**: formato parecido, mais grosso (5 bandas não
   copiam tudo).
4. Ouça algumas com a mesma música (Rock, Hip-hop, Reforço vocal, Podcast, Noturno). Nenhuma deve
   estourar ou distorcer, mesmo as de reforço (o pré-amp abaixa para dar espaço). Elas soam um
   pouco mais baixas que o som plano: é esperado.
5. Ligue um efeito (ex.: **Reforço de graves** na aba Efeitos) e volte ao EQ: o preset do app
   continua "Rock" e o efeito continua ligado. Aplicar outra predefinição também **não** desliga
   o efeito, **não** mexe na correção AutoEQ, no perfil auditivo, no volume nem no balanço.
6. Mexa numa banda: o nome volta para "Som atual (não salvo)". Toque em **Salvar som atual**: o
   nome sugerido é "Meu Rock". Salve: ele aparece em "Seus presets".
7. Troque para **Paramétrico** e toque em **Reforço vocal**: entram 4 bandas (prateleira nos
   graves, dois sinos nos médios, prateleira nos agudos) que você pode arrastar no gráfico.
8. Feche e abra o app: a predefinição continua marcada.
9. Modo sessão (Spotify): aplique **Hip-hop** com o Spotify tocando: o som muda igual ao modo captura.
10. ⓘ do título **Presets**: o texto explica as predefinições do app.

## 21. Meus prontos dentro de cada efeito (app 0.21.0)

1. Aba **Efeitos** → abra o **Compressor**. Logo abaixo de Suave/Médio/Forte aparece a linha
   **Meus prontos** dizendo "Nenhum salvo ainda", com um botão de salvar (disquete) e uma seta.
   O ⓘ ao lado do título explica a função.
2. Escolha **Forte** e mude a divisão em **Ajustes avançados**. Toque no disquete: abre "Salvar
   pronto · Compressor" com o nome sugerido "Meu compressor 1". Troque para **Podcast** e salve.
   A linha passa a mostrar "**Podcast** · 1 salvo" (o nome em roxo).
3. Toque em **Médio**: a linha volta a mostrar só "1 salvo". Toque na linha: abre a lista na
   altura padrão das janelas. Toque em **Podcast**: o compressor volta ao Forte com a sua
   divisão, a linha ganha ✓ e o roxo. Arraste a janela para baixo para fechar.
4. **Só o efeito muda:** antes de usar o pronto, mexa no EQ e ligue o **Reforço de graves**.
   Usar **Podcast** muda só o compressor: EQ, graves, correção do fone e volume ficam iguais.
5. **A chave não muda:** desligue o Compressor e use **Podcast**: os ajustes entram, mas ele
   continua desligado. Ligue de novo e use outro pronto: continua ligado.
6. **Nome repetido:** salve de novo com o nome "podcast": o diálogo avisa "Já existe "Podcast":
   salvar vai substituir" e o botão vira **Substituir**. Não cria um segundo.
7. **Opções:** na lista, toque em **⋮** ao lado de um pronto (ou segure o pronto). Aparecem
   **Usar este pronto**, **Salvar ajustes atuais neste pronto**, **Renomear** e **Excluir**.
   Teste os quatro. Ao excluir, aparece embaixo "“Nome” excluído" com **Desfazer** por uns
   6 segundos; tocar em Desfazer traz o pronto de volta no mesmo lugar.
8. **Muitos prontos:** salve 7 prontos ou mais no mesmo efeito. A janela do efeito continua com
   uma linha só ("… · 7 salvos"). A lista ganha o campo **Buscar pelo nome** (busca sem acento:
   "audio" acha "Áudio livro") e rola dentro da janela; o botão **Salvar ajustes atuais como
   pronto** fica fixo embaixo.
9. **Cada efeito tem a sua lista:** abra o **Limitador** (não tem prontos de fábrica): a linha
   Meus prontos aparece no topo, vazia. Um pronto chamado "Podcast" pode existir no Limitador e
   no Compressor ao mesmo tempo. "Volume e balanço" não tem Meus prontos.
10. **Nome do pronto no resumo:** com Podcast em uso, a linha do Compressor na aba Efeitos mostra
    "3 bandas · Podcast" (em vez de "Personalizado") e o bloco do Início mostra "Podcast".
11. Feche e abra o app (ou instale o APK por cima): os prontos continuam lá.
12. Os presets da aba **EQ** não mudaram: continuam salvando o som inteiro.

## 22. Analisador e visualizador juntos: onda, barras, 3D e ponteiros (app 0.22.0)

Antes de tudo: ligue o **modo captura** (Ajustes) e toque uma música num app que não seja o Spotify
(YouTube, YouTube Music, Deezer...).

1. **Início:** abaixo da chave geral aparece o cartão **Analisador** com uma mini onda roxa e ciano
   se mexendo no ritmo da música. No cartão do preset, a curva do EQ agora tem o **espectro ao vivo**
   atrás dela (área ciano) e a marca "● espectro ao vivo" embaixo do nome do preset.
2. Toque no cartão **Analisador**. No topo aparecem **Medir (para ajustar)** e
   **Visualizar (para curtir)**. Em **Medir** estão Espectro, Cascata 3D e Espectrograma, iguais a
   antes (o ícone de tela cheia não aparece aqui).
3. Toque em **Visualizar** → **Onda**: o lado esquerdo em roxo, o direito em ciano, cada um com o
   nível em dB. A onda deve ficar razoavelmente "parada" na tela num som grave e constante, em vez
   de correr de lado. Teste **Juntas** e **Estéreo X-Y**: numa música bem mono o X-Y vira quase uma
   linha em pé; num som bem aberto, uma nuvem. Mexa em **Tempo na tela** (10 a 100 ms).
4. **Som: Antes / Depois do Resonare:** ligue um reforço de graves forte, mude para **Antes** e
   volte para **Depois do Resonare**: a onda e as barras mudam.
5. **Barras:** troque entre 24, 48 e 96 barras e entre Barras, Blocos e Linha. Com **Marcar os
   picos**, um tracinho fica no alto de cada barra e cai devagar. As frequências (30 a 10k) ficam
   embaixo.
6. **3D:** o campo de barras em perspectiva, com o som que passou indo para o fundo. Teste a câmera
   **De frente**, **De cima** e **Girando** (gira sozinha devagar). Arraste para girar e use a
   pinça para aproximar. Mexa na **Profundidade** (1 a 4 s). Diga se fica fluido no S25.
7. **Ponteiros:** dois VU (E e D) com a zona laranja no topo, barras de LED e embaixo Pico, Média
   (RMS) e Correlação. Teste **Ponteiros / Barras / Os dois**, a escala **VU** e **dB**, e
   **Segurar o pico**.
8. **Tela cheia:** em qualquer estilo de Visualizar, toque no ícone de expandir (ao lado de
   Pausar). Somem as barras do sistema e fica só o desenho. Tocar mostra/esconde os controles
   (eles somem sozinhos em ~3 s). Deslize para os lados para trocar o estilo (no 3D, use as
   setas, porque arrastar gira a câmera). Voltar (gesto ou seta) sai da tela cheia.
9. **Manter a tela ligada:** com a opção ligada, a tela não apaga com o analisador aberto. Desligue
   e confirme que ela apaga no tempo normal do aparelho.
10. **Pausar** congela o desenho em todos os estilos; **Continuar** volta.
11. **Sem som:** desligue o modo captura e abra o analisador: no lugar do desenho aparece
    "Sem som para desenhar" com o botão **Abrir Ajustes**, que fecha o analisador e vai para a aba
    Ajustes. No Início, o cartão diz "Precisa do modo captura" e a mini onda fica parada.
12. Feche e abra o app: o analisador volta no último estilo usado, e as opções de cada estilo
    continuam como você deixou.
13. **Bateria:** com o app em segundo plano ou a tela apagada, nada disso roda.

## 23. Tema Retrô: som automotivo dos anos 2000 (app 0.23.0)

1. **Início, textos mais curtos (vale para os dois temas):** o cartão **Analisador** mostra só o
   título e a mini onda (sem "Medir e visualizar ao vivo"). Com o modo captura desligado, ele ainda
   avisa "Precisa do modo captura". No cartão do preset, sumiu o texto "Abrir EQ": ficou só a seta,
   e tocar no cartão continua abrindo o EQ.
2. **Escolher o tema:** em **Ajustes**, a primeira seção agora é **Aparência › Tema** (mostra
   "Padrão"). Toque nela: abre a janela **Tema** com **Padrão** e **Retrô**, cada um com uma
   prévia nas próprias cores. Toque em **Retrô**: o app inteiro muda na hora, atrás da janela.
   Toque em **Pronto**.
3. **Cores e fontes:** fundo preto, tudo em ciano "fósforo". Os títulos grandes (Resonare,
   Ligado, Ajustes, Equalizador...) ficam em letras de pontos com um leve brilho; os textos ficam
   numa fonte mais estreita. A correção do fone, os "ok" e os picos ficam em âmbar.
4. **Barra de baixo:** vira um painel cromado com textos escuros; a aba ativa fica numa tecla
   preta com o ícone aceso.
5. **Início:** a chave geral vira um **botão giratório cromado** com o anel ciano aceso quando
   está ligado (desligado, o anel apaga). Sem o espectro ao vivo (por exemplo, modo captura
   desligado), a curva do preset vira um **display de blocos** com 10 colunas.
6. **EQ:** no modo Gráfico, cada banda vira uma **coluna de LEDs** que acende do 0 até o ganho, com
   um **botão cromado** de fader. Arrastar, tocar e tocar duas vezes (volta a 0) funcionam igual.
7. **Sliders** (pré-amp, efeitos, paramétrico): o botão vira uma pecinha cromada com borda ciana.
8. **Medidores** (redução do compressor, sinal da captura): viram barras de **segmentos**.
9. **Analisador › Visualizar › Barras › Blocos:** blocos ciano com os apagados aparecendo de
   leve, e os picos em âmbar.
10. Feche e abra o app (e instale o próximo APK por cima): o tema escolhido continua.
11. Volte para **Padrão** em Ajustes › Aparência › Tema: tudo volta como antes (fora os dois textos
    do item 1, que saíram nos dois temas).

## 24. Início personalizável e apagar presets (app 0.24.0)

1. **Entrar no modo de edição:** no Início, segure qualquer cartão (chave geral, Analisador,
   Preset, Perfil ou Efeitos) por meio segundo. O celular vibra, o título vira **Editar Início**
   e a barra de abas dá lugar a **Restaurar padrão** e **Pronto**. Segurar em cima de uma chave
   ou de um chip também entra no modo de edição, sem ligar/desligar nada. Um toque curto continua
   funcionando normal fora do modo de edição, e arrastar a tela continua rolando.
2. **Contornos:** todos os cartões ganham a alça **⠿** no topo. O **Analisador** e o **Preset**
   ficam com contorno aceso e um selo com o tamanho (Faixa, Médio...). Os outros ficam com
   contorno tracejado (só se movem).
3. **Mover:** arraste um cartão pela alça ⠿ (ou segure o cartão e arraste). Ele "levanta",
   um tracejado mostra onde vai cair e os outros abrem espaço quando ele passa do meio do
   vizinho. Solte para fixar. Teste levar o Preset para cima da chave geral e os Efeitos para o
   topo.
4. **Redimensionar:** a borda **acesa** (com seta) é para onde dá para aumentar; a **apagada**
   só diminui. Puxe a borda de baixo do Analisador (Faixa → **Grande**: o desenho fica grande);
   no Grande a borda de baixo apaga. Puxe a borda da direita para dentro (vira **Meia**: meia
   largura). Tocar na borda também troca o tamanho. No Preset: Médio → **Alto** (curva maior) e
   Meia.
5. **Lado a lado:** deixe o Analisador e o Preset em **Meia** e um logo depois do outro: os dois
   dividem a mesma linha, com a mesma altura.
6. **Cartão Analisador:** no modo de edição, toque no Analisador. Abre a janela **Cartão
   Analisador**: em **Mostrar**, troque entre Onda, Barras, Espectro, Cascata 3D, Espectrograma,
   Ponteiros, Nível e Só o nome (com música no modo captura, o cartão muda na hora, atrás da janela). **Som**: Depois do
   Resonare / Antes. **Tamanho**: Meia / Faixa / Grande. **Ao tocar, abre**: Onde parei / Medir /
   Visualizar (confira depois, fora da edição, tocando no cartão).
7. **Cartão Preset e curva:** toque no Preset no modo de edição. **Atrás da curva**: Espectro /
   Cascata 3D / Espectrograma / Nada (com música no modo captura, a cascata e o espectrograma
   correm atrás da curva). **O espectro mostra**: Antes / Depois / Os dois (na cascata e no
   espectrograma: Depois do Resonare / Antes). **Desenho da curva**: Linha /
   Blocos de LED (agora é essa opção que escolhe os blocos, nos dois temas). **Aviso**: Pisca e
   some / Sempre / Nunca. **Tamanho**: Meia / Médio / Alto.
8. **Pronto e Voltar:** toque em **Pronto** (ou no Voltar do celular) para sair. Feche e abra o
   app: ordem, tamanhos e escolhas continuam. **Restaurar padrão** pergunta antes e volta tudo ao
   Início de fábrica (o som não muda).
9. **"● espectro ao vivo":** com o modo captura ligado e música tocando, abra o Início: o ponto
   pulsa 3 vezes (cerca de 3 s) e o aviso some devagar, sem a curva pular. Vá para outra aba e
   volte, abra e feche o Analisador, ou saia do app e volte: ele aparece e pulsa de novo. No
   Retrô o ponto pisca (acende e apaga). Com **Sempre** ele fica parado; com **Nunca** não
   aparece.
10. **Apagar preset:** na aba **EQ**, abra a lista de presets. Segure um preset seu (ou toque no
    **⋮**): abrem as opções **Aplicar**, **Salvar som atual neste preset**, **Renomear**,
    **Exportar ou compartilhar** e **Apagar**. Toque em **Apagar**: ele some e aparece
    **"Nome" apagado · Desfazer** por 6 s. Toque em **Desfazer**: volta no mesmo lugar. O botão
    "Gerenciar" saiu. As predefinições do app (Rock, Pop...) não têm opções e não se apagam.
11. Repita os itens 2 a 7 no tema **Retrô** (Ajustes › Aparência › Tema).
12. **Apps na captura:** em **Ajustes › Modo captura**, toque em **Apps na captura**. Abre a
    janela com **Todos** / **Só estes** / **Menos estes**. Com a captura ligada e um app tocando,
    ele aparece em **Tocando agora** ("● tocando agora"; precisa da permissão DUMP). Spotify e
    Chrome ficam em **Não deixam capturar**, sem caixa de marcar.
13. **Só estes:** toque música em dois apps (ex.: YouTube Music e Samsung Music, ou um vídeo no
    YouTube). Marque só um deles: em cerca de meio segundo o outro passa a tocar sem efeito
    (sem eco nem som duplicado) e o marcado segue com o Resonare. Mexa no EQ para conferir.
    Desmarque tudo: aparece o aviso "Marque pelo menos um app". Volte para **Todos**: tudo
    passa pelo Resonare de novo, sem pedir a permissão "Iniciar gravação?".
14. **Menos estes:** marque um app (ex.: um jogo) e confira que só ele fica sem efeito. Troque
    entre Só estes e Menos estes: cada um guarda as próprias marcas. Feche e abra o app (e pare
    e inicie a captura): a escolha continua.
15. **Atalho no Início:** com a captura ligada, a chave geral mostra **Captura: todos os apps ›**
    (ou "só 2 apps", "menos Free Fire"...). Tocar abre a mesma janela. Com a captura parada, a
    linha some. No Retrô ela aparece em maiúsculas.

## 25. Prontos do app no EQ dinâmico e no EQ espacial (app 0.25.0)

Os dois efeitos só funcionam no **modo captura**, com música tocando (de preferência num fone).

1. **Linha "Prontos":** na aba **Efeitos**, abra o **EQ dinâmico**. Os botões "Pronto para" saíram;
   no lugar fica a linha **Prontos**, com o pronto em uso em roxo e "12 do app" (ou "12 do app,
   2 seus", se você já tinha prontos seus). O ⓘ ao lado explica a lista.
2. **Lista única:** toque na linha. Abre a janela **Prontos** na altura padrão, com a busca no
   topo, **SEUS** em cima (com ⋮) e os do app embaixo em **DO APP · CORRIGIR**, **DO APP · REALÇAR**
   e **DO APP · SITUAÇÕES**, cada um com uma frase de para que serve. Sem prontos seus, aparece o
   quadro tracejado "Os prontos que você salvar aparecem aqui em cima". Os do app não têm ⋮, e
   segurar não faz nada.
3. **Usar:** toque em **Fone cansativo**: ganha o ✓, as bandas da janela viram 3 (3,2 kHz,
   6,5 kHz e agudos de 10 kHz) e, com a música, o medidor de cada banda mexe. Teste também
   **Pratos e chimbal** numa música de rock, **Caixinha sem estourar** no alto-falante do celular
   bem alto, **Bumbo com pegada** numa eletrônica e **Filmes e séries** num vídeo.
4. **Seus têm prioridade:** com um pronto do app em uso, salve-o como seu (botão de salvar). Na
   lista, o ✓ passa para o seu e o do app fica sem ✓. Ajuste uma banda: nenhum fica com ✓ e o
   resumo na aba Efeitos volta a "Personalizado".
5. **Busca:** digite "fone": aparecem só os que têm "fone" no nome (dos seus e dos do app); o
   grupo SEUS some se nenhum seu bater. Digite algo que não existe: "Nenhum pronto com ... no nome".
6. **Resumo:** feche a janela. Na aba Efeitos e no bloco do Início, o EQ dinâmico mostra
   "3 bandas · Fone cansativo" (ou o nome do pronto em uso).
7. **EQ espacial:** abra o **EQ espacial** e repita 1 a 6. Grupos: **DO APP · MÚSICA** (Palco
   amplo, Ao vivo, Sala de concerto, Pista, Voz e violão, Grave na cara) e **DO APP · VOZ, FONE E
   FILMES** (Voz à frente, Fora da cabeça, Cinema, Sem eco). Ao usar um pronto, o mapa e a
   **Sala** mudam junto (ex.: Sala de concerto e Cinema = grande; Pista e Sem eco = pequena).
   Em **Fora da cabeça** (no fone), o som deve sair um pouco de dentro da cabeça; em **Sem eco**,
   ficar mais seco e mais no centro.
8. **Banda aberta:** no EQ espacial, abra a 4ª banda de "Sala de concerto" e troque para "Palco
   amplo" (3 bandas): a janela não trava e nenhuma banda fica aberta.
9. **Outros efeitos:** abra o Compressor ou o Grave: a linha continua **Meus prontos**, igual
   antes (só seus).
10. Feche e abra o app: o pronto em uso continua marcado. Repita 1 e 2 no tema **Retrô**.

## 26. Pacote Viper: válvula, extensão de espectro, compressor FET e reverb (app 0.26.0)

Os quatro só funcionam no **modo captura**, com música tocando (de preferência num fone).

1. **Lista:** na aba **Efeitos**, confira os novos lugares: em **Tom**, **Extensão de espectro** e
   **Simulador de válvula** depois do Clarity; em **Dinâmica**, o antigo "Compressor" agora se chama
   **Compressor multibanda** e logo depois vem o **Compressor FET**; em **Espaço**, a **Reverberação**
   depois do Convolver. Cada um com chave e resumo (ex.: "Quente · quente · calor 45%").
2. **Válvula:** abra o **Simulador de válvula** e ligue. Com música, o quadro **Harmônicos agora**
   mostra 2ª (oitava) a 5ª em dB. Suba o **Calor**: os harmônicos sobem e o som encorpa, mas o
   volume fica parecido (volume automático). Troque o **Caráter** para **Rasgado**: a 3ª e a 5ª
   sobem e o som fica áspero. **Mistura** em 0% = som original. Em **Avançado**, desligue
   **Volume automático**: mais calor agora também fica mais alto.
3. **Prontos da válvula:** a linha **Prontos** mostra "6 do app". Teste **Sutil**, **Rock com
   pegada** e **Clássico do Viper**: o ✓ acompanha e os controles mudam.
4. **Extensão de espectro:** ligue com uma música de streaming ou um MP3. Com **Começar em:
   Automático**, depois de 1 a 2 segundos o texto diz "Corte detectado em ~16 kHz" (ou parecido) e o
   gráfico **Agudos recriados agora** mostra a música (cinza) e os agudos recriados (roxo) a partir da
   linha "recria a partir de". Suba a **Intensidade** devagar: aparece mais "ar" nos pratos. Numa
   música sem corte (FLAC), o texto avisa que não achou corte. Troque para **Manual** e mude a
   frequência no **Avançado**: a linha do gráfico anda junto.
5. **Compressor FET:** ligue com uma música com bateria. O ponteiro **Redução de ganho** mexe com as
   batidas e mostra entrada e saída embaixo. Puxe **Compressão** para a esquerda: o ponteiro vai
   mais longe. Teste **Razão** 2:1 e 20:1, e **Tudo** (agressivo de propósito). **Mistura** em 50% =
   compressão paralela (mais pegada sem achatar). No **Avançado**, toque nos chips **Auto**:
   desligado, o controle acende e dá para ajustar; mexer num controle apagado desliga o Auto dele.
   Com o **Compressor multibanda** ligado junto, aparece o aviso de compressão em dobro.
6. **Reverberação:** ligue. O quadro **Como a sala soa** mostra o pré-atraso e a cauda; aumente o
   **Tamanho**: a cauda fica mais longa (o texto mostra os segundos). Teste os prontos **Quarto**,
   **Igreja**, **Placa vocal** e **Fora da cabeça** (no fone, o som sai um pouco de dentro da
   cabeça). Com o Convolver ou o Surround ligados e quantidade acima de 20%, aparece o aviso.
7. **Sem estalos:** com música tocando, ligue e desligue cada um dos quatro e mexa rápido nos
   controles: nada de estalo, chiado ou som sumindo.
8. **Importar do Viper:** em presets, importe um preset do ViPER4Android que tenha Tube, Spectrum
   Extension, Reverb ou FET ligados (serve o docs/exemplos/viper-pacote-exemplo.xml). No relatório, eles
   aparecem como ✓ (Tube, que vira "Clássico do Viper") ou ≈ (os outros três, com os números
   convertidos), e não mais como ✗ ignorados.
9. **Salvar e reabrir:** ajuste os quatro, feche e abra o app: tudo volta igual. Salve um pronto seu
   em cada um e veja que ele aparece em cima, em **SEUS**.
10. **Bateria e calor:** com os quatro ligados por uns 10 minutos, o som não falha e o celular não
    esquenta mais que o normal. Repita 2, 4 e 6 no tema **Retrô**.

## 27. Saturação na curva do EQ, gravador de fita e válvula Duplo (app 0.27.0)

Tudo isso só funciona no **modo captura**, com música tocando (de preferência num fone).

1. **Saturação numa banda:** na aba **EQ**, escolha **Paramétrico**. Toque na banda 1 (grave). Embaixo
   do Q aparece **Saturação**: suba para 50% e escolha **Fita**. Na curva aparece uma zona laranja no
   grave, tracinhos nos harmônicos (2x, 3x e 4x a frequência) e um anel no ponto da banda; o chip da
   banda ganha um ponto laranja. O grave fica mais encorpado e redondo, sem mudar o resto. Troque para
   **Válvula**: mais calor. Volte para 0%: a zona some. Funciona mesmo com o ganho da banda em 0 dB.
2. **Linha Saturação na curva:** logo abaixo do editor do paramétrico aparece a linha
   **Saturação na curva** com chave e resumo ("1 banda · dose 100%"). Desligue a chave: a zona laranja
   some e o som volta ao normal (a banda guarda os 50%). Ligue de novo.
3. **Janela:** toque na linha. O quadro **Harmônicos criados agora** mostra um medidor por banda com
   saturação, que mexe com a música. **Dose geral** em 150% satura mais tudo; em 0% desliga sem perder
   o que foi ajustado. **Mistura** em 0% = som original. **Compensar volume** desligado = a faixa
   saturada fica um pouco mais alta. No **Avançado**: **Qualidade 4x**, **Harmônicos** (pares ou
   ímpares) e **Saturar antes do ganho da banda**: com ele ligado, subir o ganho da banda não satura
   mais. O ⓘ explica tudo.
4. **Só no paramétrico:** volte para **Gráfico**: a linha some e a saturação para de tocar. Volte para o
   paramétrico: ela volta.
5. **Predefinições com saturação:** abra os presets (Meus presets) e desça até **Do app · Com
   saturação**: **Grave de fita**, **Voz quente**, **Analógico suave**, **Brilho de válvula** e
   **Lo-fi quente**. Estando no Gráfico, tocar numa delas troca para o **Paramétrico**, liga a saturação
   na curva e mostra as zonas laranja certas (ex.: Voz quente = válvula perto de 3 kHz). O ✓ acompanha;
   mexer na saturação de uma banda tira o ✓.
6. **Gravador de fita:** na aba **Efeitos**, em **Tom**, depois do Simulador de válvula, está o
   **Gravador de fita** (a contagem no topo agora é "de 19"). Ligue. O gráfico **Cor da fita** mostra o
   grave levemente inchado e o agudo caindo; troque a **Velocidade** (19, 38 e 76 cm/s): a curva muda
   (19 = grave mais gordo e agudo mais macio; 76 = mais aberta). O quadro **A fita agora** mostra
   **Compressão** e **Harmônicos** mexendo com a música; suba a **Saturação** e veja os dois subirem.
   No **Avançado**: **Grave**, **Agudo**, **Oscilação** (a afinação balança de leve), **Chiado** (só
   aparece com música tocando; em silêncio, nada) e **Volume automático**.
7. **Prontos da fita:** a linha **Prontos** mostra "6 do app". Teste **Cassete**, **Lo-fi** e
   **Cola da mix**: o ✓ acompanha e os controles mudam.
8. **Válvula Duplo:** abra o **Simulador de válvula**. O **Caráter** agora tem **Duplo**: escolha e
   aparecem **Densidade** e **Ar**. Mais densidade = mais cheio; mais ar = brilho suave nos agudos. A
   linha **Prontos** mostra "8 do app", com **Duplo suave** e **Estúdio quente** no grupo "Dois
   estágios".
9. **Sem estalos:** com música, ligue/desligue a saturação na curva, o gravador de fita e a válvula
   Duplo, e mexa rápido nos controles (inclusive a velocidade da fita): nada de estalo ou som sumindo.
10. **Salvar e reabrir:** ajuste tudo, salve um preset do EQ (Salvar som atual), feche e abra o app:
    a saturação de cada banda, a dose, a fita e a válvula voltam iguais. Aplique outro preset e volte
    ao seu: a saturação volta junto.
11. **Modo sessão (Spotify):** no Spotify a curva do EQ continua valendo, mas sem a saturação (a
    janela avisa). Nada quebra.
12. **Bateria e calor:** com saturação em 3 bandas (qualidade 4x) + fita + válvula Duplo por uns 10
    minutos, o som não falha e o celular não esquenta mais que o normal. Repita 1, 3 e 6 no tema
    **Retrô** (laranja mais vivo).

## 28. Verificador de combinações e assistente (app 0.28.0)

Os avisos olham o que está ligado agora. Com a captura parada, só contam os efeitos do modo sessão.
Ligue o **modo captura** com música tocando num fone para ver tudo.

1. **Aviso de agudos:** na aba **EQ**, escolha **Paramétrico** e suba a **Saturação** de uma banda de
   4 kHz ou mais (ex.: 50%). Na aba **Efeitos**, ligue o **EQ dinâmico** com o pronto **Fone cansativo**.
   No topo da aba aparece a faixa laranja **"1 combinação para revisar"** e um ponto laranja no ícone do
   EQ dinâmico.
2. **Janela Combinações:** toque na faixa. O cartão **Atenção · Agudos criados e cortados ao mesmo
   tempo** mostra os chips **Saturação na curva + EQ dinâmico** e o porquê. O ⓘ do topo mostra a ordem
   em que o som passa pelos efeitos.
3. **Resolver:** toque em **Resolver**. Aparecem 3 opções com o que muda (antes → depois); a primeira
   vem marcada como **Recomendado**. Segure **"Segure para ouvir com o ajuste escolhido"**: o som muda
   enquanto o dedo está no botão e volta ao soltar. Toque em **Aplicar**: o aviso some e aparece
   **"Resolvido: ... · Desfazer"**. Toque em **Desfazer**: a saturação volta e o aviso também.
4. **Linha dentro do efeito:** com o aviso de volta, abra o **EQ dinâmico**. Logo abaixo do título
   aparece **"Combina mal com Saturação na curva"** com **Resolver**; ele abre direto as opções. A mesma
   linha aparece na janela **Saturação na curva** (aba EQ).
5. **Ignorar:** na janela Combinações, toque em **Ignorar** num aviso: ele vai para **Ignoradas (1)**
   lá embaixo. Mude um dos efeitos citados (ex.: o limiar de uma banda do EQ dinâmico): o aviso volta.
   Em Ignoradas, **Mostrar** traz de volta na hora.
6. **Dica:** ligue o **Compressor FET** e o **Compressor multibanda**: aparece **Dica · Compressão em
   dobro** (verde-água, sem moldura laranja). Ligue também o **Volume uniforme**: vira "Compressão em
   triplo". Uma sugestão que só suaviza (ex.: "Deixar o FET em paralelo") também tira o aviso; ele só
   volta se você mexer em um dos efeitos de novo.
7. **Pouca folga:** volte para o **Gráfico**, suba várias bandas do grave para
   +9 dB e ligue o **Reforço de graves**. Aparece **Pouca folga antes do limitador**, com a sugestão de
   baixar o pré-amp. Com música alta, o cartão mostra a barra **"Agora · limitador segura −N dB"**.
8. **Os avisos antigos sumiram:** os textos soltos que existiam dentro das janelas (grave psicoacústico
   com reforço, surround com crossfeed, FET com multibanda, reverb com convolver etc.) viraram estas
   linhas novas. Confira no **Grave psicoacústico** com o **Reforço de graves** ligado.
9. **Modo sessão:** pare a captura e deixe ligado algum efeito "só captura" (ex.: Reverberação). A
   janela Combinações mostra **Dica · Efeitos parados no Spotify** (sem botão Resolver).
10. **Desligar os avisos:** em **Ajustes › Combinações**, desligue **Avisar sobre combinações**: a faixa
    e os pontos somem. Tocar na linha abre a janela mesmo assim. Ligue de novo. Feche e abra o app:
    a chave e os ignorados continuam como estavam.
11. **Assistente:** na aba **Efeitos**, toque em **Assistente** (no topo, ao lado do analisador; o
    "N de 19 ligados" passou para baixo do título). Escolha **Filme à noite**, **Fone**, **Médio** e
    toque em **Montar os efeitos**. O plano mostra **"Combinações conferidas: nada brigando"**, o que
    vai ligar (Realce de diálogo, EQ dinâmico Noturno, Volume uniforme, Surround Leve) e, se estiverem
    ligados, o que vai desligar (Reverberação, Compressor FET), cada um com o porquê. Desligue a chave do
    Surround e toque em **Aplicar**.
12. **Depois de aplicar:** aparece **"Pronto: Filme à noite"** com a lista do que mudou (sem o
    Surround). Segure **"Segure para ouvir como estava antes"**: volta o som anterior enquanto segura.
    **Salvar como preset** abre o nome "Filme à noite"; salve e confira em Meus presets. **Desfazer**
    volta tudo e mostra o plano de novo. O EQ, a correção do fone e o perfil auditivo não mudam.
13. **Outros objetivos:** teste **Mais grave no fone** (Forte liga a fita "Grave gordo" e o limitador) e
    **Grave no alto-falante sem estourar** com **Alto-falante** (liga a otimização com grave virtual).
    Com tudo ligado de propósito antes, o plano desliga o que brigaria e o verificador não acusa nada
    depois de aplicar.
14. **Tema Retrô:** troque para o Retrô e repita os passos 2, 3 e 11: faixa, cartões, opções e
    assistente nas cores do tema.

## O que me mandar de volta

- Modelo do celular e versão do Android.
- Modo sessão: o Spotify apareceu? O EQ mudou o som?
- Graves e limitador: qual frequência/ganho ficou bom no fone e no
  alto-falante? O dinâmico ajudou no alto-falante? O maximizador estourou ou
  estalou em algum momento?
- Compressor, nivelador e crossfeed: qual preset do compressor ficou melhor
  no alto-falante e no fone? O nivelador igualou o volume entre músicas? O
  crossfeed ficou agradável no fone (e com qual preset)? Algum estalo?
- Ajustes salvos, presets e perfis: algo voltou ao padrão sozinho? A troca
  de perfil ao conectar o Bluetooth demorou ou errou de saída? Estalou?
- Clarity, alto-falante, volume e balanço: qual modo e ganho do Clarity
  ficaram bons no fone? Qual corte ficou melhor no alto-falante do S25? O
  grave virtual ajudou ou soou estranho? Algum estalo ao trocar?
- Perfis por conteúdo: quais perfis prontos ficaram bons? A troca automática
  acertou o app (Spotify, YouTube, jogo)? Demorou demais ou trocou com
  notificação?
- Convolver: estalou ao ligar, desligar ou trocar de IR? Alguma IR deu erro
  ao importar (qual)? IR longa falhou o som ou esquentou?
- Predefinições do app: quais ficaram boas e quais ficaram fracas ou
  exageradas (no fone e no alto-falante)? Falta alguma que você usava?
- Importar/exportar: algum arquivo seu do Viper deu erro ou ficou com som
  muito diferente do Viper? Se sim, me mande o arquivo (.xml/.json).
- Perfil auditivo: o teste ficou confortável (nenhum bipe alto ou
  estalando)? Quanto tempo levou? O resultado combinou com o que você
  sente (um ouvido pior, agudos)? Qual intensidade ficou melhor?
- Tema Retrô: algum texto ficou difícil de ler, cortado ou apertado? Alguma tela ficou com
  cor estranha (roxo sobrando, branco demais)?
- Analisador: o desenho ajudou a ajustar? A escala ficou boa (nem tudo
  colado no fundo, nem estourando no topo)? Qual visualização você mais usou?
  Pesou, travou ou esquentou?
- Modo captura: a barra de sinal mexeu? O EQ mudou o som? Ouviu som duplicado,
  falhas, estalos ou atraso perceptível (por exemplo, em vídeo do YouTube o som
  atrasado em relação à imagem)?
- Se algo der erro, a mensagem que aparece na tela. Se puder, o log:

  ```sh
  adb logcat -s Resonare
  ```

## Se o som sumir

Se um app ficar mudo com a captura ligada, é porque ele foi silenciado mas não
deixa capturar. Desligue **Silenciar o som original** (ou pare a captura) e me
diga qual app foi, para entrar na lista de exceções.
