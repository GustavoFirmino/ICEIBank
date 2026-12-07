# Aluno: Gustavo Pessoa Firmino Duarte
# Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
# Projeto: ICEIBank - Sprint 4 - Parte F
# OFFSET pessoal (2 ultimos digitos da matricula): 47
#
# Compila, testa e empacota as Lambdas em serverless\build\comprovantes.jar (a pasta que o
# docker-compose monta em /serverless dentro do LocalStack).
# Uso:  powershell -NoProfile -ExecutionPolicy Bypass -File .\serverless\empacotar.ps1
$ErrorActionPreference = "Stop"
$aqui = Split-Path -Parent $MyInvocation.MyCommand.Path
$mvnw = Join-Path $aqui "..\agencia\mvnw.cmd"
Push-Location (Join-Path $aqui "..\agencia")
try {
    $ErrorActionPreference = "Continue"
    & $mvnw -q -f (Join-Path $aqui "pom.xml") package
    $codigo = $LASTEXITCODE
    $ErrorActionPreference = "Stop"
    if ($codigo -ne 0) { throw "Falha ao empacotar as funcoes (mvnw retornou $codigo)." }
} finally {
    Pop-Location
}
New-Item -ItemType Directory -Force -Path (Join-Path $aqui "build") | Out-Null
Copy-Item (Join-Path $aqui "target\comprovantes.jar") (Join-Path $aqui "build\comprovantes.jar") -Force
Write-Host "Pronto: serverless\build\comprovantes.jar"
