param([string]$Destination = "dist/windows")
Push-Location "$PSScriptRoot\..\.."
try {
    $ErrorActionPreference='Stop'
    $version=(Get-Content -LiteralPath 'desktop/version.txt' -Raw).Trim()
    $asm=[Reflection.Assembly]::LoadFile((Resolve-Path (Join-Path $Destination "Potato-$version-Setup.exe")).Path)
    $setup=$asm.GetType('PotatoSetup')
    $root=Join-Path $PWD ("desktop\build\custom-path-"+[guid]::NewGuid().ToString("N"))
    $one=Join-Path $root "新目录\应用 Tools\土豆钟"
    $two=Join-Path $root "已创建的空目录"
    $null=New-Item -ItemType Directory -Path $two -Force
    if ($setup::BrowseTarget($two) -ne $two) { throw "Empty folder selection" }
    if ($setup::BrowseTarget($root) -ne "$root\Potato") { throw "Nonempty folder selection" }
    $drive=[IO.Path]::GetPathRoot($root)
    if ($setup::BrowseTarget($drive) -ne (Join-Path $drive 'Potato')) { throw "Drive selection" }
    foreach ($bad in @('relative',$drive,'D:test',$root,'')) {
        $blocked=$false
        try { $setup::Destination($bad) | Out-Null } catch { $blocked=$true }
        if (!$blocked) { throw "Should reject $bad" }
    }
    $source=(Get-ChildItem desktop/build/package/*/Potato -Directory | Sort-Object LastWriteTime -Descending | Select-Object -First 1).FullName
    if (!$source) { throw "Missing application image" }
    $files=Get-ChildItem -LiteralPath $source -File -Recurse -Force | Where-Object Name -ne '.jpackage.xml'
    foreach ($dir in @($one,$two)){
        $setup::Extract($dir)
        $blocked=$false
        try { $setup::Extract($dir) } catch { $blocked=$true }
        if (!$blocked){ throw "Unexpected overwrite" }
        foreach($file in $files){
            $dest=Join-Path $dir $file.FullName.Substring($source.Length+1)
            if ((Get-FileHash -LiteralPath $dest).Hash -ne (Get-FileHash -LiteralPath $file.FullName).Hash) {throw "Hash mismatch $dest"}
        }
        $launcher=Start-Process -FilePath (Join-Path $dir 'Potato.exe') -ArgumentList '--verify-runtime' -WindowStyle Hidden -PassThru -Wait
        if ($launcher.ExitCode -ne 0) { throw "Bundled Java failed at $dir" }
        "Verified $($files.Count) files, bundled Java and overwrite protection: $dir"
    }
    "All path tests passed"
} finally {
    Pop-Location
}
