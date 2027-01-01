@echo off
setlocal
pushd "%~dp0" || exit /b 1
java -jar submit.jar
set "result=%errorlevel%"
popd
if not "%result%"=="0" pause
exit /b %result%
