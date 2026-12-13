# Resonare

Equalizador de áudio completo para **Android (sem root)** e **Windows**, com EQ paramétrico,
graves, surround e perfis. Inspirado no Dolby Atmos e no Viper4Android.

> Status: esqueleto inicial. Só o EQ paramétrico básico existe no núcleo; o resto está planejado.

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
