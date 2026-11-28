@echo OFF
rem Usage:
rem   run.bat                 - launch the GUI (Panel) with the default map
rem   run.bat map bin\maps\ismaia_base_5x5.png
rem                           - launch the GUI with a different map image
rem   run.bat test            - run every JUnit test class
rem   run.bat test TileTest   - run one JUnit test class
rem   run.bat Tile            - run a class's main() (e.g. Tile, Population)
rem Build first with make.bat (or "make.bat test" for the tests).

if "%JUNIT_CP%" == "" set "JUNIT_CP=lib\junit-4.13.2.jar;lib\hamcrest-core-1.3.jar"

if "%1" == "" (
    java -classpath bin Panel
) else if "%1" == "map" (
    java -classpath bin Panel "%~2"
) else if "%1" == "test" (
    if "%2" == "" (
        java -classpath "bin;%JUNIT_CP%" org.junit.runner.JUnitCore CreatureTest DemographicsTest FoodTest TileTest ProductionTest TileManagerTest ExpeditionTest ProjectTest PopTest EconTest StateTest InfrastructureTest TradeTest SaveGameTest MarketTest SettlementTest RealmTest
    ) else (
        java -classpath "bin;%JUNIT_CP%" org.junit.runner.JUnitCore %2
    )
) else (
    java -classpath "bin;%JUNIT_CP%" %1
)
