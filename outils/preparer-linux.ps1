# Prépare sortie\Depano-C-Linux.deb, le même pour tous. Il ne contient ni adresse de serveur, ni mot de passe.
$ErrorActionPreference = 'Stop'
$racine = Split-Path $PSScriptRoot
$sortie = Join-Path $racine 'sortie'
$paquet = Join-Path $sortie 'Depano-C-Linux.deb'
$version = ([xml](Get-Content (Join-Path $racine 'Directory.Build.props') -Encoding UTF8)).Project.PropertyGroup.Version
$travail = Join-Path ([IO.Path]::GetTempPath()) "Depano-$([guid]::NewGuid().ToString('N'))"
New-Item -ItemType Directory $travail | Out-Null
try {
    dotnet publish (Join-Path $racine 'src\Depano.InterfaceLinux') -c Release --nologo -v quiet `
        --artifacts-path (Join-Path $travail 'fichiers') -o (Join-Path $travail 'programme') `
        -p:PublishSingleFile=true -p:SelfContained=true -p:IncludeNativeLibrariesForSelfExtract=true `
        -p:EnableCompressionInSingleFile=true -p:DebugType=none
    if ($LASTEXITCODE -ne 0) { throw 'La publication a échoué.' }
    New-Item -ItemType Directory $sortie -Force | Out-Null
    $licences = Get-ChildItem (Join-Path $racine 'licences'), (Join-Path $racine 'src\Depano.InterfaceLinux\licences') -File
    dotnet run (Join-Path $PSScriptRoot 'paquet.cs') (Join-Path $travail 'programme\Depano-C') `
        (Join-Path $racine 'docs\images\logo.png') $version $paquet @($licences.FullName)
    if ($LASTEXITCODE -ne 0) { throw "Le paquet n'a pas pu être créé." }
}
finally {
    Remove-Item $travail -Recurse -Force
}
