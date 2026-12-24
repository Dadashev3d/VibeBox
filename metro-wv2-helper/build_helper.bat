@echo off
setlocal enabledelayedexpansion

echo [1/3] Cleaning previous builds...
if exist bin rmdir /s /q bin
if exist obj rmdir /s /q obj

echo [2/3] Building Metro WebView2 Helper (.NET Framework, a part of Windows)...
dotnet build metro-wv2-helper.csproj -c Release -p:DebugType=None -p:DebugSymbols=false -o bin\out

if %errorlevel% neq 0 (
    echo.
    echo ERROR: Build failed!
    exit /b %errorlevel%
)

echo [3/3] Deploying to Desktop App resources...
set DEST=..\desktopApp\src\desktopMain\resources\windows
if not exist "%DEST%" mkdir "%DEST%"

for %%f in (metro-wv2-helper.exe Microsoft.Web.WebView2.Core.dll Microsoft.Web.WebView2.WinForms.dll WebView2Loader.dll) do copy /Y "bin\out\%%f" "%DEST%\"

echo.
echo SUCCESS: Helper and its three libraries deployed to %DEST%
pause
