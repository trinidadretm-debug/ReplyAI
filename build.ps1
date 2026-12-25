$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
Set-Location 'J:\Android app whatsaap AI ajente'
$output = .\gradlew.bat assembleDebug --no-daemon 2>&1 | Out-String
Write-Host $output
$lines = $output -split "`n"
$last = $lines.Length - 60
if ($last -lt 0) { $last = 0 }
$lines[$last..($lines.Length-1)] | ForEach-Object { Write-Host $_ }
