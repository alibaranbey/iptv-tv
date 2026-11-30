@echo off
cd /d "%~dp0"
set "JAVA_HOME="
if exist "%USERPROFILE%\.jdks\ms-21.0.9\bin\java.exe" set "JAVA_HOME=%USERPROFILE%\.jdks\ms-21.0.9"
if not defined JAVA_HOME if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=%ProgramFiles%\Android\Android Studio\jbr"
echo JAVA_HOME=%JAVA_HOME% > build.log
echo BUILD STARTED %DATE% %TIME% >> build.log
call gradlew.bat assembleDebug --console=plain >> build.log 2>&1
echo EXIT=%ERRORLEVEL% >> build.log
