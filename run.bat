@echo off
setlocal EnableExtensions EnableDelayedExpansion

set "APP_DIR=%~dp0"
set "JAVAFX_LIB=%APP_DIR%javafx-sdk-26\lib"
set "OUT_DIR=%APP_DIR%out"
set "SRC_LIST=%OUT_DIR%\sources.txt"
set "JAVA_EXE=java"
set "JAVAC_EXE=javac"

for /d %%D in ("!APP_DIR!..\..\tools\jdk24\jdk-*") do (
    if exist "%%~fD\bin\java.exe" (
        set "JAVA_EXE=%%~fD\bin\java.exe"
        set "JAVAC_EXE=%%~fD\bin\javac.exe"
    )
)

if not exist "!JAVAFX_LIB!\javafx.controls.jar" (
    echo.
    echo ERROR: JavaFX 26 SDK not found at:
    echo   !JAVAFX_LIB!
    echo.
    pause
    exit /b 1
)

if "!JAVA_EXE!"=="java" (
    where java >nul 2>nul
    if errorlevel 1 (
        echo.
        echo ERROR: Java 24 or newer is required for JavaFX 26 and java.exe is not on PATH.
        echo.
        pause
        exit /b 1
    )

    where javac >nul 2>nul
    if errorlevel 1 (
        echo.
        echo ERROR: Java 24 or newer is required for JavaFX 26 and javac.exe is not on PATH.
        echo.
        pause
        exit /b 1
    )
)

echo.
echo [1/2] Compiling sources with JavaFX 26...
if exist "!OUT_DIR!" rmdir /s /q "!OUT_DIR!"
mkdir "!OUT_DIR!"
> "!SRC_LIST!" (
    for %%F in ("!APP_DIR!"*.java) do (
        set "SRC_FILE=%%~fF"
        set "SRC_FILE=!SRC_FILE:\=/!"
        echo "!SRC_FILE!"
    )
)

"!JAVAC_EXE!" ^
  --module-path "!JAVAFX_LIB!" ^
  --add-modules javafx.controls,javafx.graphics ^
  -d "!OUT_DIR!" ^
  @"!SRC_LIST!"

if errorlevel 1 (
    echo.
    echo Compile failed. Verify JDK 24 or newer is first on PATH.
    echo.
    pause
    exit /b 1
)

echo.
echo [2/2] Launching SecureHome Pro...
"!JAVA_EXE!" ^
  -Dprism.forceGPU=true ^
  --enable-native-access=javafx.graphics ^
  --module-path "!JAVAFX_LIB!" ^
  --add-modules javafx.controls,javafx.graphics ^
  -cp "!OUT_DIR!" ^
  SecurityFX

pause
endlocal
