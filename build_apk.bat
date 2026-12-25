@echo off
set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr
set PATH=%JAVA_HOME%\bin;%PATH%
cd /d "J:\Android app whatsaap AI ajente"
gradlew.bat clean assembleDebug --no-daemon %*
