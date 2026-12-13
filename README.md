# Resonare

Equalizador de áudio completo para **Android (sem root)** e **Windows**, com EQ paramétrico,
graves, surround e perfis. Inspirado no Dolby Atmos e no Viper4Android.

> Status: protótipo. Núcleo com EQ gráfico (até 31 bandas) e paramétrico (até 16 bandas), mais correção de fone pelo AutoEQ (6.000+ modelos embutidos, sem internet); no Android, modo sessão e modo captura funcionando em versão mínima. Como testar: [docs/TESTE-ANDROID.md](docs/TESTE-ANDROID.md).

## Estrutura

```
core/       Núcleo DSP em C++17 (CMake), compartilhado pelas duas plataformas
android/    App Android em Kotlin + Jetpack Compose, usa o núcleo via JNI
windows/    DLL do APO (Audio Processing Object) e, depois, o app de controle
docs/       Arquitetura e decisões técnicas
```

As escolhas técnicas e o que ainda é provisório estão em [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Como compilar

### Núcleo (qualquer sistema)

```sh
cmake -S core -B build/core -DCMAKE_BUILD_TYPE=Release
cmake --build build/core --config Release
ctest --test-dir build/core -C Release --output-on-failure
```

### Android

Requer Android Studio recente (JDK 17, Android SDK 36 e NDK). Abra a pasta `android/`
no Android Studio, ou rode:

```sh
cd android
./gradlew assembleDebug
```

### Windows

Requer Visual Studio 2022 ou mais novo, com a carga "Desenvolvimento para desktop com C++".

```sh
cmake -S windows -B build/windows
cmake --build build/windows --config Release
```

## Licença

Ainda não definida.

### Dados de terceiros

- Correções de fone: [AutoEq](https://github.com/jaakkopasanen/AutoEq), de Jaakko Pasanen,
  licença MIT (aviso completo em `android/app/src/main/assets/autoeq/LICENSE-AutoEq.txt`).
  As medições são de quem aparece em cada fone (oratory1990, crinacle, Rtings e outros).
  Para atualizar o banco: `tools/autoeq/gerar_banco.py`.
- HRTF genérica do surround virtual: MIT KEMAR (`android/app/src/main/assets/hrtf/mit_kemar.sofa`),
  medida por Bill Gardner e Keith Martin no MIT Media Lab. Uso livre, com citação dos autores.
- Leitura de arquivos SOFA: [libmysofa](https://github.com/hoene/libmysofa), de Christian Hoene
  e colaboradores, licença BSD de 3 cláusulas (cópia mínima em `third_party/libmysofa/`).
