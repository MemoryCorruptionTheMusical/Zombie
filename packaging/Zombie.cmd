@echo off
setlocal
pushd "%~dp0" || exit /b 1
java -jar core.jar %*
set "result=%errorlevel%"
popd
if not "%result%"=="0" pause
exit /b %result%
