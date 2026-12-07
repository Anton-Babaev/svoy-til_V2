# Сборка Android-клиента «Свой тыл» v2

Стек: Gradle 8.9 · AGP 8.5.2 · Kotlin 2.1.0 · Compose (M3) · Hilt 2.52 · KSP 2.1.0-1.0.29 ·
compileSdk 35 · minSdk 29 · targetSdk 35 · JDK 17.

## Предусловия

- JDK 17.
- Android SDK: platform `android-35`, build-tools `35.x` (Android Studio или `sdkmanager`).

## Шаг 1. Gradle wrapper (один раз)

В проекте нет `gradle-wrapper.jar` (бинарь, намеренно не коммитился). Сгенерируйте его:

```bash
cd android
gradle wrapper --gradle-version 8.9
# либо откройте проект в Android Studio — она создаст wrapper автоматически
```

## Шаг 2. Конфигурация

- `android/local.properties`: `sdk.dir=C\:\\Users\\<you>\\AppData\\Local\\Android\\Sdk`
- `android/gradle.properties` (или env/CI-переменные):
  - `SVOTIL_API_BASE_URL` — адрес backend, напр. `https://api.svoy-til.ru`
  - `SVOTIL_API_HOST` — хост для cert pinning
  - `SVOTIL_CERT_PIN_SHA256` — SHA-256 сертификата (если пусто — pinning отключён, только для локальной сборки)

Значения читаются в `BuildConfig` (без хардкода IP в коде).

## Шаг 3. Сборка

```bash
cd android
./gradlew assembleDebug          # отладочный APK
./gradlew assembleRelease         # релизный (требует подпись)
```

APK: `app/build/outputs/apk/{debug,release}/`.

## Подпись release

```bash
keytool -genkey -v -keystore svoytil-release.keystore -alias svoytil -keyalg RSA -validity 10000
```

В `app/build.gradle.kts` добавить блок `signingConfigs { release { ... } }`, читающий свойства
`ORG_GRADLE_PROJECT_RELEASE_STORE_FILE` / `_STORE_PASSWORD` / `_KEY_ALIAS` / `_KEY_PASSWORD`
(контракт с `.github/workflows/ci.yml`).

## Известные «подводные камни» (проверить при первой сборке)

- **Версии Hilt/KSP**: Kotlin 2.1.0 + KSP 2.1.0-1.0.29 + Hilt 2.52; при ошибке резолва поднять Hilt до 2.53+ / уточнить пару KSP.
- **Vosk**: `com.alphacephei:vosk-android:0.3.47` — Maven Central + запасной репозиторий `https://alphacephei.com/maven/` (уже в `settings.gradle.kts`).
- **Wake word в фоне**: запуск FGS-microphone из `BOOT_COMPLETED` на Android 12+ ограничен — проверить на реальных устройствах OEM, при необходимости — запрос exemption батареи.

## TODO-каркасы (следующие инкременты, не блокируют сборку)

- BiometricPrompt для секретов/документов, обрезка фото контакта, multipart-загрузка файлов/аудио, полная сетка месяца календаря.
- Argon2id + wrappedKey (обёртывание DEK) в `CryptoManager`.
