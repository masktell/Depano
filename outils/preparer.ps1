# Prépare sortie\Depano-C.exe, le même pour tous. Il ne contient ni adresse de serveur, ni mot de passe.
$ErrorActionPreference = 'Stop'
$racine = Split-Path $PSScriptRoot
$sortie = Join-Path $racine 'sortie'
$travail = Join-Path ([IO.Path]::GetTempPath()) "Depano-$([guid]::NewGuid().ToString('N'))"
New-Item -ItemType Directory $travail | Out-Null
try {
    dotnet publish (Join-Path $racine 'src\Depano.Interface') -c Release --nologo -v quiet `
        --artifacts-path (Join-Path $travail 'fichiers') -o (Join-Path $travail 'exe') `
        -p:PublishSingleFile=true -p:SelfContained=true -p:IncludeNativeLibrariesForSelfExtract=true `
        -p:EnableCompressionInSingleFile=true -p:DebugType=none
    if ($LASTEXITCODE -ne 0) { throw 'La publication a échoué.' }
    New-Item -ItemType Directory $sortie -Force | Out-Null
    Copy-Item (Join-Path $travail 'exe\Depano.exe') (Join-Path $sortie 'Depano-C.exe') -Force
}
finally {
    Remove-Item $travail -Recurse -Force
}
Write-Host "Prêt : $(Join-Path $sortie 'Depano-C.exe')"
