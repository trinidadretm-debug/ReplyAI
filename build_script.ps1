$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:Path = [System.Environment]::GetEnvironmentVariable('Path','Machine') + ';' + [System.Environment]::GetEnvironmentVariable('Path','User')
Set-Location 'J:\Android app whatsaap AI ajente'
& .\gradlew.bat assembleDebug --no-daemon 2>&1 | Out-String | Select-String -Pattern 'error:|BUILD|FAILED|SUCCESS|Exception|e:' | Select-Object -First 50
