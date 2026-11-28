@echo OFF
rem Usage:
rem   make.bat        - build the simulation into bin\
rem   make.bat test   - build the simulation and the JUnit tests into bin\

rem JUnit jars live in lib\. Override by setting JUNIT_CP before running.
if "%JUNIT_CP%" == "" set "JUNIT_CP=lib\junit-4.13.2.jar;lib\hamcrest-core-1.3.jar"

if "%1" == "test" (
    javac -nowarn -cp "%JUNIT_CP%" src/*.java src/Resource/*.java test/*.java -d bin/
) else (
    javac -nowarn src/*.java src/Resource/*.java -d bin/
)
