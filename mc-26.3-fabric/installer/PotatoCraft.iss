#define AppName "PotatoCraft"
#ifndef AppVersion
  #define AppVersion "0.1.30"
#endif

[Setup]
AppId={{9C9E4F27-6B91-4E42-AE7E-4E1C6E7F0A31}
AppName={#AppName}
AppVersion={#AppVersion}
AppPublisher=wtffidy
DefaultDirName={userappdata}\PotatoCraftInstaller
DisableDirPage=yes
DisableProgramGroupPage=yes
Uninstallable=no
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
WizardStyle=modern
SetupLogging=yes
Compression=lzma2
SolidCompression=yes
OutputDir=..\..\release-assets
OutputBaseFilename=PotatoCraft-Setup-{#AppVersion}

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Files]
Source: "..\build\libs\PotatoCraft-Fabric-26.3-{#AppVersion}.jar"; DestDir: "{tmp}"; Flags: dontcopy
Source: "Install-PotatoCraft-Fabric-26.3.ps1"; DestDir: "{tmp}"; Flags: dontcopy

[Code]
var
  ProfilePage: TInputOptionWizardPage;
  InstancePage: TInputDirWizardPage;
  ProfilePaths: TStringList;
  BrowseIndex: Integer;

procedure AddProfile(const DisplayName, InstancePath: string);
begin
  if DirExists(InstancePath) and (ProfilePaths.IndexOf(InstancePath) < 0) then
  begin
    ProfilePaths.Add(InstancePath);
    ProfilePage.Add(DisplayName);
  end;
end;

procedure CollectCurseForge(const Root: string);
var
  FindRec: TFindRec;
  Candidate: string;
begin
  if not DirExists(Root) then
    Exit;
  if FindFirst(AddBackslash(Root) + '*', FindRec) then
  begin
    try
      repeat
        if (FindRec.Name <> '.') and (FindRec.Name <> '..') and
           ((FindRec.Attributes and $10) <> 0) then
        begin
          Candidate := AddBackslash(Root) + FindRec.Name;
          if FileExists(AddBackslash(Candidate) + 'minecraftinstance.json') then
            AddProfile(FindRec.Name + ' (CurseForge)', Candidate);
        end;
      until not FindNext(FindRec);
    finally
      FindClose(FindRec);
    end;
  end;
end;

procedure CollectPrism(const Root: string);
var
  FindRec: TFindRec;
  Candidate: string;
begin
  if not DirExists(Root) then
    Exit;
  if FindFirst(AddBackslash(Root) + '*', FindRec) then
  begin
    try
      repeat
        if (FindRec.Name <> '.') and (FindRec.Name <> '..') and
           ((FindRec.Attributes and $10) <> 0) then
        begin
          Candidate := AddBackslash(Root) + FindRec.Name;
          if FileExists(AddBackslash(Candidate) + 'mmc-pack.json') then
            AddProfile(FindRec.Name + ' (Prism)', Candidate);
        end;
      until not FindNext(FindRec);
    finally
      FindClose(FindRec);
    end;
  end;
end;

procedure InitializeWizard();
var
  UserProfile: string;
  AppData: string;
begin
  ProfilePaths := TStringList.Create;
  UserProfile := ExpandConstant('{userprofile}');
  AppData := ExpandConstant('{userappdata}');

  ProfilePage := CreateInputOptionPage(
    wpWelcome,
    'Choose your Minecraft instance',
    'Where should PotatoCraft be installed?',
    'Select a detected Minecraft instance running Minecraft 26.3. The installer will place PotatoCraft and its required client mods in that instance.',
    True,
    False
  );

  CollectCurseForge(UserProfile + '\curseforge\minecraft\Instances');
  CollectCurseForge(ExpandConstant('{userdocs}') + '\CurseForge\Minecraft\Instances');
  CollectPrism(AppData + '\PrismLauncher\instances');
  CollectPrism(ExpandConstant('{localappdata}') + '\PrismLauncher\instances');
  CollectPrism(AppData + '\MultiMC\instances');

  BrowseIndex := ProfilePaths.Count;
  ProfilePage.Add('Browse for another instance...');
  ProfilePage.Values[0] := True;

  InstancePage := CreateInputDirPage(
    ProfilePage.ID,
    'Select the instance folder',
    'Confirm the Minecraft instance directory',
    'Choose the launcher instance folder. For CurseForge, select the profile folder containing minecraftinstance.json. For Prism, select the profile folder containing mmc-pack.json. You can also select your .minecraft folder.',
    False,
    ''
  );
  InstancePage.Add('Minecraft instance folder:');
  if ProfilePaths.Count > 0 then
    InstancePage.Values[0] := ProfilePaths[0]
  else
    InstancePage.Values[0] := AppData + '\.minecraft';
end;

procedure DeinitializeSetup();
begin
  ProfilePaths.Free;
end;

function NextButtonClick(CurPageID: Integer): Boolean;
var
  Selected: Integer;
begin
  Result := True;
  if CurPageID = ProfilePage.ID then
  begin
    Selected := ProfilePage.SelectedValueIndex;
    if (Selected >= 0) and (Selected < ProfilePaths.Count) then
      InstancePage.Values[0] := ProfilePaths[Selected];
  end;

  if CurPageID = InstancePage.ID then
  begin
    if Trim(InstancePage.Values[0]) = '' then
    begin
      MsgBox('Select your Minecraft instance folder.', mbError, MB_OK);
      Result := False;
      Exit;
    end;
    if not DirExists(InstancePage.Values[0]) then
    begin
      MsgBox('The selected folder does not exist.', mbError, MB_OK);
      Result := False;
      Exit;
    end;
  end;
end;

procedure CurStepChanged(CurStep: TSetupStep);
var
  ResultCode: Integer;
  InstancePath: string;
  PowerShellPath: string;
  Arguments: string;
  ErrorLog: string;
  ErrorText: string;
  ErrorLogText: AnsiString;
begin
  if CurStep = ssPostInstall then
  begin
    InstancePath := InstancePage.Values[0];
    ExtractTemporaryFile('Install-PotatoCraft-Fabric-26.3.ps1');
    ExtractTemporaryFile('PotatoCraft-Fabric-26.3-{#AppVersion}.jar');
    PowerShellPath := ExpandConstant('{sys}\WindowsPowerShell\v1.0\powershell.exe');
    ErrorLog := ExpandConstant('{tmp}\potatocraft-install-error.txt');
    Arguments := '-NoProfile -ExecutionPolicy Bypass -File "' +
      ExpandConstant('{tmp}\Install-PotatoCraft-Fabric-26.3.ps1') +
      '" -InstancePath "' + InstancePath +
      '" -JarPath "' + ExpandConstant('{tmp}\PotatoCraft-Fabric-26.3-{#AppVersion}.jar') +
      '" -LogPath "' + ErrorLog + '"';

    if not Exec(PowerShellPath, Arguments, '', SW_HIDE, ewWaitUntilTerminated, ResultCode) then
      RaiseException('Could not start the PotatoCraft installation engine.');

    if ResultCode <> 0 then
    begin
      ErrorText := 'PotatoCraft could not finish installing.';
      if FileExists(ErrorLog) and LoadStringFromFile(ErrorLog, ErrorLogText) then
        ErrorText := String(ErrorLogText);
      MsgBox(ErrorText + #13#10#13#10 +
        'No other Minecraft instances were changed. You can rerun this installer after correcting the problem.',
        mbError, MB_OK);
      RaiseException('PotatoCraft installation failed.');
    end;
  end;
end;
