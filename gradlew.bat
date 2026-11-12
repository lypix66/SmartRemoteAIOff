@ECHO OFF
SETLOCAL
where java >nul 2>nul
if errorlevel 1 (
  echo Java 17 is required to build SmartRemote AI. Install Android Studio or set up Java 17.
  exit /b 1
)
SET APP_HOME=%~dp0
SET CLASSPATH=%APP_HOME%gradle\wrapper\gradle-wrapper.jar
java -classpath "%CLASSPATH%" org.gradle.wrapper.GradleWrapperMain %*
SET RESULT=%ERRORLEVEL%
ENDLOCAL & EXIT /B %RESULT%