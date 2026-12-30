# VibeBox

Музыкальный плеер для Android и Windows: музыка с YouTube без рекламы, скачивание для прослушивания без интернета, русский и английский язык.

A music player for Android and Windows: YouTube music without ads, offline downloads, Russian and English.

## Скачать / Download

[Последняя версия / Latest release](https://github.com/Dadashev3d/VibeBox/releases/latest), файл `VibeBox.apk` для телефона и телевизора (Android TV, Google TV, TV Box) или `VibeBox-Setup.exe` для компьютера (Windows 10 и 11, 64 бита). Установленное приложение само находит новые версии на этой странице и сверяет контрольную сумму, на телефоне ещё и подпись.

На компьютере: запустите `VibeBox-Setup.exe`, права администратора не нужны. Файл `VibeBox-Windows.zip` нужен программе, чтобы обновлять себя, ещё его можно распаковать в любую папку и запускать без установки. Программа не подписана, поэтому Windows может спросить, запускать ли её.

On Windows, run `VibeBox-Setup.exe`; no administrator rights are needed. `VibeBox-Windows.zip` is what the program updates itself from, and it also works without installation: unpack it anywhere and run `VibeBox.exe`. The program is not code signed.

## Основано на Metrolist / Based on Metrolist

VibeBox is a modified version of [Metrolist](https://github.com/MetrolistGroup/Metrolist) 14.2.0 by MetrolistGroup and contributors, commit `837bf3e981fe672fa0f6a0a839017936b5235d6e`. VibeBox is not made, endorsed or supported by MetrolistGroup: please do not report VibeBox problems to them.

Changes made to the original, 19 to 31 December 2026:

- new name, icon, application ID, fonts and colours;
- redesigned sign-in, home, player, mini player, search, library, playlist, album, account and offline screens;
- downloads: automatic download of liked songs, Wi-Fi only mode, offline screen;
- languages reduced to Russian and English, language choice on the first screen;
- crash log upload and the Sentry reports are not part of the VibeBox build;
- Windows version: new name, icon, menu, home screen and player bar, in-app updates from this repository with their own update window (animated sound wave);
- home screen widgets for Android (player, strip, cover, quick buttons) and a small player on the Windows taskbar;
- Windows: when YouTube rejects the video stream of a song, playback continues with audio only;
- Windows: quick first start, updates download only the changed files (`VibeBox-Windows.json` of a release lists them), one taskbar button less while the small player is shown;
- phone: holding the next or previous button winds the song;
- shared links lead to a page where one chooses VibeBox or YouTube (`packaging/page`), both apps open `vibebox://` links (on Windows also in the form with a slash that Windows makes of them); on Android a song opened by a link no longer brings up the "Continue playback?" question;
- played songs and pictures are no longer kept on the device, only manual downloads and their covers are; caches of earlier versions are deleted at start;
- Windows: the small player also docks to the left, right and top edge, double click opens the program, minimising the window shows it in place at once;
- each Android widget has its own colour and transparency;
- Android TV: own banner, layout fixes, TV boxes without the TV flag are recognised;
- Android TV: sign in from a phone that is already signed in (QR code or address and six digits), encrypted and only inside the home network; the Windows app can also pass its sign-in to the TV;
- Android TV: rows follow the remote's focus, dark splash screen, songs likely to be played next are looked up in advance (nothing is stored on the device);
- Android TV: an album opens at its first song;
- Windows: splash window and faster start, the Linux-only Matugen setting is hidden;
- all platforms: animated start picture with an equalizer (`packaging/windows/splash.py`, `packaging/android/splash.py`);
- installer for Windows (`packaging/windows`);
- updates come from this repository; nightly, root and Shizuku update options removed;
- about page rewritten and extended (what the program is, how it works, who develops it), opened from the profile menu and the settings;
- the original name and logo are no longer shown in the app screens, alternate launcher icons are not offered.

Not affiliated with Google or YouTube. Using an unofficial client may violate the YouTube Terms of Service; you use it at your own risk.

## Сборка / Build

JDK 25 and the Android SDK are required.

```
./gradlew :androidApp:assembleFossRelease
./gradlew :desktopApp:assembleWindowsRelease
```

The APK is unsigned; sign it with your own key. The Windows ZIP is written to `dist` and has to be built on Windows. `packaging/windows/filelist.py` writes the list of its files for the updates. The installer is made from the unpacked ZIP with Inno Setup 6, see `packaging/windows/VibeBox.iss`. The iOS code from Metrolist is kept unchanged except for shared files and is not built for VibeBox.

## Лицензия / License

[GPL-3.0](LICENSE), the same as Metrolist. Font: Onest, SIL Open Font License 1.1 ([text](licenses/Onest-OFL.txt)). Photos: Unsplash.
