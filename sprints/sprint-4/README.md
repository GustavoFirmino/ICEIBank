# Sprint 4 — Two-Phase Commit, containers e nuvem local

| Pasta | O que tem | Arquivos principais |
|---|---|---|
| `1-persistencia-e-containers` | Estado gravado de forma atômica (temporário + fsync + rename), contas com reserva, configuração por ambiente, imagem e compose | `EstadoDuravel`, `Conta`, `Dockerfile`, `docker-compose.yml` |
| `2-rotas-internas-protegidas` | Token compartilhado nas rotas internas (Bully e 2PC); `GET /bully/lider` continua público | `TokenInternoFilter`, `SecurityConfig` |
| `3-participante-2pc` | Fase 1 e fase 2 do participante: voto durável, reserva de fundos, idempotência, resolução de dúvida; injeção de falhas | `ParticipanteService`, `FalhaInjetada` |
| `4-coordenador-2pc` | Coordenador (a líder do Bully): decisão durável, reentrega, aborto presumido; a nova `transferir` | `CoordenadorService`, `TransferenciaDistribuidaService` |
| `5-observabilidade` | Estado das transações em cada agência | `transacoes.js` |
| `6-nuvem-localstack-serverless` | Publicação no SNS, padrão outbox, Lambdas em Java e criação dos recursos no LocalStack | `EventosNuvem`, `GerarComprovante`, `ConsultarComprovante`, `init.sh` |
| `7-testes-de-falha` | Os 5 cenários de falha com as agências de verdade, regressão e testes automatizados | `cenarios-2pc.js`, `DoisPhaseCommitTest` |

Estas pastas são cópias de consulta e não fazem parte do build; o código que roda está em `agencia/`, `serverless/` e na raiz.
