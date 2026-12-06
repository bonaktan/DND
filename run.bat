@echo off
setlocal
pushd "%~dp0" || exit /b 1
if "%~1"=="" goto default
if "%~1"=="run" goto run
if "%~1"=="build" goto format
if "%~1"=="test" goto format
if "%~1"=="release" goto release
if "%~1"=="-h" goto help
if "%~1"=="--help" goto help
echo Usage: run.bat [build^|test^|release^|run^|-h^|--help] 1>&2
exit /b 1

:help
echo Usage: run.bat [build^|test^|release^|run^|-h^|--help]
echo   With no command, builds and starts the app.
echo   build: build and prepare the app; test: run tests; run: start the built app.
echo   release: publish the version on main (requires Python 3 and GitHub CLI).
exit /b 0

:default
set "args="
call "%~f0" build
if errorlevel 1 exit /b %errorlevel%
goto launch

:format
call :setup_pre_commit
call gradlew.bat :app:spotlessApply
if errorlevel 1 exit /b %errorlevel%
if "%~1"=="test" goto test
call gradlew.bat build :app:installDist
exit /b %errorlevel%

:test
call gradlew.bat test
exit /b %errorlevel%

:release
shift
set "args="
goto collect_release

:collect_release
if [%1]==[] goto do_release
set "args=%args% %1"
shift
goto collect_release

:do_release
python scripts/release.py %args%
exit /b %errorlevel%

:run
shift
set "args="
:collect_run
if [%1]==[] goto launch
set "args=%args% %1"
shift
goto collect_run

:launch
if not exist "app\build\install\app\bin\app.bat" (
    echo Application not built yet. Run run.bat build first. 1>&2
    exit /b 1
)
call "app\build\install\app\bin\app.bat" %args%
exit /b %errorlevel%

:setup_pre_commit
if not exist .git exit /b 0
if not exist .githooks\pre-commit exit /b 0
where git >nul 2>&1 || exit /b 0
git config --get core.hooksPath >nul 2>&1 && exit /b 0
set "hooks_dir="
for /f "delims=" %%H in ('git rev-parse --git-path hooks 2^>nul') do set "hooks_dir=%%H"
if not defined hooks_dir exit /b 0
if exist "%hooks_dir%\pre-commit" exit /b 0
for /f "delims=" %%H in ('dir /b /a-d "%hooks_dir%" 2^>nul') do if /i not "%%~xH"==".sample" goto install_wrapper
git config --local core.hooksPath .githooks || echo Could not enable the pre-commit hook. 1>&2
exit /b 0

:install_wrapper
>"%hooks_dir%\pre-commit" echo #!/bin/sh
>>"%hooks_dir%\pre-commit" echo exec ./.githooks/pre-commit "$@"
if errorlevel 1 echo Could not enable the pre-commit hook. 1>&2
exit /b 0
