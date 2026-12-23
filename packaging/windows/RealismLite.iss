#define AppName "Realism Lite"
#define AppVersion "1.0.0"
[Setup]
AppId=RealismLite.Browser
AppName={#AppName}
AppVersion={#AppVersion}
AppPublisher=Realism Lite
DefaultDirName={localappdata}\Programs\Realism Lite
DefaultGroupName=Realism Lite
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputDir=..\..\dist
OutputBaseFilename=Realism-Lite-1.0.0-Windows-x64-Setup
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
UninstallDisplayIcon={app}\realism-lite.exe
CloseApplications=yes
RestartApplications=no
[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"
Name: "russian"; MessagesFile: "compiler:Languages\Russian.isl"
[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked
[Files]
Source: "..\..\target\release\realism-lite.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "..\..\README.md"; DestDir: "{app}"; Flags: ignoreversion
Source: "..\..\LICENSE"; DestDir: "{app}"; Flags: ignoreversion skipifsourcedoesntexist
[Icons]
Name: "{group}\Realism Lite"; Filename: "{app}\realism-lite.exe"
Name: "{userdesktop}\Realism Lite"; Filename: "{app}\realism-lite.exe"; Tasks: desktopicon
[Run]
Filename: "{app}\realism-lite.exe"; Description: "{cm:LaunchProgram,Realism Lite}"; Flags: nowait postinstall skipifsilent
