param(
    [string]$Jdk = $env:JAVA_HOME,
    [string]$Destination = "$PSScriptRoot\..\dist\windows",
    [switch]$SkipBuild,
    [switch]$WithAndroid
)
# A single Windows x64 installer, optionally accompanied by the Android APK.
$ErrorActionPreference='Stop'
Push-Location "$PSScriptRoot\.."
try {
    $versionFile=Join-Path $PSScriptRoot 'version.txt'
    $version=(Get-Content -LiteralPath $versionFile -Encoding UTF8 -Raw).Trim()
    if ($version -notmatch '^\d+\.\d+\.\d+$') { throw 'Invalid desktop version.txt' }
    $jdkTool=Join-Path $Jdk 'bin\jpackage.exe'
    if (!(Test-Path -LiteralPath $jdkTool)) { throw 'Specify a full JDK 21 with jpackage.' }
    $env:JAVA_HOME=$Jdk
    if (!$SkipBuild) {
        $tasks=@(':desktop:test',':desktop:runtimeJars',':desktop:launcherIcon')
        if ($WithAndroid) { $tasks+=@(':app:testDebugUnitTest',':app:assembleDebug') }
        & .\gradlew.bat @tasks
        if ($LASTEXITCODE) { throw 'Build failed.' }
    }
    $null=New-Item -ItemType Directory -Force -Path $Destination
    $output=(Resolve-Path -LiteralPath $Destination).Path
    $names=@("Potato-$version-Setup.exe",'SHA256SUMS.txt')
    if($WithAndroid){
        $metadata=Get-Content 'app/build/outputs/apk/debug/output-metadata.json' -Raw | ConvertFrom-Json
        if($metadata.elements[0].versionName -cne $version){throw "Stale Android APK. Rebuild :app:assembleDebug."}
        $names+="Potato-$version-Android.apk"
    }
    foreach ($name in $names) { if(Test-Path -LiteralPath (Join-Path $output $name)){throw "Output already exists: $name. Choose an empty destination."} }
    $stage=Join-Path $PSScriptRoot ('build\package\'+[guid]::NewGuid().ToString('N'))
    $null=New-Item -ItemType Directory -Path $stage -Force
    $inputDir=Join-Path $PSScriptRoot 'build\runtime'
    # Use the exact native SQLite library shipped by the resolved, pinned dependency.
    # A Windows install does not need to write executable DLLs to the user's TEMP folder.
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    # Refuse a stale runtimeJars build rather than ship mismatched installer/UI versions.
    $desktopJar=[IO.Compression.ZipFile]::OpenRead((Join-Path $inputDir 'desktop.jar'))
    try {
        $label=$desktopJar.GetEntry('potato-desktop-version.txt')
        if (!$label) {throw 'Desktop JAR is missing release metadata. Rebuild :desktop:runtimeJars.'}
        $reader=New-Object IO.StreamReader($label.Open())
        try { $jarVersion=$reader.ReadToEnd().Trim() } finally { $reader.Dispose() }
        if ($jarVersion -cne $version) {throw "Stale desktop JAR ($jarVersion); expected $version. Rebuild :desktop:runtimeJars."}
    } finally {$desktopJar.Dispose()}
    $native=Join-Path $inputDir 'native'
    $null=New-Item -ItemType Directory -Path $native -Force
    $jar=[IO.Compression.ZipFile]::OpenRead((Join-Path $inputDir 'sqlite-jdbc-3.47.1.0.jar'))
    try {
        $entry=$jar.GetEntry('org/sqlite/native/Windows/x86_64/sqlitejdbc.dll')
        if (!$entry) {throw 'SQLite Windows x64 library is missing.'}
        [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,(Join-Path $native 'sqlitejdbc.dll'),$true)
    } finally {$jar.Dispose()}
    $runtime=Join-Path $stage 'bundled-jvm'
    $link=Join-Path $Jdk 'bin\jlink.exe'
    & $link --module-path (Join-Path $Jdk 'jmods') --add-modules 'java.se,jdk.crypto.ec,jdk.httpserver,jdk.unsupported,jdk.charsets,jdk.localedata,jdk.zipfs' --strip-debug --no-man-pages --no-header-files --output $runtime
    if ($LASTEXITCODE -or !(Test-Path -LiteralPath (Join-Path $runtime 'bin\java.exe'))) {throw 'Windows bundled Java failed.'}
    & $jdkTool --dest $stage --name Potato --app-version $version --vendor Potato --type app-image --icon "$PSScriptRoot\build\potato.ico" --input $inputDir --main-jar desktop.jar --main-class com.potato.desktop.MainKt --java-options '-Dfile.encoding=UTF-8' --java-options '-Dorg.sqlite.lib.path=$APPDIR/native' --runtime-image $runtime
    if ($LASTEXITCODE) {throw 'Cannot build Windows app image.'}
    $image=Join-Path $stage 'Potato'
    $compiler="$env:SystemRoot\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
    $custom=Join-Path $stage 'PotatoLauncher.exe'
    & $compiler /nologo /target:winexe /platform:x64 /optimize+ /codepage:65001 /reference:System.Windows.Forms.dll "/win32icon:$PSScriptRoot\build\potato.ico" "/resource:$versionFile,desktop-version.txt" "/out:$custom" "$PSScriptRoot\setup\Launcher.cs" "$PSScriptRoot\setup\WindowsReleaseVersion.cs"
    if($LASTEXITCODE){throw 'Cannot build independent application launcher.'}
    Copy-Item -LiteralPath $custom -Destination (Join-Path $image 'Potato.exe') -Force
    "@echo off`r`nstart `"`" `"%~dp0Potato.exe`" --portable`r`n" | Set-Content -LiteralPath (Join-Path $image 'Portable.cmd') -Encoding ascii
    Copy-Item -LiteralPath 'docs\DESKTOP_WINDOWS.md' -Destination (Join-Path $image '使用说明.md')
    $payload=Join-Path $stage "Potato-$version-Windows-x64.zip"
    [IO.Compression.ZipFile]::CreateFromDirectory($image,$payload,[IO.Compression.CompressionLevel]::Optimal,$true)
    $compiler="$env:SystemRoot\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
    & $compiler /nologo /target:winexe /platform:x64 /optimize+ /codepage:65001 /reference:System.IO.Compression.dll /reference:System.IO.Compression.FileSystem.dll /reference:System.Windows.Forms.dll /reference:System.Drawing.dll /reference:Microsoft.CSharp.dll "/win32icon:$PSScriptRoot\build\potato.ico" "/resource:$payload,Potato.zip" "/resource:$versionFile,desktop-version.txt" "/out:$output\Potato-$version-Setup.exe" "$PSScriptRoot\setup\Setup.cs" "$PSScriptRoot\setup\WindowsReleaseVersion.cs"
    if ($LASTEXITCODE) {throw 'Cannot build the per-user installer.'}
    if ($WithAndroid) { Copy-Item -LiteralPath 'app\build\outputs\apk\debug\app-debug.apk' -Destination (Join-Path $output "Potato-$version-Android.apk") }
    $hashLines=foreach($name in $names){if($name -ne 'SHA256SUMS.txt'){"$((Get-FileHash -LiteralPath (Join-Path $output $name)).Hash)  $name"}}; $hashLines | Out-File (Join-Path $output 'SHA256SUMS.txt') -Encoding ascii
    Write-Output "AppImage: $image"
} finally { Pop-Location }
