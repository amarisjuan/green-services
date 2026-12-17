@echo off
rem Arranca el backend de Green Services con doble clic.
cd /d "%~dp0"

if not exist ".mvn\wrapper\maven-wrapper.properties" (
  echo Creando .mvn\wrapper\maven-wrapper.properties ...
  if not exist ".mvn\wrapper" mkdir ".mvn\wrapper"
  > ".mvn\wrapper\maven-wrapper.properties" echo wrapperVersion=3.3.4
  >> ".mvn\wrapper\maven-wrapper.properties" echo distributionType=only-script
  >> ".mvn\wrapper\maven-wrapper.properties" echo distributionUrl=https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.11/apache-maven-3.9.11-bin.zip
)

where java >nul 2>nul
if errorlevel 1 (
  echo No se encontro Java. Instale Java 21 ^(por ejemplo Temurin 21^) y vuelva a intentar.
  pause
  exit /b 1
)

if not exist ".env" (
  copy ".env.example" ".env" >nul
  echo.
  echo Se creo el archivo .env. Llene los datos de Supabase, guarde y cierre el Bloc de notas.
  echo Luego vuelva a hacer doble clic en iniciar.cmd.
  notepad ".env"
  pause
  exit /b 0
)

echo Iniciando Green Services. El tablero se abrira solo en el navegador: http://localhost:8080
echo (La primera vez tarda unos minutos. No cierre esta ventana mientras lo usa.)
start "" /b powershell -NoProfile -WindowStyle Hidden -Command "for($i=0;$i -lt 300;$i++){try{Invoke-WebRequest -UseBasicParsing http://localhost:8080/actuator/health -TimeoutSec 2 | Out-Null; Start-Process http://localhost:8080; break}catch{Start-Sleep 2}}"
call mvnw.cmd spring-boot:run
pause
