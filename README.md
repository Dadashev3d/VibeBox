# VibeBox

Музыкальный плеер для Android: музыка с YouTube без рекламы, скачивание для прослушивания без интернета, русский и английский язык.

A music player for Android: YouTube music without ads, offline downloads, Russian and English.

## Скачать / Download

[Последняя версия / Latest release](https://github.com/Dadashev3d/VibeBox/releases/latest), файл `VibeBox.apk`. Установленное приложение само находит новые версии на этой странице, сверяет контрольную сумму и подпись.

## Основано на Metrolist / Based on Metrolist

VibeBox is a modified version of [Metrolist](https://github.com/MetrolistGroup/Metrolist) 14.2.0 by MetrolistGroup and contributors, commit `837bf3e981fe672fa0f6a0a839017936b5235d6e`. VibeBox is not made, endorsed or supported by MetrolistGroup: please do not report VibeBox problems to them.

Changes made to the original, 19 December 2026:

- new name, icon, application ID, fonts and colours;
- redesigned sign-in, home, player, mini player, search, library, playlist, album, account and offline screens;
- downloads: automatic download of liked songs, Wi-Fi only mode, offline screen;
- languages reduced to Russian and English, language choice on the first screen;
- crash log upload and the Sentry reports are not part of the VibeBox build;
- updates come from this repository; nightly, root and Shizuku update options removed.

Not affiliated with Google or YouTube. Using an unofficial client may violate the YouTube Terms of Service; you use it at your own risk.

## Сборка / Build

JDK 25 and the Android SDK are required.

```
./gradlew :androidApp:assembleFossRelease
```

The APK is unsigned; sign it with your own key. The desktop and iOS code from Metrolist is kept unchanged except for shared files and is not built for VibeBox.

## Лицензия / License

[GPL-3.0](LICENSE), the same as Metrolist. Font: Onest, SIL Open Font License 1.1 ([text](licenses/Onest-OFL.txt)). Photos: Unsplash.
