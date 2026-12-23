; VibeBox installer for Windows (Inno Setup 6). GPL-3.0.
; The window is drawn by screens.py; the standard wizard works behind it, moved out of sight.
; ISCC /DVersion=14.2.10 /DSource=<folder with VibeBox.exe, app, runtime> /DUi=<screens.py output> /DOut=<folder> VibeBox.iss
; Installs for the current user, no administrator rights: the program updates itself in its own folder.

[Setup]
AppId={{6E0B1D7C-3C7B-4E1B-9F0E-5B1B7C2A9D14}
AppName=VibeBox
AppVersion={#Version}
AppVerName=VibeBox
AppPublisher=VibeBox
AppPublisherURL=https://github.com/Dadashev3d/VibeBox
VersionInfoVersion={#Version}
VersionInfoDescription=VibeBox Setup
VersionInfoProductName=VibeBox
VersionInfoCopyright=GPL-3.0, based on Metrolist (C) 2026 Metrolist Project
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.14393
DefaultDirName={code:DefaultFolder}
DisableDirPage=no
DirExistsWarning=no
DisableProgramGroupPage=yes
DisableReadyPage=yes
; Windows cannot close VibeBox on request (it is a Java window), the script below does it.
CloseApplications=no
OutputDir={#Out}
OutputBaseFilename=VibeBox-Setup
SetupIconFile=..\..\desktopApp\src\desktopMain\resources\logo.ico
UninstallDisplayIcon={app}\VibeBox.exe
UninstallDisplayName=VibeBox
ShowLanguageDialog=auto
WizardStyle=modern dark
WizardBackColor=#0E1C22
WizardSmallImageFile=..\..\shared\src\commonMain\composeResources\drawable\vibebox_logo.png
#ifdef Fast
Compression=lzma2/fast
#else
Compression=lzma2/max
#endif
SolidCompression=yes
LZMAUseSeparateProcess=yes
LZMANumBlockThreads=4

[Languages]
Name: "ru"; MessagesFile: "compiler:Languages\Russian.isl"
Name: "en"; MessagesFile: "compiler:Default.isl"

[CustomMessages]
ru.Newer=В этой папке уже стоит более новая версия VibeBox (%1). Установка старой версии поверх неё отменена.
en.Newer=This folder already has a newer VibeBox (%1). The older version was not installed over it.
ru.Foreign=В этой папке лежат чужие папки «app» или «runtime». Выберите другую папку.
en.Foreign=This folder has "app" or "runtime" folders of something else. Choose another folder.
ru.Running=VibeBox сейчас открыт. Закройте его и попробуйте ещё раз.
en.Running=VibeBox is open. Close it and try again.

[InstallDelete]
; Files of an older version must not stay next to the new ones.
Type: filesandordirs; Name: "{app}\app"; Check: HasProgram
Type: filesandordirs; Name: "{app}\runtime"; Check: HasProgram

[Files]
Source: "{#Ui}\*"; Flags: dontcopy
Source: "{#Source}\VibeBox.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#Source}\app\*"; DestDir: "{app}\app"; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "{#Source}\runtime\*"; DestDir: "{app}\runtime"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\VibeBox"; Filename: "{app}\VibeBox.exe"; WorkingDir: "{app}"
Name: "{autodesktop}\VibeBox"; Filename: "{app}\VibeBox.exe"; WorkingDir: "{app}"; Check: WantsDesktopIcon

[Registry]
; The page behind a shared link opens the song here. The program writes the same keys at every start.
Root: HKCU; Subkey: "Software\Classes\vibebox"; ValueType: string; ValueData: "VibeBox"; Flags: uninsdeletekey
Root: HKCU; Subkey: "Software\Classes\vibebox"; ValueType: string; ValueName: "URL Protocol"; ValueData: ""
Root: HKCU; Subkey: "Software\Classes\vibebox\DefaultIcon"; ValueType: string; ValueData: """{app}\VibeBox.exe"",0"
Root: HKCU; Subkey: "Software\Classes\vibebox\shell\open\command"; ValueType: string; ValueData: """{app}\VibeBox.exe"" ""%1"""

[Run]
Filename: "{app}\VibeBox.exe"; WorkingDir: "{app}"; Description: "{cm:LaunchProgram,VibeBox}"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
; The program replaces these three itself when it updates. Music and settings are in the user folder and stay.
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"
Type: files; Name: "{app}\VibeBox.exe"
Type: filesandordirs; Name: "{app}\.vibebox-update"
Type: dirifempty; Name: "{app}"

[Code]
const
  // The same rectangles are in screens.py, in pixels of a 100% display.
  WinWidth = 760; WinHeight = 440;
  TogX = 264; TogY = 224; TogW = 448; TogH = 48;
  ChangeX = 596; ChangeY = 164; ChangeW = 112; ChangeH = 48;
  WaveX = 52; WaveY = 328; WaveW = 440; WaveH = 64;
  MainX = 520; SecondX = 312; ButtonY = 328; ButtonW = 192; ButtonH = 64;
  CloseX = 700; CloseY = 16; CloseS = 44;

type
  TScreenPoint = record X, Y: Integer; end;

var
  Had, WantsIcon, InTick: Boolean;
  Closing: Integer;
  Refusal, State, HotName, ShownPath: String;
  Scale, WaveShown, WaveTarget: Integer;
  Timer: LongWord;
  Back, Tog, Wave, Hot: TBitmapImage;
  Path, HitTog, HitChange, HitMain, HitSecond, HitClose: TLabel;

function GetDpiForWindow(Wnd: HWND): Integer; external 'GetDpiForWindow@user32.dll stdcall';
function SetTimer(Wnd, Id, Elapse: LongWord; Proc: LongWord): LongWord; external 'SetTimer@user32.dll stdcall';
function KillTimer(Wnd, Id: LongWord): Boolean; external 'KillTimer@user32.dll stdcall';
function GetCursorPos(var P: TScreenPoint): Boolean; external 'GetCursorPos@user32.dll stdcall';
function WindowFromPoint(X, Y: Integer): HWND; external 'WindowFromPoint@user32.dll stdcall';
function GetAsyncKeyState(Key: Integer): SmallInt; external 'GetAsyncKeyState@user32.dll stdcall';
function ReleaseCapture: Boolean; external 'ReleaseCapture@user32.dll stdcall';
function FindWindowEx(Parent, After: HWND; ClassName: String; Title: LongWord): HWND; external 'FindWindowExW@user32.dll stdcall';
function GetWindowThreadProcessId(Wnd: HWND; var Id: LongWord): LongWord; external 'GetWindowThreadProcessId@user32.dll stdcall';
function OpenProcess(Access: LongWord; Inherit: Boolean; Id: LongWord): HWND; external 'OpenProcess@kernel32.dll stdcall';
function QueryFullProcessImageName(Process: HWND; Flags: LongWord; Name: String; var Size: Integer): Boolean; external 'QueryFullProcessImageNameW@kernel32.dll stdcall';
function CloseHandle(Handle: HWND): Boolean; external 'CloseHandle@kernel32.dll stdcall';
function UpdateWindow(Wnd: HWND): Boolean; external 'UpdateWindow@user32.dll stdcall';
#ifdef Fast
// Trial builds take the pointer from the test, so that the real mouse is left alone.
function GetProp(Wnd: HWND; Name: String): Integer; external 'GetPropW@user32.dll stdcall';
#endif
function DwmSetWindowAttribute(Wnd: HWND; Attribute: Integer; var Value: Integer; Size: Integer): Integer; external 'DwmSetWindowAttribute@dwmapi.dll stdcall delayload';
function AddFontResourceEx(Name: String; Flags, Reserved: LongWord): Integer; external 'AddFontResourceExW@gdi32.dll stdcall';

// The archive was usually unpacked to Documents\VibeBox: install over it instead of making a second copy.
function DefaultFolder(Param: String): String;
begin
  Result := ExpandConstant('{userdocs}\VibeBox');
  if not FileExists(Result + '\VibeBox.exe') then
    Result := ExpandConstant('{autopf}\VibeBox');
end;

function HasProgram: Boolean;
begin
  Result := Had;
end;

function WantsDesktopIcon: Boolean;
begin
  Result := WantsIcon;
end;

function IsOpen(Exe: String): Boolean;
var
  F: TFileStream;
begin
  Result := False;
  if FileExists(Exe) then
  try
    F := TFileStream.Create(Exe, fmOpenReadWrite or fmShareExclusive);
    F.Free;
  except
    Result := True;
  end;
end;

// The same as the close button of the program, and only for the copy in this folder.
procedure AskToClose(Exe: String);
var
  Wnd, Process: HWND;
  Id: LongWord;
  Size: Integer;
  Name: String;
begin
  Wnd := FindWindowEx(0, 0, 'SunAwtFrame', 0);
  while Wnd <> 0 do
  begin
    GetWindowThreadProcessId(Wnd, Id);
    Process := OpenProcess($1000, False, Id);
    if Process <> 0 then
    begin
      Size := 1000;
      Name := StringOfChar(' ', Size);
      if QueryFullProcessImageName(Process, 0, Name, Size) and (CompareText(Copy(Name, 1, Size), Exe) = 0) then
        PostMessage(Wnd, $10, 0, 0);
      CloseHandle(Process);
    end;
    Wnd := FindWindowEx(0, Wnd, 'SunAwtFrame', 0);
  end;
end;

function ChosenExe: String;
begin
  Result := AddBackslash(WizardDirValue) + 'VibeBox.exe';
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  Exe, Text: String;
  Old, New: Int64;
begin
  Result := '';
  Refusal := '';
  Exe := ExpandConstant('{app}\VibeBox.exe');
  Had := FileExists(Exe) and FileExists(ExpandConstant('{app}\app\VibeBox.cfg'));
  // These two names belong to the program and are removed with it, so never share them with something else.
  if not Had and (DirExists(ExpandConstant('{app}\app')) or DirExists(ExpandConstant('{app}\runtime'))) then
  begin
    Refusal := 'foreign';
    Result := CustomMessage('Foreign');
  end;
  if Had and GetPackedVersion(Exe, Old) and StrToVersion('{#Version}', New) and (ComparePackedVersion(Old, New) > 0) then
  begin
    GetVersionNumbersString(Exe, Text);
    Refusal := 'newer';
    Result := FmtMessage(CustomMessage('Newer'), [Text]);
  end;
  if (Result = '') and WizardSilent and IsOpen(Exe) then
    Result := CustomMessage('Running');
end;

function S(Value: Integer): Integer;
begin
  Result := Value * Scale div 100;
end;

procedure Load(Image: TBitmapImage; Name: String);
begin
  Image.PngImage.LoadFromFile(ExpandConstant('{tmp}\') + ActiveLanguage + '_' + IntToStr(Scale) + '_' + Name + '.png');
end;

function NewImage: TBitmapImage;
begin
  Result := TBitmapImage.Create(WizardForm);
  Result.Parent := WizardForm;
end;

// An empty label over a drawn button: it gives the click and the hand cursor.
function NewHit(Click: TNotifyEvent): TLabel;
begin
  Result := TLabel.Create(WizardForm);
  Result.Parent := WizardForm;
  Result.AutoSize := False;
  Result.Transparent := True;
  Result.Cursor := crHand;
  Result.OnClick := Click;
end;

procedure SetHot(Name: String; Hit: TLabel);
begin
  if Name = HotName then
    exit;
  HotName := Name;
  if Name = '' then
    Hot.Visible := False
  else
  begin
    Load(Hot, Name);
    Hot.SetBounds(Hit.Left, Hit.Top, Hit.Width, Hit.Height);
    Hot.Visible := True;
  end;
end;

procedure DrawToggle;
begin
  HotName := '-';
  SetHot('', nil);
  Tog.Visible := (State = 'start') and WantsIcon;
end;

procedure DrawWave(Width: Integer);
begin
#ifdef Fast
  Log(Format('wave %d %s', [Width, State]));
#endif
  WaveShown := Width;
  Wave.Width := Width;
  Wave.Visible := (Width > 0) and ((State = 'busy') or (State = 'done'));
  // While files are copied, Windows gets to drawing too rarely by itself.
  UpdateWindow(WizardForm.Handle);
end;

procedure ShowState(Name: String);
begin
  if Name = State then
    exit;
  State := Name;
  Load(Back, Name);
  DrawToggle;
  Path.Visible := Name = 'start';
  HitTog.Visible := Name = 'start';
  HitChange.Visible := Name = 'start';
  HitSecond.Visible := (Name = 'newer') or (Name = 'foreign') or (Name = 'open');
  if Name = 'done' then
    DrawWave(S(WaveW))
  else
    DrawWave(0);
end;

procedure Place(Control: TControl; X, Y, W, H: Integer);
begin
  Control.SetBounds(S(X), S(Y), S(W), S(H));
end;

procedure Away(Control: TControl);
begin
  Control.Left := -20000;
end;

// Windows itself stretches this window on a second display with another scale, so this is needed once.
procedure FitDisplay;
var
  Value: Integer;
begin
  Value := GetDpiForWindow(WizardForm.Handle) * 100 div 96;
  Scale := 100;
  if Value >= 125 then Scale := 125;
  if Value >= 150 then Scale := 150;
  if Value >= 175 then Scale := 175;
  if Value >= 200 then Scale := 200;
  if Value >= 250 then Scale := 250;
  WizardForm.ClientWidth := S(WinWidth);
  WizardForm.ClientHeight := S(WinHeight);
  // Out of sight, but Enter and Esc still press these buttons.
  Away(WizardForm.OuterNotebook);
  Away(WizardForm.Bevel);
  Away(WizardForm.BackButton);
  Away(WizardForm.NextButton);
  Away(WizardForm.CancelButton);
  Load(Tog, 'on');
  Load(Wave, 'wave');
  Place(Back, 0, 0, WinWidth, WinHeight);
  Place(Tog, TogX, TogY, TogW, TogH);
  Place(Wave, WaveX, WaveY, WaveW, WaveH);
  Place(Path, 284, 176, 308, 24);
  Path.Font.Height := -S(15);
  Place(HitTog, TogX, TogY, TogW, TogH);
  Place(HitChange, ChangeX, ChangeY, ChangeW, ChangeH);
  Place(HitMain, MainX, ButtonY, ButtonW, ButtonH);
  Place(HitSecond, SecondX, ButtonY, ButtonW, ButtonH);
  Place(HitClose, CloseX, CloseY, CloseS, CloseS);
end;

procedure Press(Button: TNewButton);
begin
  PostMessage(Button.Handle, $F5, 0, 0);
end;

procedure MainClick(Sender: TObject);
begin
  if State = 'busy' then
    Press(WizardForm.CancelButton)
  else if (State = 'newer') or (State = 'foreign') then
    Press(WizardForm.BackButton)
  else
  begin
    if State <> 'open' then
      Press(WizardForm.NextButton)
    else if Closing = 0 then
    begin
      Closing := 1;
      AskToClose(ChosenExe);
    end;
  end;
end;

procedure CloseClick(Sender: TObject);
begin
  if State = 'done' then
  begin
    if WizardForm.RunList.Items.Count > 0 then
      WizardForm.RunList.Checked[0] := False;
    Press(WizardForm.NextButton);
  end
  else
    Press(WizardForm.CancelButton);
end;

procedure ToggleClick(Sender: TObject);
begin
  WantsIcon := not WantsIcon;
  DrawToggle;
end;

procedure ChangeClick(Sender: TObject);
begin
  Press(WizardForm.DirBrowseButton);
end;

function Over(Hit: TLabel; X, Y: Integer): Boolean;
begin
  Result := Hit.Visible and (X >= Hit.Left) and (X < Hit.Left + Hit.Width) and (Y >= Hit.Top) and (Y < Hit.Top + Hit.Height);
end;

procedure Look;
var
  P: TScreenPoint;
  X, Y: Integer;
begin
  if (WizardForm.CurPageID = wpPreparing) and (Refusal <> '') then
    ShowState(Refusal);
  if Closing > 0 then
  begin
    Closing := Closing + 1;
    if (Closing mod 10 = 0) and not IsOpen(ChosenExe) then
    begin
      Closing := 0;
      Press(WizardForm.NextButton);
    end
    else if Closing > 500 then
    begin
      Closing := 0;
      MsgBox(CustomMessage('Running'), mbError, MB_OK);
    end;
  end;
  if (State = 'start') and (ShownPath <> WizardForm.DirEdit.Text) then
  begin
    ShownPath := WizardForm.DirEdit.Text;
    Path.Caption := MinimizePathName(ShownPath, Path.Font, S(304));
  end;
  if (State = 'busy') and (WaveShown < WaveTarget) then
    DrawWave(WaveShown + (WaveTarget - WaveShown + 5) div 6);
#ifdef Fast
  P.X := WizardForm.Left + GetProp(WizardForm.Handle, 'testx') - 1;
  P.Y := WizardForm.Top + GetProp(WizardForm.Handle, 'testy') - 1;
  if P.X < WizardForm.Left then
#else
  if not GetCursorPos(P) or (WindowFromPoint(P.X, P.Y) <> WizardForm.Handle) then
#endif
  begin
    SetHot('', nil);
    exit;
  end;
  X := P.X - WizardForm.Left;
  Y := P.Y - WizardForm.Top;
  if Over(HitMain, X, Y) then
    SetHot(State + '_main', HitMain)
  else if Over(HitSecond, X, Y) then
    SetHot(State + '_second', HitSecond)
  else if Over(HitClose, X, Y) then
    SetHot('close', HitClose)
  else if Over(HitChange, X, Y) then
    SetHot('change', HitChange)
  else if Over(HitTog, X, Y) and WantsIcon then
    SetHot('on_hot', HitTog)
  else if Over(HitTog, X, Y) then
    SetHot('off_hot', HitTog)
  else
  begin
    SetHot('', nil);
    // Without a title bar the window is moved by its upper part.
    if (Y < S(60)) and (GetAsyncKeyState(1) < 0) then
    begin
      ReleaseCapture;
      SendMessage(WizardForm.Handle, $112, $F012, 0);
    end;
  end;
end;

procedure Tick(Wnd, Msg, Id, Time: LongWord);
begin
  if InTick then
    exit;
  InTick := True;
  try
    Look;
  finally
    InTick := False;
  end;
end;

procedure InitializeWizard;
var
  Value: Integer;
begin
  WantsIcon := ExpandConstant('{param:desktop|1}') <> '0';
  if WizardSilent then
    exit;
  ExtractTemporaryFiles('{tmp}\' + ActiveLanguage + '_*');
  ExtractTemporaryFile('onest-medium.ttf');
  AddFontResourceEx(ExpandConstant('{tmp}\onest-medium.ttf'), $10, 0);

  WizardForm.BorderStyle := bsNone;
  try
    Value := 2; // rounded corners and the border colour, Windows 11 only
    DwmSetWindowAttribute(WizardForm.Handle, 33, Value, 4);
    Value := $413922;
    DwmSetWindowAttribute(WizardForm.Handle, 34, Value, 4);
  except
  end;
  Back := NewImage;
  Tog := NewImage;
  Wave := NewImage;
  Hot := NewImage;
  Hot.Visible := False;

  Path := TLabel.Create(WizardForm);
  Path.Parent := WizardForm;
  Path.AutoSize := False;
  Path.Transparent := True;
  Path.StyleElements := [];
  Path.Font.Name := 'Onest Medium';
  Path.Font.Color := $F5F6F2;
  Path.ShowAccelChar := False;

  HitTog := NewHit(@ToggleClick);
  HitChange := NewHit(@ChangeClick);
  HitMain := NewHit(@MainClick);
  HitSecond := NewHit(@CloseClick);
  HitClose := NewHit(@CloseClick);
  FitDisplay;
  ShowState('start');
  WizardForm.Position := poScreenCenter;
  Timer := SetTimer(0, 0, 30, CreateCallback(@Tick));
end;

procedure CurPageChanged(CurPageID: Integer);
begin
  if WizardSilent then
    exit;
  case CurPageID of
    wpSelectDir: ShowState('start');
    wpInstalling: ShowState('busy');
    wpFinished: ShowState('done');
  end;
end;

function NextButtonClick(CurPageID: Integer): Boolean;
begin
  Result := WizardSilent or (CurPageID <> wpSelectDir) or not IsOpen(ChosenExe);
  if not Result then
    ShowState('open');
end;

procedure CurInstallProgressChanged(CurProgress, MaxProgress: Integer);
begin
  if not WizardSilent and (MaxProgress > 0) then
  begin
    WaveTarget := Round(1.0 * S(WaveW) * CurProgress / MaxProgress);
    UpdateWindow(WizardForm.Handle);
  end;
end;

procedure CancelButtonClick(CurPageID: Integer; var Cancel, Confirm: Boolean);
begin
  Confirm := CurPageID = wpInstalling;
end;

procedure DeinitializeSetup;
begin
  if Timer <> 0 then
    KillTimer(0, Timer);
end;

function InitializeUninstall: Boolean;
begin
  Result := not IsOpen(ExpandConstant('{app}\VibeBox.exe'));
  if not Result then
    SuppressibleMsgBox(CustomMessage('Running'), mbError, MB_OK, IDOK);
end;
