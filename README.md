# ICEIBank

**Aluno:** Gustavo Pessoa Firmino Duarte
**Disciplina:** Laboratório de Desenvolvimento de Aplicações Móveis e Distribuídas
**OFFSET pessoal (2 últimos dígitos da matrícula):** 47

Banco simplificado dividido em agências, desenvolvido ao longo de 4 sprints para aplicar, na prática, os principais conceitos de Sistemas Distribuídos vistos na disciplina teórica.

| Sprint | Unidade | Tecnologia | Conceito de SD |
|---|---|---|---|
| 1 | U2 - Desenvolvimento Web | API REST/MVC (Spring Boot) + React | Relógio lógico de Lamport |
| 2 | U3 - Comunicação indireta | Mensageria / Pub-Sub (RabbitMQ) | Relógio vetorial |
| 3 | U4 - Desenvolvimento Móvel | App Flutter | Consenso (eleição de líder — Bully) |
| **4 (este)** | U5 - Computação em Nuvem | Containers e LocalStack | Transações distribuídas (2PC) |

## Por onde começar

| Quero… | Vá para |
|---|---|
| Ver os vídeos | [`videos/`](videos) |
| Rodar tudo do zero | [Passo a passo completo](#passo-a-passo-completo-do-zero-até-o-frontend-aberto) |
| Ver as respostas dos roteiros | [`RESPOSTAS.md`](RESPOSTAS.md) |
| Ver os prints de execução | [`evidencias/`](evidencias) (sprint1, sprint2, sprint3) |
| Usar o app mobile | [`app_mobile/README.md`](app_mobile/README.md) |
| Regravar os vídeos | [`gravacao/README.md`](gravacao/README.md) |

## Código por sprint

Cada entrega está preservada em uma branch (e em uma tag/release), para ver o código exatamente como foi entregue:

| Sprint | Branch | Tag / release |
|---|---|---|
| 1 | [`sprint-1`](https://github.com/GustavoFirmino/ICEIBank/tree/sprint-1) | [`v1.0-sprint1`](https://github.com/GustavoFirmino/ICEIBank/releases/tag/v1.0-sprint1) |
| 2 | [`sprint-2`](https://github.com/GustavoFirmino/ICEIBank/tree/sprint-2) | [`v2.0-sprint2`](https://github.com/GustavoFirmino/ICEIBank/releases/tag/v2.0-sprint2) |
| 3 | [`sprint-3`](https://github.com/GustavoFirmino/ICEIBank/tree/sprint-3) | [`v3.0-sprint3`](https://github.com/GustavoFirmino/ICEIBank/releases/tag/v3.0-sprint3) |

As pastas [`sprints/`](sprints) trazem cópias de consulta dos trechos principais de cada entrega, agrupadas por tema (autenticação, RabbitMQ, Bully, offline-first...).

## Estrutura

```
ICEIBank/
├── agencia/               Serviço Spring Boot (Java 17) — inclui o Maven Wrapper (mvnw.cmd)
├── frontend/              Interface web (React + Vite)
├── evidencias/sprint1/    Prints de execução exigidos pelo roteiro do Sprint 1
├── serverless/            Funções Lambda em Java (gerar e consultar comprovante) — Sprint 4
├── localstack/            Script que cria os recursos da nuvem local — Sprint 4
├── testes-sistema/        Cenários de falha do 2PC e regressão, contra as agências de verdade — Sprint 4
├── docker-compose.yml     3 agências + RabbitMQ + LocalStack (profile "nuvem") — Sprint 4
├── app_mobile/            App Flutter (Sprint 3): fluxo bancário, painel da líder, offline-first
├── evidencias/sprint2/    Prints de execução exigidos pelo roteiro do Sprint 2
├── evidencias/sprint3/    Prints do Sprint 3 (backend e app) — ver o README da pasta
├── iniciar-rabbitmq.ps1   Sobe o RabbitMQ local (Docker) — Sprint 2
├── iniciar-rabbitmq-sem-docker.ps1  Alternativa sem Docker (Erlang/RabbitMQ portáteis)
├── iniciar-agencias.ps1   Sobe as 3 agências em 3 janelas do PowerShell
├── linha-do-tempo.ps1     Roda o MesclarLogs (linha do tempo causal) direto do .jar
├── historico-lideranca.ps1  Linha do tempo de lideranças (Bully) — Sprint 3
├── demo-sprint3.ps1       Cenários reais do Sprint 3 + geração dos prints do backend
├── demo-auth.ps1          Mostra os 3 cenários de JWT (sem token / válido / expirado)
├── gravacao/              Ferramentas (Node + ffmpeg) que gravaram os vídeos dos Sprints 2 e 3
├── videos/                Vídeos finais legendados dos Sprints 2, 3 e 4 (o do Sprint 1 está na release)
├── RESPOSTAS.md           Respostas às perguntas de reflexão dos roteiros (Sprints 1, 2 e 3)
├── FLUXO-DE-EXECUCAO.md   Atividade de recapitulação (mensageria, Pub/Sub e relógio vetorial)
└── README.md
```

## Sprint 4 — Two-Phase Commit, containers e nuvem local (este sprint)

- **Persistência atômica:** contas, reservas e transações de cada agência em um único arquivo, gravado em temporário + `fsync` + `rename`.
- **Containers:** `docker compose` com as 3 agências (cada uma com seu volume e `restart: on-failure`), o RabbitMQ e, no profile `nuvem`, o LocalStack.
- **Rotas internas** (Bully e `/2pc/*`) exigem o cabeçalho `x-token-interno`; `GET /bully/lider` continua público para o app.
- **2PC:** a líder do Bully coordena toda transferência. Decisão gravada antes de ser comunicada, reserva de fundos, idempotência, reentrega, aborto presumido e consulta do participante em dúvida. Respostas: **200** (COMMIT), **422** (ABORT, com os motivos) e **503** (sem líder ou coordenador inacessível).
- **Nuvem local:** a coordenadora publica no SNS (fora do caminho crítico) → SQS → Lambda `gerar-comprovante` → S3 e DynamoDB. A Lambda `consultar-comprovante` é exposta pelo API Gateway. As duas em Java.
- **Funcionalidade adicional — padrão outbox:** o evento do comprovante é gravado junto com a decisão e não se perde se a coordenadora cair ou a nuvem estiver fora.
- **Observabilidade:** `node agencia\transacoes.js`.

### Como rodar o Sprint 4

```powershell
Copy-Item .env.example .env      # defina TOKEN_INTERNO (e, para a nuvem, o token do LocalStack e o SNS_TOPIC_ARN)
docker compose up --build -d     # 3 agências em http://localhost:4047, :4048 e :4049
node agencia\transacoes.js       # estado das transações

# nuvem local (Parte F)
powershell -NoProfile -ExecutionPolicy Bypass -File .\serverless\empacotar.ps1
docker compose --profile nuvem up --build -d
docker compose exec localstack sh /scripts/init.sh     # a cada vez que o LocalStack subir

# os 5 cenários de falha, com verificação do invariante (apaga os volumes antes de começar)
node testes-sistema\cenarios-2pc.js --modo=docker
```

Dentro da rede do compose as agências escutam em 4000–4002; na máquina elas aparecem em **4047–4049** (4000 + OFFSET 47), as portas que o frontend e o app já usam. Sem Docker, `.\iniciar-agencias.ps1` continua funcionando.

**Como foi verificado (06/12/2026):** `docker compose up --build` do zero (Docker Engine no Ubuntu do WSL, sem Docker Desktop); os 5 cenários de falha com o invariante conferido (`evidencias/sprint4/cenarios-docker.txt`); a regressão de JWT, mensageria, Bully e offline-first (`testes-sistema/regressao-sprint2.js`); o frontend web fazendo uma transferência por 2PC e mostrando o motivo de um aborto; e 155 testes do backend, 5 das Lambdas e 13 do app. As capturas de tela estão em [`evidencias/sprint4/`](evidencias/sprint4). Com o Docker dentro do WSL, rode os scripts com `$env:DOCKER = "wsl docker"`, e mantenha uma janela com `wsl sleep infinity` aberta (o WSL se desliga sozinho quando fica ocioso e derrubaria os containers).

## Sprint 3 — escopo

- **Algoritmo de Bully** nas 3 agências: mensagens de eleição e de coordenador (`POST /bully/eleicao`, `POST /bully/coordenador`, `GET /bully/lider`, rotas públicas). A agência ativa de maior ID é sempre a líder; a eleição roda em outra thread para a resposta HTTP não estourar o timeout de quem perguntou.
- **Heartbeat e failover automático:** cada agência checa a líder a cada 3 s; se ela não responde, esquece-a e reelege. **Funcionalidade adicional:** intervalo e timeout configuráveis (`bully.heartbeat-ms`, `bully.timeout-ms`, `bully.habilitado`).
- **`historico-lideranca.ps1`:** reconstrói a linha do tempo de lideranças a partir dos logs das 3 agências.
- **Sincronização offline-first no backend:** `GET /contas/{id}` devolve também o `vetorAtual`; `POST /contas/{id}/sincronizar` aplica uma operação feita offline só se o vetor da agência ainda for o que o app conhecia — senão responde **409** com o estado atual.
- **App Flutter (`app_mobile/`):** fluxo bancário completo, **painel da líder** atualizado sozinho (inclusive no failover) e modo **offline-first** (Hive, fila de pendentes, UI otimista, sincronização automática, conflito tratado de forma visível). Ver [`app_mobile/README.md`](app_mobile/README.md).
- **Ainda em aberto (de propósito):** a líder é só informativa (coordenará o 2PC no Sprint 4); transferência não funciona offline; o app foi testado em emulador Android e no Chrome, mas não em celular físico (os prints `app-*.png` são do emulador — ver `RESPOSTAS.md`).

### Como demonstrar o Sprint 3

```powershell
.\iniciar-agencias.ps1        # sobe as 3 agências (a líder será a 2); feche a janela da 2 e a 1 assume em ~3 s
.\historico-lideranca.ps1     # linha do tempo de líderes
powershell -NoProfile -ExecutionPolicy Bypass -File .\demo-sprint3.ps1   # cenários reais + prints do backend
cd app_mobile; flutter test; flutter run -d chrome --web-port 5173       # app (5173 = origem liberada no CORS)
```

## Sprint 2 — escopo

No Sprint 1, a transferência entre agências era uma **chamada REST direta**: se a agência de destino estivesse fora do ar, a chamada falhava e o débito ficava pendurado. Agora ela é **assíncrona, por mensageria**:

- A agência de origem **publica** um evento na exchange `iceibank.eventos` (RabbitMQ, tipo *topic*, durável) com a routing key `agencia.<destino>.creditar`; cada agência **consome** a sua fila durável `fila-agencia-N`. Se a agência de destino estiver fora do ar, a mensagem fica **retida** na fila.
- O **relógio vetorial** (um contador por agência) substitui o de Lamport: comparar dois vetores prova se dois eventos são causais ou **concorrentes** — o que o Lamport não garantia.
- `MesclarLogs` agora lista os **pares comprovadamente concorrentes** e verifica que cada par envio → recebimento é causal (`ANTES`).
- Consumidor **idempotente** (`idMensagem`): a mesma mensagem entregue duas vezes credita uma vez só.
- Se o **broker** cair, a transferência falha com **503 e o débito é estornado** (no Sprint 1 ele ficava pendurado); o mesmo `idOperacao` pode ser reenviado depois.
- **Funcionalidade adicional — dead-letter queue com reprocessamento:** um crédito que a agência não consegue aplicar (ex.: reiniciou e perdeu as contas em memória) é retido em `fila-creditos-mortos`; `GET /mensagens-mortas` lista e `POST /mensagens-mortas/reprocessar` republica.
- **Continua do Sprint 1:** particionamento, JWT, frontend, idempotência e histórico. **Removido:** a rota REST `creditar-remoto` e a chave `X-Internal-Key` (não há mais HTTP entre agências).
- **Ainda em aberto (de propósito):** as contas são em memória — se a agência de destino *reiniciar*, a conta some e o crédito vai para a dead-letter. E débito local + publicação não são atômicos (isso é o Sprint 4).

## Sprint 1 — escopo

- Serviço de agência em Spring Boot (Java), rodado 3 vezes com identidades diferentes (`agencia.id` = 0, 1, 2) = 3 agências independentes.
- Partição de contas: `id_conta % 3` decide a agência dona da conta.
- CRUD de contas + depósito/saque, tudo carimbado com relógio lógico de Lamport.
- Transferência local (mesma agência) e entre agências (chamada REST direta entre agências).
- Limitação conhecida e proposital: se a chamada à agência de destino falhar no meio de uma transferência entre agências, o débito já aplicado **não** é revertido automaticamente — isso é resolvido de verdade só no Sprint 4 (2PC/Saga). O sistema apenas registra a inconsistência no log.
- Script `MesclarLogs` que une os logs das 3 agências em uma linha do tempo ordenada por relógio de Lamport.
- Autenticação via JWT protegendo as rotas da API.
- Frontend web (React + Vite) consumindo a API autenticada.
- Funcionalidades adicionais: **idempotência de transferências** e **histórico de transações por conta**.


## Portas (porta-base 4000 + OFFSET 47)

| Agência | Porta |
|---|---|
| Agência 0 | 4047 |
| Agência 1 | 4048 |
| Agência 2 | 4049 |
| Frontend (Vite, dev) | 5173 (padrão) |
| RabbitMQ (AMQP) | 5672 |
| RabbitMQ Manager (painel) | 15672 (`guest` / `guest`) |

## Passo a passo completo (do zero até o frontend aberto)

Todos os comandos abaixo são para o **PowerShell** (o terminal padrão do Windows — abra pelo menu Iniciar digitando "PowerShell"; não precisa ser como administrador). Se preferir o **Git Bash**, as diferenças estão indicadas em cada passo.

**Passo 1 — clonar** (em qualquer pasta, de preferência curta e sem acento, ex.: `C:\dev`):

```powershell
git clone -c core.longpaths=true https://github.com/GustavoFirmino/ICEIBank.git
cd ICEIBank
```
*(Git Bash: mesmos comandos.)*

**Passo 2 — conferir os pré-requisitos** (precisa aparecer Java 17 ou superior, Node 20 ou superior e Docker):

```powershell
java -version
node --version
docker --version
```
*(Git Bash: mesmos comandos.)* Se `java` não for encontrado, instale um JDK 17+ e **abra um terminal novo** depois de instalar.

**Passo 2b — subir o RabbitMQ** (Sprint 2: as agências precisam de um broker; sem ele o login e as contas funcionam, mas transferências entre agências dão 503). O script abre o Docker Desktop se preciso e cria o container `rabbitmq-iceibank`:

```powershell
.\iniciar-rabbitmq.ps1
```
Painel de administração: http://localhost:15672 (`guest` / `guest`). *(Git Bash: `docker run -d --name rabbitmq-iceibank -p 127.0.0.1:5672:5672 -p 127.0.0.1:15672:15672 rabbitmq:4-management` — publique as portas só em `127.0.0.1`: a imagem aceita o usuário `guest` de qualquer origem, e, com `-p 5672:5672` aberto para a rede, qualquer máquina do laboratório poderia publicar mensagens e criar dinheiro.)*

**Alternativa sem Docker — CloudAMQP** (RabbitMQ gerenciado na nuvem, plano gratuito "Little Lemur"): crie a instância em https://www.cloudamqp.com/, copie a **AMQP URL** e defina, **em cada terminal onde uma agência for rodar**: `$env:RABBITMQ_URL="amqps://usuario:senha@host.cloudamqp.com/vhost"` *(Git Bash: `export RABBITMQ_URL=...`)*. Sem essa variável a aplicação usa `amqp://guest:guest@localhost:5672/`.

**Passo 3 — subir as 3 agências** (abre 3 janelas do PowerShell, uma por agência; na primeira vez demora alguns minutos baixando o Maven e as dependências):

```powershell
.\iniciar-agencias.ps1
```
Se o PowerShell reclamar de "execução de scripts desabilitada", rode antes, no mesmo terminal: `Set-ExecutionPolicy -Scope Process Bypass` (vale só para essa janela).

*(Git Bash: o script é PowerShell — use o jeito manual, em 3 terminais separados:)*
```bash
cd agencia && ./mvnw -q -DskipTests package
java -jar target/agencia-1.0.0.jar --spring.profiles.active=agencia0   # terminal 1
java -jar target/agencia-1.0.0.jar --spring.profiles.active=agencia1   # terminal 2
java -jar target/agencia-1.0.0.jar --spring.profiles.active=agencia2   # terminal 3
```

Espere cada janela mostrar `Started AgenciaApplication`. Se o Firewall do Windows perguntar, clique em "Permitir acesso".

**Passo 4 — subir o frontend** (em um 4º terminal, na raiz do repositório):

```powershell
cd frontend
npm install
npm run dev
```
*(Git Bash: mesmos comandos.)* Abra `http://localhost:5173`, deixe "Agência 0" selecionada e entre com `gustavo` / `senha123`.

**Passo 5 — criar contas para testar** (o estado é em memória: toda vez que as agências sobem, começa vazio). Pelo frontend não dá para criar conta (não é requisito do roteiro), então crie pela API, em um 5º terminal:

```powershell
$token = (Invoke-RestMethod -Uri "http://localhost:4047/auth/login" -Method Post -ContentType "application/json" -Body '{"username":"gustavo","password":"senha123"}').token
$h = @{ Authorization = "Bearer $token" }
Invoke-RestMethod -Uri "http://localhost:4047/contas" -Method Post -ContentType "application/json" -Headers $h -Body '{"id":0,"titular":"Ana","saldoInicial":1000}'
Invoke-RestMethod -Uri "http://localhost:4048/contas" -Method Post -ContentType "application/json" -Headers $h -Body '{"id":1,"titular":"Bruno","saldoInicial":500}'
Invoke-RestMethod -Uri "http://localhost:4049/contas" -Method Post -ContentType "application/json" -Headers $h -Body '{"id":2,"titular":"Carla","saldoInicial":300}'
Invoke-RestMethod -Uri "http://localhost:4047/contas" -Method Post -ContentType "application/json" -Headers $h -Body '{"id":3,"titular":"Davi","saldoInicial":200}'
```
*(Git Bash, com curl:)*
```bash
TOKEN=$(curl -s -X POST http://localhost:4047/auth/login -H "Content-Type: application/json" -d '{"username":"gustavo","password":"senha123"}' | sed 's/.*"token":"\([^"]*\)".*/\1/')
curl -s -X POST http://localhost:4047/contas -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"id":0,"titular":"Ana","saldoInicial":1000}'
curl -s -X POST http://localhost:4048/contas -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"id":1,"titular":"Bruno","saldoInicial":500}'
curl -s -X POST http://localhost:4049/contas -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"id":2,"titular":"Carla","saldoInicial":300}'
curl -s -X POST http://localhost:4047/contas -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"id":3,"titular":"Davi","saldoInicial":200}'
```

Conta 0 e 3 → Agência 0 (porta 4047); conta 1 → Agência 1 (4048); conta 2 → Agência 2 (4049). Agora, no frontend: consulte a conta 0, faça depósito/saque, transfira 0 → 3 (local) e 0 → 1 (entre agências), e tente sacar mais do que o saldo para ver o erro.

**Passo 6 — linha do tempo causal** (relógio vetorial: pares concorrentes × causais), depois de gerar alguns eventos, na raiz do repositório:

```powershell
.\linha-do-tempo.ps1
```
*(Git Bash: `cd agencia && ./mvnw -q compile exec:java "-Dexec.mainClass=br.pucminas.labdamd.iceibank.agencia.ferramentas.MesclarLogs"` — as aspas em volta do `-Dexec...` são obrigatórias.)*

**Passo 7 — os 3 cenários de autenticação (Parte F)** de uma vez, na raiz do repositório:

```powershell
.\demo-auth.ps1
```

**Passo 8 — demonstração do Sprint 2 (mensageria, resiliência, dead-letter)** — tudo em PowerShell, na raiz do repositório, depois dos passos 3 e 5 (a variável `$h` e as contas vêm do passo 5; se abrir um terminal novo, repita as 2 primeiras linhas do passo 5).

*8.1 — Transferência assíncrona entre agências* (conta 0 na Agência 0 → conta 1 na Agência 1). O `200` significa "o broker aceitou"; o crédito é aplicado logo depois:

```powershell
Invoke-RestMethod -Uri "http://localhost:4047/transferencias" -Method Post -ContentType "application/json" -Headers $h -Body '{"idOrigem":0,"idDestino":1,"valor":30}'
Invoke-RestMethod -Uri "http://localhost:4048/contas/1" -Headers $h        # saldo da conta 1 subiu 30
Get-Content agencia\data\agencia-0.jsonl -Tail 2                           # DEBITO [2,0,0] e PUBLICADA [3,0,0]
Get-Content agencia\data\agencia-1.jsonl -Tail 1                           # CREDITO_REMOTO [3,2,0]
```

*8.2 — Resiliência: a agência de destino cai e volta.* Feche a **janela da Agência 1** (o X) e rode:

```powershell
Invoke-RestMethod -Uri "http://localhost:4047/transferencias" -Method Post -ContentType "application/json" -Headers $h -Body '{"idOrigem":0,"idDestino":1,"valor":200}'   # responde 200 mesmo com a Agência 1 fora
```
Abra http://localhost:15672 (`guest`/`guest`) → **Queues**: a `fila-agencia-1` mostra **1 mensagem pronta e 0 consumidores** (o painel atualiza a cada ~5 s). Suba a Agência 1 de novo (`cd agencia; java -jar target\agencia-1.0.0.jar --spring.profiles.active=agencia1`) e veja o log dela: `CREDITO_REMOTO_FALHOU` — **a conta 1 sumiu** (memória). A mensagem não se perdeu: está na `fila-creditos-mortos`.

*8.3 — Funcionalidade adicional: dead-letter com reprocessamento:*

```powershell
$token = (Invoke-RestMethod -Uri "http://localhost:4048/auth/login" -Method Post -ContentType "application/json" -Body '{"username":"gustavo","password":"senha123"}').token; $h = @{ Authorization = "Bearer $token" }
Invoke-RestMethod -Uri "http://localhost:4048/mensagens-mortas" -Headers $h                     # lista o crédito de 200 retido
Invoke-RestMethod -Uri "http://localhost:4048/contas" -Method Post -ContentType "application/json" -Headers $h -Body '{"id":1,"titular":"Bruno","saldoInicial":500}'   # recria a conta
Invoke-RestMethod -Uri "http://localhost:4048/mensagens-mortas/reprocessar" -Method Post -Headers $h   # {"reprocessadas":1,"pendentes":0}
Invoke-RestMethod -Uri "http://localhost:4048/contas/1" -Headers $h                             # saldo 500 + 200 = 700
```

*8.4 — Entrega duplicada não duplica o crédito* (publica a **mesma** mensagem 2× direto no RabbitMQ; o saldo da conta 1 sobe só 10):

```powershell
$auth = @{ Authorization = "Basic " + [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes("guest:guest")) }
$id = [guid]::NewGuid().ToString()
$msg = @{ properties = @{ delivery_mode = 2 }; routing_key = "agencia.1.creditar"; payload_encoding = "string"
          payload = '{"idMensagem":"' + $id + '","idConta":1,"valor":10,"vetorEnvio":[9,0,0],"origemAgencia":0,"idContaOrigem":0}' } | ConvertTo-Json -Depth 4
1..2 | ForEach-Object { Invoke-RestMethod -Uri "http://localhost:15672/api/exchanges/%2F/iceibank.eventos/publish" -Method Post -Headers $auth -ContentType "application/json" -Body $msg }
Invoke-RestMethod -Uri "http://localhost:4048/contas/1" -Headers $h        # +10 uma vez só
Get-Content agencia\data\agencia-1.jsonl -Tail 2                           # CREDITO_REMOTO e CREDITO_REMOTO_DUPLICADO
```

*8.5 — Broker fora do ar: 503 com débito estornado, e o retry funciona:*

```powershell
docker stop rabbitmq-iceibank
Invoke-RestMethod -Uri "http://localhost:4047/transferencias" -Method Post -ContentType "application/json" -Headers $h -Body '{"idOrigem":0,"idDestino":2,"valor":50,"idOperacao":"demo-1"}'   # erro 503
Invoke-RestMethod -Uri "http://localhost:4047/contas/0" -Headers $h        # saldo igual ao de antes (débito estornado)
docker start rabbitmq-iceibank                                             # espere ~20 s
Invoke-RestMethod -Uri "http://localhost:4047/transferencias" -Method Post -ContentType "application/json" -Headers $h -Body '{"idOrigem":0,"idDestino":2,"valor":50,"idOperacao":"demo-1"}'   # agora funciona (mesmo idOperacao)
```

Depois de qualquer um desses, rode `.\linha-do-tempo.ps1` (passo 6): ele mostra os pares **concorrentes** e confirma que cada envio → recebimento é **causal**.

**Para parar tudo:** feche as janelas das agências (ou `Ctrl+C` em cada uma) e `Ctrl+C` no terminal do frontend.

## Como clonar (leia antes — evita o erro `Filename too long`)

Os pacotes Java do projeto geram caminhos longos, e o Git no Windows limita caminhos a 260 caracteres por padrão. Clonando dentro de pastas como `OneDrive\Área de Trabalho\...`, o `git clone` pode falhar com `error: unable to create file ...: Filename too long`. Clone assim (não precisa de permissão de administrador):

```powershell
git clone -c core.longpaths=true https://github.com/GustavoFirmino/ICEIBank.git
```

Se já clonou e deu o erro, rode dentro da pasta: `git config core.longpaths true` e depois `git restore --source=HEAD :/`.

## Como rodar o backend (3 agências)

Pré-requisito: **só o JDK 17 ou superior** (`java -version`). Maven **não** precisa estar instalado — o projeto inclui o Maven Wrapper (`agencia/mvnw.cmd`), que baixa a versão certa sozinho na primeira execução.

**Jeito rápido (abre as 3 agências em 3 janelas do PowerShell):**

```powershell
.\iniciar-agencias.ps1
```

**Jeito manual:**

```powershell
cd agencia
.\mvnw.cmd -q -DskipTests package

# Terminal 1
java -jar target/agencia-1.0.0.jar --spring.profiles.active=agencia0

# Terminal 2
java -jar target/agencia-1.0.0.jar --spring.profiles.active=agencia1

# Terminal 3
java -jar target/agencia-1.0.0.jar --spring.profiles.active=agencia2
```

> **Por que `java -jar` e não `spring-boot:run`?** Se o caminho da pasta tiver acento (ex.: "Área de Trabalho"), `mvnw spring-boot:run` falha com `ClassNotFoundException` — bug conhecido do Maven/Java com caracteres acentuados no classpath no Windows. O `.jar` empacotado não tem esse problema. Se o seu caminho **não** tiver acentos, `.\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=agencia0` também funciona.

**Credenciais de demonstração** (definidas em `agencia/src/main/resources/application.yml`, iguais nas 3 agências):

| Usuário | Senha |
|---|---|
| `gustavo` | `senha123` |
| `aluno` | `senha123` |

## Como rodar o script de linha do tempo unificada

Com as 3 agências já tendo gerado eventos (pasta `agencia/data/*.jsonl`), na raiz do repositório:

```powershell
.\linha-do-tempo.ps1
```

O script roda a classe `MesclarLogs` direto do `.jar` empacotado (via `PropertiesLauncher` do Spring Boot), sem passar pelo Maven. O caminho "manual", via Maven, também funciona — atenção às aspas em volta do `-D...`, sem elas o PowerShell quebra o argumento no ponto:

```powershell
cd agencia
.\mvnw.cmd -q compile exec:java "-Dexec.mainClass=br.pucminas.labdamd.iceibank.agencia.ferramentas.MesclarLogs"
```

## Endpoints da API

Todas as rotas abaixo (exceto `/auth/login` e `/design-system`) exigem o header `Authorization: Bearer <token>` (ver Parte F).

| Método | Rota | Descrição |
|---|---|---|
| POST | `/auth/login` | Login (`{"username","password"}`), devolve `{"token","expiraEmSegundos"}` |
| POST | `/contas` | Cria conta (`{"id","titular","saldoInicial"}`) |
| GET | `/contas/{id}` | Consulta saldo |
| POST | `/contas/{id}/depositar` | Deposita (`{"valor"}`) |
| POST | `/contas/{id}/sacar` | Saca (`{"valor"}`) |
| GET | `/contas/{id}/historico` | **Extra:** histórico de eventos da conta |
| POST | `/transferencias` | Transfere (`{"idOrigem","idDestino","valor","idOperacao"}` — `idOperacao` é opcional; ver **Extra: idempotência** abaixo). Entre agências, **200 = "o broker aceitou a mensagem"** (o crédito é aplicado depois, de forma assíncrona); broker fora do ar → **503** com o débito estornado |
| GET | `/mensagens-mortas` | **Extra (Sprint 2):** créditos retidos na dead-letter queue cuja conta de destino é desta agência |
| POST | `/mensagens-mortas/reprocessar` | **Extra (Sprint 2):** republica esses créditos (útil depois de recriar a conta); só saem da fila após o *publisher confirm* |
| GET | `/design-system` | Rota pública de referência: paleta de cores, tipografia e princípios de UX pesquisados para o frontend (Parte G) — ver seção abaixo |

### Paleta e princípios de design (`GET /design-system`)

Antes de implementar o frontend, pesquisei boas práticas de UI/UX para apps bancários/fintech (psicologia das cores, contraste de acessibilidade WCAG, práticas de UX de bancos digitais) e expus o resultado como um endpoint da própria API — assim a paleta não fica "inventada", vem de uma pesquisa real e citável, consumível programaticamente pelo frontend (inclusive na tela de login, antes de qualquer autenticação).

**Resumo da pesquisa:**
- **Cores:** azul-marinho (`#0A2540`, inspirado na Stripe) para identidade/confiança, azul vibrante (`#2563EB`) para ações, verde (`#16A34A`) para sucesso, laranja (`#F97316`) para avisos (no lugar do vermelho, evita gerar pânico), vermelho (`#DC2626`) reservado só para erros reais.
- **Proporção:** regra 80/15/5 — 80% neutros, 15% cor primária, 5% cores de destaque.
- **Tipografia:** fonte sans-serif do sistema (Inter + fallback nativo), 16px base.
- **Acessibilidade:** contraste mínimo WCAG AA — 4.5:1 para texto, 3:1 para bordas de componentes.

Fontes completas (com links) disponíveis na resposta do próprio endpoint, campo `fontesDaPesquisa`.

**Idempotência:** se `idOperacao` for informado em `POST /transferencias` e a mesma requisição for reenviada com o mesmo valor, a transferência não é aplicada de novo — a resposta volta com `"repetida": true` e o saldo não muda uma segunda vez.

## Como rodar o frontend

Pré-requisitos: Node.js 20 LTS+.

```powershell
cd frontend
npm install
npm run dev
```

Abra `http://localhost:5173`, escolha a agência de entrada e faça login com `gustavo` / `senha123` (ou `aluno` / `senha123`). As 3 agências precisam estar no ar antes — o frontend só conversa com a API.

## Rodando em outro computador (laboratório): problemas comuns

| Sintoma | Causa | O que fazer |
|---|---|---|
| `git clone` falha com `Filename too long` | Limite de 260 caracteres de caminho do Git no Windows | Clonar com `git clone -c core.longpaths=true <url>` (ver seção "Como clonar") |
| `'mvn' não é reconhecido como um comando` | Maven não instalado | Não precisa instalar: use `.\mvnw.cmd` no lugar de `mvn` (Maven Wrapper incluso) |
| `.\mvnw.cmd` demora muito na primeira vez | Está baixando o Maven e as dependências do projeto (~100 MB) | Normal; só na primeira execução. Precisa de internet |
| Erro de compilação `release version 17 not supported` / `invalid target release: 17` | JDK antigo (8 ou 11) | Instalar JDK 17+ e confirmar com `java -version` em um terminal **novo** |
| `ClassNotFoundException` ao usar `spring-boot:run` | Caminho da pasta com acento | Usar `java -jar target/agencia-1.0.0.jar ...` (ver "Como rodar o backend") |
| `Web server failed to start. Port 4047 was already in use` | Outra instância da agência (ou outro programa) já usa a porta | Fechar a janela antiga, ou `Get-NetTCPConnection -LocalPort 4047 \| Select OwningProcess` e encerrar o processo |
| Firewall do Windows pede permissão ao subir a agência | Primeira execução de um servidor Java na máquina | Clicar em "Permitir acesso" |
| Frontend abre, mas login dá "Falha de rede" / erro de CORS | Agências não estão no ar, ou o frontend está em outra porta que não `5173` | Subir as 3 agências primeiro; manter o Vite na porta padrão (o CORS do backend libera só `http://localhost:5173`) |
| `npm run dev` falha com erro de sintaxe / `Unexpected token` | Node.js antigo | Instalar Node.js 20 LTS ou superior (`node --version`) |
| Transferência entre agências devolve **503** ("Broker RabbitMQ nao aceitou...") | RabbitMQ parado ou URL errada | `.\iniciar-rabbitmq.ps1` (ou conferir `RABBITMQ_URL`); o débito já foi estornado — basta reenviar |
| `iniciar-rabbitmq.ps1`: "o daemon do Docker nao respondeu" | Docker Desktop fechado | Abrir o Docker Desktop e esperar ficar "running"; rodar o script de novo |
| RabbitMQ cai ao subir com `eacces` em `.erlang.cookie` | Volume Docker criado com dono `root` (Windows/WSL) | O script já corrige o dono do volume; se subir o container à mão, use `--user root --entrypoint chown` uma vez (ver o script) |
| Agência não sobe: `PRECONDITION_FAILED - inequivalent arg 'x-dead-letter-exchange'` | Já existem no broker filas com o mesmo nome e argumentos diferentes (de outra versão) | Apagar as filas no painel (http://localhost:15672 → Queues → Delete) e subir de novo |
| Crédito "não chegou" na agência de destino | A agência de destino reiniciou e perdeu a conta (memória) — a mensagem está na dead-letter queue | `GET /mensagens-mortas`; recriar a conta; `POST /mensagens-mortas/reprocessar` |
| Contas "sumiram" depois de reiniciar uma agência | Estado é em memória, por decisão dos roteiros (ainda não há banco) | Esperado — recriar as contas via API/frontend |

## Vídeos de apresentação

- **Sprint 2**, **Sprint 3** e **Sprint 4** (legendados, sem áudio): [`videos/ICEIBank-sprint2.mp4`](videos/ICEIBank-sprint2.mp4), [`videos/ICEIBank-sprint3.mp4`](videos/ICEIBank-sprint3.mp4) e [`videos/ICEIBank-sprint4.mp4`](videos/ICEIBank-sprint4.mp4) (com a legenda também em [`.srt`](videos/ICEIBank-sprint4.srt)). O da Sprint 4 mostra o código de cada parte, onde fica e quem o chama.
- **Sprint 1:**

Funcionalidades e principais decisões do projeto (≈10 min), gravado em 07/09/2026: **[assistir / baixar](https://github.com/GustavoFirmino/ICEIBank/releases/download/v1.0-sprint1/iceibank-sprint1-apresentacao.mp4)** — publicado como asset da release [`v1.0-sprint1`](https://github.com/GustavoFirmino/ICEIBank/releases/tag/v1.0-sprint1) (o arquivo passa do limite de 100 MB do Git, por isso não está dentro do repositório).

## Documentação

- **Sprint 3:** respostas das Partes A a F e o checklist estão no fim de [`RESPOSTAS.md`](RESPOSTAS.md); evidências em [`evidencias/sprint3/`](evidencias/sprint3).
- **Sprint 2 — Fluxo de Execução** (recapitulação sobre mensageria, Pub/Sub e relógio vetorial, respondida com base no código e em execuções reais): [`FLUXO-DE-EXECUCAO.md`](FLUXO-DE-EXECUCAO.md).
- Respostas às perguntas de cada parte do roteiro, decisões de design (login, autenticação entre agências) e descrição das funcionalidades adicionais: [`RESPOSTAS.md`](RESPOSTAS.md).
- Evidências de execução: [`evidencias/sprint1/`](evidencias/sprint1) e [`evidencias/sprint2/`](evidencias/sprint2). Os prints de API/terminal foram gerados a partir da **saída real** dos comandos (executados contra as 3 agências rodando, com `Get-Date` no início de cada um) e os do frontend a partir do app React rodando de verdade — nenhum resultado foi editado ou montado à mão.
