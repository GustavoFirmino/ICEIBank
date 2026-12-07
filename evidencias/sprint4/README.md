# Evidências do Sprint 4

Todos os prints são **capturas de tela reais** de janelas do PowerShell (Windows Terminal), com `Get-Date` visível, feitas em 06/12/2026 contra as 3 agências rodando em containers (`docker compose`). Nenhuma imagem foi desenhada a partir de texto.

Observações sobre os comandos que aparecem nas imagens:

- O Docker roda dentro do Ubuntu do WSL; na janela, `docker` é uma função que chama `wsl docker` (a saída é a do Docker de verdade).
- `Saldos`, `Chamar` e `Logs` são funções auxiliares da sessão: `Saldos` consulta `GET /contas/{id}` das 3 agências, `Chamar` mostra o status HTTP e o corpo (inclusive em 422 e 503) e `Logs` filtra `docker compose logs` pelos eventos pedidos, abreviando o `txId`.
- As agências aparecem em `127.0.0.1:4047-4049` (porta `4000 + OFFSET 47`, mapeada para `4000-4002` dentro dos containers).

| Arquivo | O que mostra |
|---|---|
| `compose-up.png` | `docker compose ps`: as 3 agências e o RabbitMQ no ar |
| `persistencia-volume.png` | uma conta criada sobrevive ao `docker compose restart` (volume `dados-0`) |
| `token-interno-401.png` | rota interna sem token: 401; com token: 200; `GET /bully/lider` público |
| `2pc-commit.png` | transferência concluída (200 `COMMIT`) e os logs das duas fases nas três agências |
| `2pc-abort.png` | transferências abortadas (saldo insuficiente e conta inexistente), 422, saldos inalterados |
| `falha-participante.png` | a agência 0 cai depois de votar `SIM` e descobre o `ABORT` ao voltar (cenário 2) |
| `falha-coordenador.png` | a líder cai antes de decidir; ao voltar, aborto presumido (cenário 3) |
| `bloqueio.png` | o bloqueio do 2PC: reserva presa, saque recusado, `2PC_BLOQUEADA_AGUARDANDO_COORDENADOR` (cenário 5) |
| `transacoes-js.png` | a saída de `node agencia\transacoes.js` durante o bloqueio |
| `localstack-saude.png` | o LocalStack no ar, com SNS, SQS, Lambda, S3, DynamoDB e API Gateway disponíveis, e os recursos criados pelo `localstack/init.sh` (2 Lambdas em Java 17, tópico, fila, tabela) |
| `comprovante-s3-dynamo.png` | uma transferência concluída e outra abortada geram comprovante: o objeto no S3 e o registro no DynamoDB, produzidos pela Lambda `gerar-comprovante` |
| `api-comprovante.png` | consulta do comprovante pelo `txId` no API Gateway (Lambda `consultar-comprovante`): 200 com o comprovante e 404 para um `txId` inexistente |
| `nuvem-fora-do-ar.png` | com o LocalStack parado a transferência conclui normalmente; a falha da nuvem é registrada e o evento fica na caixa de saída (outbox) |
| `outbox-apos-volta.png` | funcionalidade adicional: o LocalStack volta e o comprovante daquela transferência passa a existir, entregue a partir da caixa de saída |
| `cenarios-docker.txt` | relatório completo dos 5 cenários (`node testes-sistema\cenarios-2pc.js --modo=docker`), com o invariante verificado |
