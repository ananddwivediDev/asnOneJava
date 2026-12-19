@echo off
rem Runs the asnOneJava CLI. Build it first with: mvn clean verify
set JAR=%~dp0asn1-cli\target\asn1-cli.jar
if not exist "%JAR%" (
  echo CLI jar not found: %JAR%
  echo Build it first with: mvn clean verify
  exit /b 2
)
java -jar "%JAR%" %*
