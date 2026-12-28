@echo off
rem Atalho para o Gradle usando o Java do Android Studio.
rem Uso: dev testar ^| dev compilar ^| dev instalar ^| dev [tarefas do Gradle]
setlocal
if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=%ProgramFiles%\Android\Android Studio\jbr"
set "TASKS=%*"
if "%1"=="testar" set "TASKS=jvmTest :platform:audio-android:testDebugUnitTest"
if "%1"=="compilar" set "TASKS=:app-android:assembleDebug"
if "%1"=="instalar" set "TASKS=:app-android:installDebug"
call "%~dp0gradlew.bat" -p "%~dp0." %TASKS%
