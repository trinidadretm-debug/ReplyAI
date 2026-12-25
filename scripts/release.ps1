# Publica la version siguiente de ReplyAI en GitHub.
# Uso: powershell -ExecutionPolicy Bypass -File scripts\release.ps1 -Notas "Que cambio"
param(
    [ValidateSet('siguiente', 'estable', 'menor', 'mayor')][string]$Tipo = 'siguiente',
    [string]$Notas = '',
    [string]$ArchivoNotas = '',
    [switch]$Simular
)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
$utf8 = New-Object System.Text.UTF8Encoding($false)

function Assert-Ok([string]$Paso) { if ($LASTEXITCODE -ne 0) { throw "Falló: $Paso" } }

# 1) Número siguiente
$archivo = Join-Path (Get-Location) 'version.properties'
$original = [IO.File]::ReadAllText($archivo)
$codigo = [int][regex]::Match($original, '(?m)^versionCode=(\d+)').Groups[1].Value + 1
$m = [regex]::Match($original, '(?m)^versionName=(\d+)\.(\d+)\.(\d+)(?:-beta\.(\d+))?\s*$')
if (-not $m.Success) { throw 'version.properties no tiene un versionName válido' }
$mayor, $menor, $parche = 1..3 | ForEach-Object { [int]$m.Groups[$_].Value }
$esBeta = $m.Groups[4].Success
switch ($Tipo) {
    'siguiente' { if ($esBeta) { $version = "$mayor.$menor.$parche-beta.$([int]$m.Groups[4].Value + 1)" } else { $version = "$mayor.$menor.$($parche + 1)" } }
    'estable'   { if (-not $esBeta) { throw 'La versión actual ya es estable' }; $version = "$mayor.$menor.$parche" }
    'menor'     { $version = "$mayor.$($menor + 1).0" }
    'mayor'     { $version = "$($mayor + 1).0.0" }
}
$tag = "v$version"
Write-Host "Versión siguiente: $version (código $codigo)"
if ($Simular) { exit 0 }

# 2) Comprobaciones: solo se publica lo que está guardado en main y al día con GitHub
if (git status --porcelain) { throw 'Hay cambios sin guardar: haz commit antes de publicar' }
if ((git rev-parse --abbrev-ref HEAD) -ne 'main') { throw 'Cambia a la rama main antes de publicar' }
git fetch -q --tags origin; Assert-Ok 'git fetch'
if ([int](git rev-list --count 'HEAD..origin/main') -gt 0) { throw 'GitHub tiene cambios que no están aquí: haz git pull' }
if (git tag -l $tag) { throw "La versión $tag ya existe" }
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr' }

$temporal = Join-Path ([IO.Path]::GetTempPath()) "replyai-$version"
New-Item -ItemType Directory -Force $temporal | Out-Null
$apk = Join-Path $temporal "ReplyAI-$version.apk"

# 3) Pruebas y compilación con el número nuevo; si algo falla, el número vuelve atrás
try {
    $nuevo = [regex]::Replace($original, '(?m)^versionCode=\d+', "versionCode=$codigo")
    $nuevo = [regex]::Replace($nuevo, '(?m)^versionName=[^\r\n]*', "versionName=$version")
    [IO.File]::WriteAllText($archivo, $nuevo, $utf8)
    & .\gradlew.bat :domain:testDebugUnitTest :features:aiagent:testDebugUnitTest :app:assembleDebug --parallel --console=plain -q
    Assert-Ok 'pruebas y compilación'
    Copy-Item app\build\outputs\apk\debug\app-debug.apk $apk -Force
    git add version.properties; Assert-Ok 'git add'
    git commit -q -m "Versión $version"; Assert-Ok 'git commit'
} catch {
    [IO.File]::WriteAllText($archivo, $original, $utf8)
    git reset -q -- version.properties
    throw
}

# 4) Notas y publicación
if ($ArchivoNotas) { $texto = [IO.File]::ReadAllText((Resolve-Path $ArchivoNotas)) }
elseif ($Notas) { $texto = $Notas }
else { $texto = 'Mejoras y correcciones. Consulta el historial de cambios del repositorio.' }
$sha = (Get-FileHash $apk -Algorithm SHA256).Hash.ToLower()
$motor = git -C wasmeow-src rev-parse HEAD
$tick = [char]96
$texto += "`n`nInstálala encima de la anterior, sin desinstalar, para conservar tus datos. Es una compilación de depuración: no actives la depuración USB en equipos que no sean de confianza.`n`n" +
    "Incluye [whatsmeow](https://github.com/tulir/whatsmeow/tree/$motor) (MPL-2.0).`n`nSHA-256: $tick$sha$tick`n"
$notasFinal = Join-Path $temporal 'notas.md'
[IO.File]::WriteAllText($notasFinal, $texto, $utf8)

git push -q origin main; Assert-Ok 'git push'
$opciones = @($tag, $apk, '--target', (git rev-parse HEAD), '--title', "ReplyAI $version", '--notes-file', $notasFinal)
if ($version -like '*-beta.*') { $opciones += '--prerelease' }
gh release create @opciones; Assert-Ok "publicar $tag (el commit ya está en GitHub; repite solo gh release create)"
Write-Host "Publicada $tag"
