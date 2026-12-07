# Respostas — ICEIBank

> **Índice:** [Sprint 1](#respostas--iceibank-sprint-1) (este documento, primeira parte) · [Sprint 2 — mensageria e relógio vetorial](#respostas--iceibank-sprint-2) (a partir da metade do arquivo) · [Fluxo de Execução (Sprint 2)](FLUXO-DE-EXECUCAO.md)

# Respostas — ICEIBank, Sprint 1

**Aluno:** Gustavo Pessoa Firmino Duarte
**Disciplina:** Laboratório de Desenvolvimento de Aplicações Móveis e Distribuídas
**OFFSET pessoal (2 últimos dígitos da matrícula):** 47

> Este documento é preenchido ao longo do sprint, parte por parte (ver README para o índice de partes). As seções abaixo serão completadas conforme cada parte for implementada e testada — não deixadas para o final.

---

## Parte B — Relógio de Lamport

**1. Por que o relógio de Lamport usa `max(contador_local, timestampRecebido) + 1` ao receber uma mensagem, em vez de simplesmente adotar o timestamp recebido diretamente?**

Porque o objetivo do relógio é garantir que o timestamp de qualquer evento seja **maior que o de tudo que já aconteceu antes dele, causalmente** — tanto os eventos que já rodaram localmente nesta agência quanto o evento de origem da mensagem recebida. Se a agência simplesmente adotasse o timestamp recebido, ela poderia "voltar no tempo": se o contador local já estivesse em 10 e chegasse uma mensagem com timestamp 3, adotar 3 diretamente faria com que o próximo evento local recebesse um timestamp menor que eventos que essa mesma agência já processou — quebrando a garantia de que causa sempre tem timestamp menor que consequência. O `max(...)` garante que o novo valor nunca seja menor que o que a agência já tinha visto (nem local, nem remoto); o `+ 1` garante que o evento de recebimento em si seja estritamente posterior à mensagem que o causou.

**2. Se a Agência 0 está no evento de contador 10 e recebe uma mensagem com timestamp 3 (de uma agência mais "atrasada"), qual o novo valor do contador da Agência 0? O que isso implica sobre agências que processam muitos eventos rapidamente versus agências mais lentas?**

O novo valor é **11** — `max(10, 3) + 1 = 11`. Ou seja, o timestamp recebido (3) é simplesmente descartado em favor do contador local, que já estava mais adiantado; só o `+1` é aplicado. Isso foi confirmado no teste automatizado `aoReceberIgnoraOTimestampRecebido_quandoLocalJaEMaior` (`LamportClockServiceTest.java`).

Isso implica que uma agência que processa eventos rapidamente (contador alto) **nunca é "puxada para trás"** por mensagens vindas de agências mais lentas (contador baixo) — o relógio de Lamport é monotonicamente crescente em cada processo, por design. Na prática, isso também significa que o valor absoluto do contador de cada agência tende a refletir o quão "ocupada" ela está: uma agência que recebe muitas transferências de entrada (que disparam `aoReceber`) ou que processa muitos eventos locais avança seu contador mais rápido que uma agência mais ociosa — e, quando as duas trocam mensagens, é sempre a mais adiantada que "define o ritmo" da próxima marcação de tempo, nunca o contrário.

## Parte D — Transferências e limitação conhecida

**1. Por que a transferência local não precisa da lógica de `aoEnviar()`/`aoReceber()` do relógio de Lamport, enquanto a transferência entre agências precisa?**

`aoEnviar()` e `aoReceber()` existem para carimbar e ajustar o relógio lógico exatamente no momento em que uma **mensagem atravessa a rede entre dois processos diferentes** — é aí que a causalidade entre eventos de processos distintos precisa ser preservada (regras 2 e 3 de Lamport). Numa transferência local, o débito e o crédito acontecem **dentro da mesma agência, no mesmo processo, na mesma thread da requisição** — não existe nenhuma mensagem sendo enviada para outro processo, então não há "outro relógio" com quem sincronizar. Por isso a transferência local usa `eventoLocal()` duas vezes (uma para o débito, outra para o crédito, cada uma como seu próprio evento — comprovado no log real: `TRANSFERENCIA_DEBITO` timestamp 3 seguido de `TRANSFERENCIA_CREDITO` timestamp 4 na mesma agência), enquanto a transferência entre agências usa `eventoLocal()` para o débito e depois `aoEnviar()` para carimbar o valor que vai viajar na requisição HTTP até a outra agência, que por sua vez usa `aoReceber()` ao processar `creditar-remoto`.

**2. Reproduza a falha conhecida e observe o saldo da conta de origem depois do erro. Ele foi revertido? O que isso significa em termos de consistência do sistema bancário?**

Testado de verdade: com a Agência 0 e a Agência 1 no ar, criei a conta 0 (Agência 0, saldo 100) e a conta 1 (Agência 1, saldo 50) e fiz duas transferências de 0 para 1. Depois de uma transferência bem-sucedida de 20 (saldo da conta 0 caiu para 50), **derrubei o processo da Agência 1** e tentei uma nova transferência de 15. A resposta foi:

```
HTTP 502
{"erro":"Falha ao contatar agencia de destino. Debito ja aplicado - inconsistencia conhecida (ver Sprint 4)."}
```

E o saldo da conta de origem, consultado logo em seguida, ficou em **35** (100 − 20 − 15) — ou seja, **o débito não foi revertido**. O log confirmou exatamente isso: um evento `TRANSFERENCIA_DEBITO` (timestamp 7) seguido de `TRANSFERENCIA_FALHOU` (timestamp 9) com o erro real (`Connection refused`), sem nenhum evento de estorno.

Em termos de consistência bancária, isso é uma violação da propriedade de **atomicidade** que qualquer transação financeira precisa ter: ou a operação inteira acontece (débito e crédito), ou nenhuma parte dela acontece — nunca só metade. Aqui, os R$15 saíram da conta de origem e não entraram em lugar nenhum: momentaneamente "sumiram" do sistema como um todo (embora continuem corretamente subtraídos do lado que os debitou). Isso é exatamente o tipo de inconsistência que uma transação distribuída de verdade (2PC ou Saga, Sprint 4) existe para evitar.

**3. Duas formas possíveis de corrigir esse problema no Sprint 4 (alto nível, sem implementar agora):**

- **Two-Phase Commit (2PC):** antes de aplicar o débito de verdade, a agência de origem pergunta à agência de destino "você consegue receber esse crédito?" (fase de *prepare*) e só efetiva o débito e pede para a outra agência efetivar o crédito depois que ambas confirmarem que estão prontas (fase de *commit*). Se a agência de destino não responder ou recusar na fase de preparação, a origem simplesmente nunca aplica o débito — nada precisa ser revertido, porque nada foi aplicado de forma definitiva ainda.
- **Saga (compensação):** o débito é aplicado imediatamente (como hoje), mas cada etapa da transação registra uma **ação de compensação** correspondente. Se uma etapa posterior falhar (como a chamada `creditar-remoto`), o sistema executa automaticamente a compensação da etapa anterior — nesse caso, um crédito de estorno na conta de origem, disparado pelo próprio sistema ao detectar a falha, em vez de simplesmente logar a inconsistência e deixar o saldo desbalanceado como acontece hoje.

## Parte E — Linha do tempo unificada

Ao rodar `MesclarLogs` depois de criar uma conta em cada uma das 3 agências (sem que elas nunca tivessem se comunicado antes) e fazer uma transferência entre agências, a saída real foi:

```
=== Linha do tempo unificada (ordenada por relogio de Lamport) ===
[Lamport 1] (2026-08-30T20:51:14.214938700Z) agencia-0 - CRIACAO_CONTA {titular=Ana, saldoInicial=100}
[Lamport 1] (2026-08-30T20:51:14.448899900Z) agencia-2 - CRIACAO_CONTA {titular=Duda, saldoInicial=100}
[Lamport 1] (2026-08-30T20:51:14.687526500Z) agencia-1 - CRIACAO_CONTA {saldoInicial=50, titular=Carla}
[Lamport 2] (2026-08-30T20:51:14.782119500Z) agencia-0 - TRANSFERENCIA_DEBITO {valor=20, idDestino=1}
[Lamport 4] (2026-08-30T20:51:14.856469400Z) agencia-1 - TRANSFERENCIA_CREDITO_REMOTO {valor=20, origemAgencia=0}
```

**Empate real, encontrado sem precisar forçar nada:** os três primeiros eventos (`CRIACAO_CONTA` em `agencia-0`, `agencia-2` e `agencia-1`) têm **o mesmo `timestampLamport` (1)** — porque era o primeiro evento local de cada uma das três agências, e elas nunca tinham trocado nenhuma mensagem entre si até aquele momento. Também dá pra ver a regra 2/3 funcionando entre `agencia-0` e `agencia-1`: o débito ficou com timestamp 2, o `aoEnviar()` internamente avançou para 3 (não vira um evento próprio, só carimba a mensagem), e a agência 1 aplicou `max(1, 3) + 1 = 4` ao receber — exatamente o valor 4 que aparece no log.

**Evidência final (`evidencias/sprint1/linha-do-tempo.png`, execução de 07/09/2026):** ao gerar a linha do tempo completa da entrega (4 contas, depósito, transferência local, entre agências, idempotência e a falha conhecida), apareceu um segundo empate, mais interessante que o das criações de conta: `[Lamport 8] agencia-1 - TRANSFERENCIA_CREDITO_REMOTO` e `[Lamport 8] agencia-0 - TRANSFERENCIA_DEBITO {idDestino=3}`. Pela hora de parede, o crédito remoto na agência 1 aconteceu **antes** (…:16.111) do débito seguinte na agência 0 (…:16.172) — e, na prática, foi mesmo: a agência 0 só iniciou a transferência seguinte depois de receber a resposta HTTP da agência 1. Mas o relógio de Lamport não sabe disso, porque a implementação só aplica a regra 3 (`aoReceber`) na *requisição* `creditar-remoto`, não na *resposta* que volta para a origem. Ou seja: existe uma relação causal real (resposta → próxima operação) que o sistema não modela como "mensagem recebida", e por isso os dois eventos ficam com o mesmo timestamp, como se fossem concorrentes. É um exemplo concreto de que o relógio lógico só enxerga a causalidade que o próprio código decide carimbar.

**1. O relógio de Lamport garante `timestamp(A) < timestamp(B)` se A aconteceu antes de B causalmente, mas não garante a volta. O que isso significa na prática ao ver dois eventos com timestamps diferentes, sem saber se um influenciou o outro?**

Significa que a ordem dos timestamps na linha do tempo é **confiável em uma direção só**: se eu vejo `timestamp(A) < timestamp(B)`, isso **não me diz** se A realmente causou B ou se A e B são só dois eventos concorrentes que, por acaso (ou por causa do incremento monotônico de cada relógio), acabaram numerados nessa ordem. Por exemplo, os três `CRIACAO_CONTA` do exemplo acima aparecem na ordem agencia-0, agencia-2, agencia-1 simplesmente porque foi a ordem em que os `curl` chegaram a cada servidor (concorrência de fato, sem nenhuma relação causal entre eles) — mas se os timestamps não tivessem empatado (por exemplo, se a agencia-2 já tivesse processado outro evento antes), a leitura ingênua da linha do tempo poderia sugerir uma relação de causa e efeito que simplesmente não existe. Ou seja: o relógio de Lamport prova ausência de causalidade quando os timestamps estão "fora de ordem" de um jeito impossível, mas **nunca prova presença de causalidade** só porque um timestamp é menor que outro.

**2. O relógio de Lamport, sozinho, seria suficiente para distinguir com certeza "A e B são concorrentes" de "A aconteceu antes de B"? Por que isso motiva o relógio vetorial do Sprint 2?**

Não. O exemplo capturado acima é a prova prática disso: os três eventos de criação de conta têm timestamps **diferentes** entre si na saída ordenada (1, mas com desempate por hora de parede/agência para ordená-los na exibição) mesmo sendo **genuinamente concorrentes** (nenhum influenciou o outro) — e, olhando só para os números, não existe nenhuma forma de provar isso a partir do relógio escalar de Lamport; a gente só sabe que são concorrentes porque conhece o cenário de teste (sabemos que essas agências nunca trocaram mensagens antes daquele ponto). Em um sistema real, sem esse conhecimento de bastidores, dois eventos com timestamps de Lamport diferentes são **ambíguos**: pode ser causalidade, pode ser concorrência disfarçada de ordem. É exatamente essa ambiguidade que motiva o relógio vetorial (Sprint 2): em vez de um único contador escalar por processo, cada processo mantém um vetor com o "conhecimento" que tem do progresso de *todos* os processos do sistema — o que permite comparar dois timestamps vetoriais e concluir, com certeza matemática, se um domina o outro (causalidade) ou se nenhum domina o outro (concorrência real), sem precisar de conhecimento externo sobre o cenário.

## Parte F — Autenticação (JWT)

### Justificativa: formato das credenciais de login

Optei por um **usuário de aplicativo separado da conta bancária** (login/senha em memória, cadastrado no `application.yml`, sem nenhum vínculo 1:1 com um número de conta específico) em vez de usar o id da conta + senha como credencial. O JWT emitido, portanto, prova apenas "alguém autenticado está fazendo esta requisição" — ele **não** carrega nem restringe quais contas essa pessoa pode operar. Essa é uma simplificação deliberada do Sprint 1: implementei autenticação, mas não autorização granular por conta (ver pergunta 1 abaixo, que discute exatamente essa lacuna). Achei mais honesto deixar essa limitação explícita e documentada do que fingir uma autorização por conta que não existe de verdade só para "parecer" mais completo.

### Justificativa: autenticação da chamada interna entre agências (`creditar-remoto`)

A rota `POST /contas/{id}/creditar-remoto` **não** exige o JWT do usuário — em vez disso, exige um header `X-Internal-Key` com um segredo compartilhado entre as 3 agências (`agencia.internal-key`, no `application.yml` compartilhado). A alternativa seria repassar o token JWT de quem pediu a transferência para a chamada entre agências, mas isso misturaria dois conceitos diferentes: "quem é o usuário" (autenticação de pessoa) e "quem está chamando este serviço" (autenticação de serviço/máquina). Repassar o token do usuário faria a agência de origem literalmente **se passar pelo usuário** perante a agência de destino — um padrão arquiteturalmente estranho e frágil (por exemplo, se o token do usuário expirasse no meio do caminho, a chamada interna falharia por um motivo que não tem nada a ver com a saúde da comunicação entre agências). Uma chave de serviço própria, sem prazo de expiração amarrado à sessão de nenhum usuário, mantém as duas responsabilidades de autenticação claramente separadas.

### Perguntas

**1. Qual a diferença entre autenticação e autorização? Sua implementação verifica só uma das duas, ou as duas? Um usuário autenticado consegue sacar de uma conta que não é dele?**

**Autenticação** responde "quem é você?" — confirma a identidade de quem está fazendo a requisição. **Autorização** responde "o que você pode fazer?" — decide se essa identidade tem permissão para a ação específica que está tentando executar. Minha implementação verifica **apenas autenticação**: o `JwtAuthFilter` confirma que existe um JWT válido e assinado corretamente, mas nunca checa se o `username` daquele token tem qualquer relação com o `id` da conta sendo movimentada. Testei isso na prática: com o usuário `gustavo` autenticado, consegui sacar/depositar/transferir em **qualquer** conta existente na agência, não só em contas "dele" — porque, na verdade, neste sprint não existe nem o conceito de "conta de um usuário" (ver justificativa acima). Ou seja: autenticação sim, autorização por conta não — uma limitação real e consciente do Sprint 1.

**2. Por que o servidor não precisa consultar um banco de dados para validar a assinatura de um JWT a cada requisição? O que isso implica sobre escalabilidade, comparado a guardar sessões em memória no servidor?**

Porque a validade do token pode ser conferida **matematicamente**, só com a chave secreta que o servidor já tem localmente: o `JwtService.validarToken()` recalcula a assinatura HMAC dos dados do token com a chave (`Keys.hmacShaKeyFor(...)`) e compara com a assinatura que veio junto — se baterem, o token não foi adulterado e realmente foi emitido por quem tem a chave. Não é preciso perguntar a lugar nenhum "esse token ainda é válido?", porque toda a informação necessária (usuário, data de emissão, data de expiração) já está dentro do próprio token, verificável offline. Isso é bem diferente de sessões guardadas em memória no servidor (`HttpSession`), onde o servidor precisa manter um registro de cada sessão ativa — o que implica: (a) qualquer instância da aplicação que receba a requisição precisa ter acesso a esse registro (exigindo sessões compartilhadas/replicadas entre múltiplas instâncias, ou "sticky sessions" amarrando um cliente sempre ao mesmo servidor), e (b) o estado de quem está logado vive no servidor, não no cliente. Com JWT, qualquer uma das 3 agências poderia validar um token emitido por qualquer uma das outras (já que a chave é compartilhada), sem nenhuma coordenação entre elas — o que é exatamente o tipo de propriedade que facilita escalar horizontalmente (adicionar mais instâncias sem se preocupar em sincronizar sessão nenhuma).

**3. O que aconteceria com a segurança do sistema se a chave secreta usada para assinar o JWT vazasse?**

Seria uma falha de segurança grave e total: qualquer pessoa de posse da chave conseguiria **forjar tokens válidos para qualquer usuário** (bastaria montar um JWT com o `sub` que quisesse e assiná-lo com a chave vazada) — o sistema aceitaria esses tokens forjados como legítimos, já que a validação é puramente matemática e não consulta nenhuma outra fonte de verdade. Isso permitiria a um atacante se autenticar como qualquer usuário (inclusive um que nem exista de verdade) e operar livremente sobre qualquer conta, sem nenhuma senha. A correção, nesse cenário, exigiria trocar a chave secreta nas 3 agências simultaneamente (invalidando de uma vez todos os tokens já emitidos, inclusive os legítimos) — o que reforça por que essa chave nunca deveria estar hardcoded em texto puro num repositório público de verdade (no nosso caso, ela está no `application.yml` só porque é um projeto acadêmico de demonstração; em produção, isso pertenceria a um cofre de segredos/variável de ambiente, fora do controle de versão).

## Parte G — Frontend

Implementado em React + Vite (`frontend/`). Fluxo completo testado de ponta a ponta pela interface: login, consulta de saldo, depósito, saque, transferência local, transferência entre agências (confirmada via API: saldo debitado em uma agência e creditado na outra, através do próprio frontend) e um caso de erro (saque com saldo insuficiente, exibido em um banner vermelho na tela).

**1. Como o frontend "lembra" de reenviar o token depois do login?**

O token vem na resposta de `POST /auth/login` e é guardado de duas formas ao mesmo tempo: no estado do `AuthContext` (React) e no `localStorage` do navegador (`iceibank.token`). Toda chamada à API passa por um único ponto central — `api/httpClient.js` (`apiFetch`) — que recebe o token como parâmetro e, se ele existir, anexa o header `Authorization: Bearer <token>` automaticamente antes de disparar o `fetch`. Como cada componente (saldo, depósito, saque, transferência, histórico) usa o hook `useAuth()` para pegar o token atual e repassá-lo para sua chamada de API, ninguém precisa "lembrar" manualmente — é estrutural, não uma decisão tomada em cada tela. O `localStorage` também garante que, se a página for recarregada, a pessoa continua logada (o `AuthContext` lê o token salvo na inicialização).

**2. Se o token expirar no meio de uma operação, o que acontece? A interface avisa, ou só mostra um erro genérico?**

A interface avisa explicitamente. Dois mecanismos cobrem isso:
- **Reativo:** se uma chamada à API retornar 401 (token ausente/expirado/inválido), `useApiError` intercepta esse status especificamente, desloga automaticamente (`logout()`) e devolve a mensagem "Sua sessão expirou ou o token é inválido. Faça login novamente." — exibida no `ErrorBanner` da tela onde a ação foi tentada, não um erro genérico de console.
- **Proativo:** ao abrir o app (ou recarregar a página), o `AuthContext` decodifica o campo `exp` do JWT salvo (`utils/jwt.js`, sem validar assinatura — isso é sempre trabalho do backend) e, se ele já estiver expirado, desloga imediatamente, evitando mandar uma requisição que a API certamente rejeitaria.

Testado na prática durante o desenvolvimento: o token (5 minutos de validade) expirou entre duas sessões de teste e o app deslogou sozinho ao ser reaberto, exigindo login de novo — confirmando que o mecanismo reativo funciona de verdade, não só em teoria.

**3. Onde ficam o Model, a View e o Controller no frontend? Estão separados, ou o código ficou mais misturado do que o padrão sugere?**

Ficaram razoavelmente separados, com uma ressalva:
- **Model** — pasta `api/` (`httpClient.js`, `authApi.js`, `contasApi.js`, `transferenciasApi.js`, `designSystemApi.js`): é a única camada que sabe conversar com a API REST (monta URLs, serializa JSON, normaliza erros em `AppError`). Nenhum componente de tela faz `fetch` diretamente.
- **View** — pasta `components/` (`LoginForm`, `ContaBalance`, `DepositoSaqueForm`, `TransferenciaForm`, `HistoricoList`, `ErrorBanner`, `BranchSelector`) e `pages/` (`LoginPage`, `DashboardPage`): só renderizam UI e capturam eventos do usuário; não sabem nada sobre `fetch`, token ou como a API está estruturada.
- **Controller** — `context/` (`AuthContext`, `BranchContext`) + `hooks/` (`useAuth`, `useBranch`, `useApiError`): orquestram estado (token, agência selecionada) e a lógica de "o que fazer quando a chamada falha", conectando a View ao Model sem que a View precise conhecer detalhes de nenhum dos dois.

A ressalva: em componentes como `TransferenciaForm.jsx` ou `DepositoSaqueForm.jsx`, a View **também** contém uma pequena fatia de lógica de orquestração (chamar a função da API dentro de um `try/catch`, decidir qual `useState` atualizar em cada caso) — no React, com hooks, é comum essa borda entre View e Controller ficar menos rígida do que num MVC clássico (onde um Controller separado receberia o evento primeiro). Não achei isso um problema grave para o tamanho deste projeto, mas é honesto reconhecer que a separação não é 100% limpa — um projeto maior provavelmente extrairia esses formulários para hooks próprios (ex.: `useTransferencia()`) para isolar essa lógica de vez.

## Funcionalidades adicionais

O roteiro pede pelo menos uma funcionalidade adicional (seção 2.1). Implementei duas:

### 1. Idempotência de transferências

**O que faz:** `POST /transferencias` aceita um campo opcional `idOperacao` (uma string única por operação, ex.: um UUID gerado pelo cliente). Se a mesma requisição for reenviada com o mesmo `idOperacao` — por exemplo, porque o cliente não recebeu a resposta da primeira tentativa por um timeout de rede e não sabe se ela foi aplicada — a transferência **não é processada de novo**: a API devolve a mesma resposta da primeira vez, com um campo extra `repetida: true`, e o saldo das contas não muda uma segunda vez.

**Por que escolhi essa:** é o tipo de problema que só aparece de verdade em um sistema distribuído — em uma chamada local, "chamar duas vezes por engano" quase nunca é uma preocupação séria, mas numa rede real (a mesma rede que já vimos derrubar transferências entre agências na Parte D), retries por timeout são o normal, não a exceção. Sem idempotência, um cliente que reenvia por segurança (achando que a primeira tentativa falhou) corre o risco de debitar a mesma conta duas vezes. Implementar isso aqui conecta diretamente com o tema central do sprint: mais uma consequência prática de operar em um ambiente onde mensagens podem se perder ou demorar.

**Como testei:** `TransferenciaServiceTest.transferenciaComMesmoIdOperacaoNaoEAplicadaDuasVezes` e teste manual via `curl` (evidência em `evidencias/sprint1/funcionalidade-adicional.png`): enviei a mesma transferência duas vezes com o mesmo `idOperacao` e confirmei que o saldo só mudou uma vez, com a segunda resposta marcada `repetida: true`.

**Implementação:** `IdempotencyStore` (mapa em memória `idOperacao -> resposta`, só na agência de origem) + `TransferenciaService.transferir` verificando o cache antes de executar. Quando `idOperacao` não é informado, a transferência funciona exatamente como no escopo obrigatório do roteiro (sem nenhuma mudança de comportamento) — a funcionalidade é aditiva, não substitui nada.

### 2. Histórico de transações por conta

**O que faz:** `GET /contas/{id}/historico` lista todos os eventos já registrados para aquela conta nesta agência (criação, depósitos, saques, transferências enviadas/recebidas/revertidas), na ordem em que aconteceram, cada um com seu timestamp de Lamport e a hora de parede.

**Por que escolhi essa:** o sistema já registra cada operação como um evento (para a linha do tempo da Parte E) — expor isso por conta é reaproveitar uma estrutura que já existia, sem duplicar lógica, e é o tipo de funcionalidade que qualquer usuário de um banco de verdade esperaria (um extrato).

**Como testei:** `ContaServiceTest.historicoListaOsEventosNaOrdemEmQueAconteceram`, `historicoDeContaInexistenteLancaExcecao`, `historicoNaoMisturaEventosDeOutraConta`, e teste manual via `curl` confirmando que `GET /contas/0/historico` devolve a lista correta de eventos (evidência em `evidencias/sprint1/funcionalidade-adicional.png`).

**Implementação:** `EventLogService.historicoDaConta(id)` (já existia, criado junto com o registro de eventos da Parte B) filtra a lista de eventos em memória por `idConta`; `ContaService.historico(id)` valida que a conta existe nesta agência (404 caso não) e mapeia para `HistoricoEventoResponse`; exposto via `GET /contas/{id}/historico`.

## Checklist final de entrega

Conferido item a item contra a seção 13 do roteiro, a partir de um **clone limpo** do repositório (`git clone` em pasta nova → `mvnw package` com os 65 testes → `npm ci && npm run build`), em 07/09/2026:

- [x] Repositório Git com a estrutura de pastas indicada e histórico incremental (30+ commits ao longo do sprint, um por parte concluída — não um commit único no fim).
- [x] As 3 agências rodando simultaneamente com o mesmo `.jar` e perfis diferentes (`agencia0/1/2` → portas 4047/4048/4049), cada uma respondendo só pela sua partição (`id % 3`) — evidência: `transferencia-entre-agencias.png` (conta 0 só responde em 4047, conta 1 só em 4048).
- [x] CRUD de contas + depósito/saque, cada operação registrada com timestamp de Lamport — evidência: `auth-com-token.png` (depósito) e o log `.jsonl` visível em `transferencia-local.png`.
- [x] Transferência local e entre agências funcionando — evidências: `transferencia-local.png`, `transferencia-entre-agencias.png`.
- [x] Falha conhecida reproduzida e documentada (Agência 2 derrubada → 502, débito **não** revertido, `TRANSFERENCIA_FALHOU` no log) — evidência: `falha-conhecida.png`; discussão na Parte D.
- [x] Script de linha do tempo (`MesclarLogs`) funcionando e usado para observar concorrência real (dois empates de Lamport analisados na Parte E) — evidência: `linha-do-tempo.png`.
- [x] Autenticação JWT protegendo as rotas, com os três cenários — evidências: `auth-sem-token.png` (401), `auth-com-token.png` (200), `auth-token-expirado.png` (401 com `JWT expired`).
- [x] Frontend funcional consumindo a API autenticada: login, saldo, depósito, saque, transferência local e entre agências, erros visíveis — evidências: `frontend-login.png`, `frontend-transferencia.png`, `frontend-erro.png`.
- [x] Funcionalidades adicionais (duas): idempotência de transferências e histórico por conta — evidência: `funcionalidade-adicional.png`; commits próprios `feat(extra): ...`.
- [x] Pasta `evidencias/sprint1/` com os 11 prints indicados nas seções 4.2, 2.1, 11.2 e 12.2 — todos gerados a partir de execuções reais, com `Get-Date` visível.
- [x] `RESPOSTAS.md` com as questões das seções 6.4 (Parte B), 8.3 (Parte D), 10.3 (Parte E), 11.3 (Parte F) e 12.3 (Parte G), a descrição das funcionalidades adicionais e as justificativas de design das Partes F e G.
- [x] Vídeo de apresentação (critério 14, 2 pontos) — gravado em 07/09/2026 e publicado como asset da release [`v1.0-sprint1`](https://github.com/GustavoFirmino/ICEIBank/releases/tag/v1.0-sprint1): [iceibank-sprint1-apresentacao.mp4](https://github.com/GustavoFirmino/ICEIBank/releases/download/v1.0-sprint1/iceibank-sprint1-apresentacao.mp4).

**Declaração de uso de IA (nota de transparência do roteiro):** usei o Claude (Anthropic) como apoio para rascunhar, revisar e testar código e texto ao longo do sprint. Todo o código entregue foi executado e verificado por mim nesta máquina; consigo explicar e defender qualquer trecho.


---
---

# Respostas — ICEIBank, Sprint 2

**Tema:** comunicação indireta (mensageria / Publish-Subscribe com RabbitMQ) e relógio vetorial. Este sprint evolui o código do Sprint 1 no mesmo repositório (o estado do Sprint 1 está preservado na release [`v1.0-sprint1`](https://github.com/GustavoFirmino/ICEIBank/releases/tag/v1.0-sprint1)).

**Ambiente usado nas execuções:** RabbitMQ 4.3.6 (Erlang 27) em container Docker local (`.\iniciar-rabbitmq.ps1`) — o roteiro permite `RABBITMQ_URL=amqp://localhost` no lugar do CloudAMQP (a aplicação lê a URL da variável de ambiente e funciona igual nos dois casos). 3 agências reais (portas 4047–4049), Spring AMQP, **110 testes automatizados** passando. Todas as evidências de [`evidencias/sprint2/`](evidencias/sprint2) são a saída real dos comandos; a atividade de recapitulação do sprint está respondida em [`FLUXO-DE-EXECUCAO.md`](FLUXO-DE-EXECUCAO.md).

## Parte A — RabbitMQ

Topologia criada pelas próprias agências ao subir (conferida no painel do RabbitMQ Manager — [`rabbitmq-manager-filas.png`](evidencias/sprint2/rabbitmq-manager-filas.png), [`rabbitmq-manager-exchange.png`](evidencias/sprint2/rabbitmq-manager-exchange.png)):

| Item | Valor |
|---|---|
| exchange | `iceibank.eventos`, tipo **topic**, **durável** |
| filas | `fila-agencia-0/1/2`, **duráveis**, ligadas por `agencia.<id>.creditar` |
| dead-letter (funcionalidade adicional) | exchange `iceibank.eventos.dlx` → fila `fila-creditos-mortos` |
| mensagens | JSON, `delivery_mode = persistent` (gravadas em disco), com *publisher confirm* |

**Onde diverge do exemplo em Node do roteiro (e por quê):** (1) Spring AMQP no lugar de `amqplib` (o roteiro manda usar a mesma linguagem do Sprint 1 — Java); (2) **todas** as agências declaram **as três filas**, não só a sua — declarar é idempotente, e assim uma mensagem para uma agência que ainda nunca subiu fica retida em vez de ser descartada por "nenhuma fila ligada"; (3) a publicação só vale depois do *publisher confirm* (no exemplo, `publish()` volta na hora e "publicada" não provaria nada); (4) cada mensagem carrega um `idMensagem` único.

## Parte B — Relógio vetorial

O `RelogioVetorialService` substitui o `LamportClockService`: vetor com **uma posição por agência**, três regras, todos os métodos `synchronized` (o vetor é compartilhado entre as threads HTTP do Tomcat e as do consumidor RabbitMQ) e devolvendo **cópias imutáveis** (o vetor gravado em um evento nunca muda depois). O log de eventos, o histórico por conta e o frontend passaram a carregar `timestampVetorial`. Testes: as 3 regras, os exemplos abaixo e 8 threads × 1000 operações sem perder nenhum incremento.

**1. Com 3 agências o vetor tem 3 posições. Com 10, o que acontece com o tamanho do vetor anexado a cada mensagem? É um problema?**

O vetor cresce **linearmente com o número de processos**: com 10 agências, cada mensagem carrega 10 contadores (e cada comparação percorre 10 posições); com 1000, seriam 1000 contadores em toda mensagem e em todo evento gravado. Para 3 ou 10 agências **não é problema** — são alguns bytes no meio de uma mensagem JSON de ~150 bytes. Passa a ser um problema quando o número de processos é grande ou **dinâmico**: (a) o overhead por mensagem/evento escala com *N*; (b) o vetor precisa saber de antemão **quem são** os participantes (uma agência nova exige redimensionar todos os vetores existentes). Aqui a posição é por **agência**, não por conta — então o vetor cresce com o nº de agências, não de contas, o que ajuda. Em escala, usam-se variações (relógios de versão/*dotted version vectors*, *interval tree clocks*, ou relógios híbridos com custo constante) trocando um pouco de precisão por tamanho.

**2. `V1 = [3,1,0]` e `V2 = [3,2,0]`: qual aconteceu primeiro, ou são concorrentes?**

Comparando posição a posição: `3 ≤ 3`, `1 ≤ 2`, `0 ≤ 0` — **`V1 ≤ V2` em toda posição** e os vetores são diferentes. Logo, **o evento de `V1` aconteceu antes** do de `V2` (e pode tê-lo influenciado): tudo o que `V1` "conhece" `V2` também conhece, e `V2` conhece mais um evento da agência 1. (Coberto por `VetoresTest.pergunta642…`.)

**3. `V1 = [3,1,0]` e `V2 = [1,3,0]`: qual aconteceu primeiro, ou são concorrentes?**

Posição 0: `3 > 1` → `V1` **não** é `≤ V2`. Posição 1: `1 < 3` → `V2` **não** é `≤ V1`. Como **nenhum domina o outro**, os eventos são **concorrentes**: nenhum influenciou o outro (cada um conhece eventos que o outro desconhece — `V1` viu 3 eventos da agência 0 e `V2` só 1; `V2` viu 3 da agência 1 e `V1` só 1). (`VetoresTest.pergunta643…`.) Um caso real da execução: a criação da conta 0 na Agência 0 (`[1,0,0]`) e a da conta 1 na Agência 1 (`[0,1,0]`) — concorrentes.

## Parte C — Publish/Subscribe entre agências

**Observações da tarefa 7.4 (execução real).**

1. *Transferência normal, ambas no ar* — 0 → 1, valor 30: saldos 1000 → 970 e 500 → 530. Log da origem: `TRANSFERENCIA_DEBITO [2,0,0]` e `TRANSFERENCIA_PUBLICADA [3,0,0]`; log do destino: `TRANSFERENCIA_CREDITO_REMOTO [3,2,0]` — a Agência 1 estava em `[0,1,0]`, recebeu `[3,0,0]`, `max` = `[3,1,0]`, +1 na própria posição = `[3,2,0]` (regra 3). → [`transferencia-assincrona.png`](evidencias/sprint2/transferencia-assincrona.png)
2. *Teste de resiliência* — com a Agência 1 derrubada, a transferência para uma conta dela (valor 200) **respondeu 200**; a mensagem ficou **retida** na `fila-agencia-1` (1 pronta, 0 consumidores).
3. *A Agência 1 volta* — reiniciou **sem a conta 1** (as contas são em memória). O log mostra `CREDITO_REMOTO_FALHOU [5,1,0]` (motivo: conta não encontrada nesta agência). A mensagem **foi entregue**, mas a conta **não existia** para receber o crédito. → [`resiliencia-fila.png`](evidencias/sprint2/resiliencia-fila.png)
4. *JWT e frontend continuam funcionando* — [`regressao-jwt.png`](evidencias/sprint2/regressao-jwt.png), [`regressao-frontend-transferencia.png`](evidencias/sprint2/regressao-frontend-transferencia.png) e [`regressao-frontend-saldo-destino.png`](evidencias/sprint2/regressao-frontend-saldo-destino.png).

**1. No passo 4, o que aconteceu exatamente quando a Agência 1 voltou? Se a mensagem "sumiu" (não foi aplicada), foi porque a mensageria falhou ou por outro motivo?**

**A mensageria não falhou — ela fez exatamente o que promete.** Sequência: a Agência 1 reconecta → o RabbitMQ entrega a mensagem que estava retida na fila durável (`vetorEnvio [5,0,0]`) → o consumidor chama `aoReceber` (o vetor da agência vira `[5,1,0]`: receber já é um evento) → tenta creditar a conta 1 → **a conta não existe** (a agência reiniciou e perdeu as contas em memória) → `CREDITO_REMOTO_FALHOU`. O motivo é o **estado** (contas em memória), não o transporte: entre "a mensagem chegou" e "o crédito foi aplicado" há uma lacuna que a mensageria não cobre. Vale notar que, **no exemplo em Node do roteiro**, o consumidor só registra o erro e dá `ack` — a mensagem seria confirmada e descartada, e o dinheiro sumiria **em silêncio** (débito de 200 na origem, crédito em lugar nenhum). Na minha implementação a mensagem é **rejeitada sem reentrega** e o RabbitMQ a encaminha para a **dead-letter queue** (`x-death: rejected`, fila original `fila-agencia-1`), retida **com todos os dados**, de onde pode ser reprocessada — ver "Funcionalidade adicional".

**2. Compare com o Sprint 1 (REST direto): o que melhorou e o que continua sendo um problema em aberto?**

*Melhorou:* (a) a agência de destino fora do ar **deixou de ser um erro** — a mensagem espera na fila durável (Sprint 1: 502 na hora e débito pendurado, sem nada guardado); (b) **desacoplamento temporal** — origem e destino não precisam estar no ar ao mesmo tempo, e a thread HTTP da origem não fica bloqueada esperando o destino; (c) o *publisher confirm* dá certeza de que o broker aceitou; (d) se o **broker** cair, o débito é **estornado** e a transferência falha com 503 (o Sprint 1 deixava o débito pendurado) — verificado, [`broker-fora-do-ar.png`](evidencias/sprint2/broker-fora-do-ar.png); (e) o consumidor é idempotente por `idMensagem` (entrega duplicada não duplica crédito) — [`entrega-duplicada.png`](evidencias/sprint2/entrega-duplicada.png).

*Continua em aberto* — a diferença entre **"a mensagem não se perde"** e **"o sistema está correto"**: (1) enquanto o crédito não é aplicado (ex.: mensagem na dead-letter), o dinheiro está **debitado e não creditado** — a consistência é apenas *eventual*, e só se alguém reprocessar; (2) **débito local + publicação não são atômicos** — uma queda entre os dois perde a mensagem (o padrão *outbox* resolveria); (3) o estado é em memória: o conjunto de `idMensagem` já aplicados some no restart (com banco, o "já apliquei" teria que ser gravado na **mesma transação** do crédito — padrão *inbox*); (4) o significado do 200 mudou ("o broker aceitou", não "o crédito foi aplicado") e o cliente não tem confirmação do crédito (uma `TransferenciaConfirmada` fecharia o ciclo); (5) o dinheiro "em trânsito" some das somas de saldo por um instante. Garantir atomicidade entre agências é o Sprint 4 (2PC/Saga).

**3. O consumidor processa créditos sem passar por verificação de token JWT. Isso é um problema de segurança?**

**Sim, é uma superfície real — mas o JWT não é a ferramenta certa para fechá-la.** O JWT autentica **usuários da API HTTP**; o consumidor não recebe requisições HTTP, ele consome mensagens que o broker já aceitou. A fronteira de confiança ali é a **credencial do RabbitMQ**: quem consegue publicar na exchange `iceibank.eventos` com a routing key `agencia.1.creditar` consegue **criar dinheiro** em qualquer conta daquela agência. Eu **provei isso** na execução: em [`entrega-duplicada.png`](evidencias/sprint2/entrega-duplicada.png) publiquei uma mensagem **direto no RabbitMQ**, sem nenhum token, e ela creditou a conta. No meu ambiente de desenvolvimento, quem pode publicar é qualquer processo com a credencial `guest/guest` que consiga alcançar a porta 5672. **Verifiquei** que, na imagem oficial do RabbitMQ em Docker, o `guest` é aceito de **qualquer origem** (`loopback_users = []`) — e a primeira versão do meu script publicava as portas em `0.0.0.0`, o que numa rede de laboratório permitiria a qualquer máquina publicar mensagens. Corrigi: `iniciar-rabbitmq.ps1` agora publica as portas só em `127.0.0.1` (e recria um container antigo que estivesse aberto). Com o CloudAMQP, a URL AMQP dá acesso de qualquer lugar a quem a tiver. Mitigações reais: um **usuário por agência** com permissões mínimas (só publicar na exchange e ler a própria fila, com *topic permissions*), **TLS** (`amqps://`), a URL só em variável de ambiente (nunca no repositório — o `application.yml` só tem o padrão local), **vhosts** separados por ambiente e **assinar a mensagem** (HMAC com uma chave por agência de origem, verificada pelo consumidor) além de validar invariantes de negócio. Para o escopo deste sprint (ambiente local, sem dado real) é aceitável, mas não é algo a levar para produção como está.

## Parte D — Linha do tempo causal

O `MesclarLogs` (`.\linha-do-tempo.ps1`) agora imprime três seções: (1) a linha do tempo por hora de parede (**só exibição**); (2) os **pares concorrentes** entre agências diferentes (nenhum vetor domina o outro); (3) os **pares causais envio → recebimento**, ligados pelo `idMensagem`, com a relação **calculada** pelos vetores — que deve ser `ANTES`. → [`linha-do-tempo-causal.png`](evidencias/sprint2/linha-do-tempo-causal.png): 8 eventos, 10 pares concorrentes e o par causal `PUBLICADA [3,0,0] → CREDITO_REMOTO [3,2,0]` verificado como `ANTES` (e **ausente** da lista de concorrentes, como pede a tarefa).

**1. No Sprint 1, o Lamport não permitia essa análise. O que, no relógio vetorial, torna possível a comparação confiável?**

O vetor guarda **um contador por processo**, então um timestamp carrega **"quantos eventos de cada agência eu conheço"** — a *história causal* resumida. `V1 ≤ V2` em todas as posições significa exatamente "tudo o que o evento 1 conhecia, o evento 2 também conhece" — e isso vale **se e somente se** o evento 1 aconteceu antes do 2 (`e → f ⇔ V(e) < V(f)`). No Lamport, um único número **mistura** os processos e perde *de quem* eram os eventos vistos: garante só `e → f ⇒ L(e) < L(f)` (uma direção), então dois timestamps diferentes podem ser causais **ou** concorrentes. Um exemplo do próprio Sprint 1: as três criações de conta tinham todas o timestamp Lamport **1** — impossível provar que eram concorrentes; agora são `[1,0,0]`, `[0,1,0]` e `[0,0,1]`, e nenhum domina o outro.

**2. Um par que o script classificou como concorrente. Faz sentido?**

`#2 agencia-1 CRIACAO_CONTA [0,1,0]  ||  #4 agencia-0 TRANSFERENCIA_DEBITO [2,0,0]`. Faz sentido: criar a conta do Bruno na Agência 1 e debitar a conta da Ana na Agência 0 **não têm relação de causa e efeito** — nenhuma mensagem foi trocada entre as duas agências até ali (o vetor `[0,1,0]` tem a posição 0 zerada: a Agência 1 não conhece **nenhum** evento da Agência 0; e o `[2,0,0]` tem a posição 1 zerada: a Agência 0 não conhece nenhum da 1). Curiosamente, pela **hora de parede** a criação vem *antes* do débito — mas isso **não** implica causalidade: são independentes, e é exatamente isso que o vetor prova e o relógio físico não pode provar (relógios de máquinas diferentes não são sincronizados). Já o par débito `[2,0,0]` → crédito `[3,2,0]` **não** aparece na lista: `[2,0,0] ≤ [3,2,0]` em todas as posições, então o débito foi **antes** do crédito (causal).

**3. O algoritmo é O(n²) no número de eventos. É um problema com milhões de eventos? O que fazer para escalar?**

**É um problema:** com 10⁶ eventos são ~5·10¹¹ comparações de vetores — inviável. Formas de melhorar: (a) **só comparar entre agências diferentes** (já faço — na mesma agência os eventos são totalmente ordenados pelo contador próprio); (b) usar a propriedade de Fidge/Mattern: para dois eventos em processos diferentes, `e → f` se decide comparando **uma única posição** (`V(e)[i] ≤ V(f)[i]`, com *i* = processo de *e*), em O(1) em vez de O(N); (c) como os eventos de cada agência são **monotônicos**, dá para achar, por *busca binária*, o primeiro evento de cada outra agência que "conhece" um dado evento — reduzindo a análise a ~O(n log n); (d) análise **sob demanda** ("quem é concorrente de X?" = O(n)) em vez de todos os pares; (e) **janelas/checkpoints** (cortes consistentes) para não comparar eventos muito distantes no tempo; (f) particionar por conta/dia e processar em paralelo (map-reduce) ou em *stream*. Na prática, sistemas grandes não fazem análise de pares completa: usam o vetor só onde há risco de conflito.

## Funcionalidade adicional — dead-letter queue com inspeção e reprocessamento (seção 2.1)

**O que faz.** Um crédito que a agência de destino **não consegue aplicar** (o caso da Parte C: a agência reiniciou e perdeu as contas em memória) não é confirmado nem reentregue em loop: é **rejeitado sem reentrega** e o RabbitMQ o encaminha para a dead-letter queue `fila-creditos-mortos`, **retido com todos os dados**. Duas rotas novas (protegidas por JWT):

- `GET /mensagens-mortas` — lista os créditos retidos cuja conta de destino é **desta** agência;
- `POST /mensagens-mortas/reprocessar` — republica esses créditos na exchange. Só saem da dead-letter **depois do *publisher confirm*** (se a republicação falhar, continuam lá); se a conta ainda não existir, o consumidor os rejeita de novo e eles voltam para a fila (**reprocessar é seguro de repetir**); o `idMensagem` original é mantido (o consumidor continua deduplicando) e cada reprocessamento vira um evento local `CREDITO_REMOTO_REPROCESSADO` no log.

**Por que escolhi.** Das opções do roteiro, é a que fecha exatamente o problema que o próprio sprint pede para observar (Parte C, pergunta 1): sem ela, o dinheiro de uma mensagem que "chegou mas não achou a conta" some em silêncio; com ela, fica retido e **recuperável**.

**Evidência** — [`funcionalidade-adicional.png`](evidencias/sprint2/funcionalidade-adicional.png): `GET` lista a mensagem de 200; o 1º reprocessamento (sem a conta) a republica e ela **volta** para a fila; a conta 1 é recriada (500); o 2º reprocessamento a aplica — saldo **500 → 700** e a dead-letter fica vazia. Em [`ordem-invertida.png`](evidencias/sprint2/ordem-invertida.png) ela é usada em um cenário de duas transferências independentes.

**O que a execução real revelou (e foi corrigido):** o 1º reprocessamento devolveu `reprocessadas: 2` para uma única mensagem — a republicada era rejeitada de novo e voltava à mesma fila **enquanto o laço ainda lia**, e o laço a pegava outra vez (em teoria, até o limite de 500). Corrigido para percorrer só o que estava na fila no início (commit `7fae66b`). Também: o evento de reprocessamento agora tem o vetor tomado **antes** de publicar (o consumidor, em outra thread, pode aplicar o crédito antes de a thread voltar de `publicar()`).

**Limitações:** lista/reprocessa no máximo 500 mensagens por chamada; só as da própria agência; o reprocessamento é **manual** (não há retentativa automática com *backoff*); e qualquer usuário autenticado pode chamá-lo (não há autorização por papel — mesma lacuna auth × autorização do Sprint 1).

**Além do mínimo (comportamentos novos, também com testes):** consumidor **idempotente** por `idMensagem`; **estorno do débito** quando o broker recusa a mensagem (503) e falha **retentável** (o mesmo `idOperacao` pode ser reenviado depois que o broker volta); rota inexistente devolve 404 (antes, com token, devolvia 403).

## Continuidade do Sprint 1 e decisões que mudaram

| Item | Estado |
|---|---|
| Particionamento (`id % 3`) | igual — cada agência recusa contas que não são dela |
| JWT | igual e verificado por regressão ([`regressao-jwt.png`](evidencias/sprint2/regressao-jwt.png)): 401 sem token, 200 com token, 401 com token expirado |
| Frontend | continua funcionando ([`regressao-frontend-*.png`](evidencias/sprint2)); o histórico exibe o vetor no lugar do Lamport; a mensagem da transferência entre agências agora diz "publicada (entrega assíncrona)" |
| Idempotência por `idOperacao` e histórico por conta (extras do Sprint 1) | mantidos |
| **Justificativa da Parte F do Sprint 1 sobre a chave `X-Internal-Key`** | **superada:** a rota REST `creditar-remoto` e a chave interna foram **removidas** — o crédito entre agências chega por mensageria. A fronteira de confiança agora é a credencial do RabbitMQ (ver Parte C, pergunta 3) |
| Limitação conhecida do Sprint 1 (débito pendurado quando o destino falha) | **em parte resolvida** (destino fora do ar deixou de ser erro; broker fora do ar estorna) e **em parte adiada** (atomicidade real → Sprint 4) |

## Checklist final de entrega (seção 10 do roteiro)

Conferido item a item a partir de um **clone limpo** do repositório (`git clone` → `mvnw package` com os testes → `npm ci && npm run build`):

- [x] RabbitMQ rodando, exchange `iceibank.eventos` (topic) e 3 filas (uma por agência) configuradas — Parte A; [`rabbitmq-manager-filas.png`](evidencias/sprint2/rabbitmq-manager-filas.png)
- [x] Relógio vetorial substituindo o de Lamport, com as três regras — Parte B; `RelogioVetorialService` + testes
- [x] Transferência entre agências publicada como mensagem e consumida de forma assíncrona — [`transferencia-assincrona.png`](evidencias/sprint2/transferencia-assincrona.png)
- [x] Teste de resiliência reproduzido e documentado, **incluindo a conta ausente** (não só o caminho feliz) — [`resiliencia-fila.png`](evidencias/sprint2/resiliencia-fila.png)
- [x] `MesclarLogs` identificando pares concorrentes (e pares causais) — [`linha-do-tempo-causal.png`](evidencias/sprint2/linha-do-tempo-causal.png)
- [x] JWT e frontend do Sprint 1 continuam funcionando (**regressão verificada, não presumida**) — [`regressao-jwt.png`](evidencias/sprint2/regressao-jwt.png), [`regressao-frontend-transferencia.png`](evidencias/sprint2/regressao-frontend-transferencia.png)
- [x] Pelo menos uma funcionalidade adicional, documentada — dead-letter com reprocessamento; [`funcionalidade-adicional.png`](evidencias/sprint2/funcionalidade-adicional.png)
- [x] Pasta `evidencias/sprint2/` com os 3 prints da seção 4.3 (mais o da funcionalidade adicional e os complementares) — [índice](evidencias/sprint2/README.md)
- [x] `RESPOSTAS.md` atualizado com as questões das seções 6.4, 7.5 e 8.3 e a funcionalidade adicional — este documento
- [x] Atividade de recapitulação (Fluxo de Execução) respondida — [`FLUXO-DE-EXECUCAO.md`](FLUXO-DE-EXECUCAO.md)

**Declaração de uso de IA (nota de transparência do roteiro):** usei o Claude (Anthropic) como apoio para rascunhar, implementar, revisar e testar código e texto ao longo do sprint. Todo o código entregue foi executado e verificado por mim nesta máquina — testes automatizados e execuções reais contra um RabbitMQ real — e consigo explicar e defender qualquer trecho.

---

# Respostas — ICEIBank, Sprint 3 (backend: Bully, histórico e sincronização)

> Este documento cobre as **Partes A a F**: backend em Java/Spring (A, B, C, E) e app Flutter (D, F). Os números do backend vêm de uma execução real das 3 agências (`.\demo-sprint3.ps1`; saída bruta em [`evidencias/sprint3/*.txt`](evidencias/sprint3)); os prints do app vêm do app rodando contra essas mesmas agências (ver "Como os prints do app foram gerados" no fim).

## Decisões de implementação (backend em Java)

- **Onde está:** `bully/BullyService` (eleição, coordenador, heartbeat), `bully/BullyController` (`POST /bully/eleicao`, `POST /bully/coordenador`, `GET /bully/lider`), `ferramentas/HistoricoLideranca` (Parte C) e `ContaService.sincronizarOperacaoPendente` + `POST /contas/{id}/sincronizar` (Parte E).
- **A eleição roda em outra thread.** `receberEleicao` responde 200 na hora ("estou viva") e a eleição própria roda em um executor. Se rodasse na thread HTTP, a resposta só sairia depois da eleição inteira e estouraria o timeout de quem perguntou (que concluiria, errado, que ninguém respondeu). No Node do roteiro isso era automático (`iniciarEleicao()` sem `await`); em Java foi preciso fazer de propósito.
- **Concorrência:** `liderAtual` é `volatile` (escrito pelo heartbeat/eleições, lido pelas threads do Tomcat); `eleicaoEmAndamento` é `AtomicBoolean` com `compareAndSet`, o que impede duas eleições simultâneas na mesma agência.
- **Rotas `/bully/**` são públicas (sem JWT)**, pois as agências não têm usuário entre si e o app precisa ler a líder (ver pergunta 5.5.3). O resto da API continua exigindo JWT.
- **O vetor atual já existia** (`RelogioVetorialService.valorAtual()`, não incrementa nada) — usei ele no lugar de criar `obterVetorAtual`; e `Vetores.comparar` (Sprint 2) no lugar de um novo `compararVetores`.
- **`GET /contas/{id}` agora devolve também `vetorAtual`** (campo a mais, o frontend web ignora — sem regressão).

## Parte A — Mensagens de eleição e coordenador

Evidência: [`eleicao-inicial.png`](evidencias/sprint3/eleicao-inicial.png) — as 3 agências respondem `liderAtual = 2`.

**1. Por que o Bully elege o maior ID? A regra invertida mudaria o resultado?**
Porque o algoritmo só precisa de uma **ordem total** entre os processos que todos conheçam, e o maior ID é a convenção de Garcia-Molina: cada agência só consulta quem tem ID *maior* que o seu, então a que não recebe resposta de ninguém "acima" dela sabe que é a maior ativa. Se a regra fosse invertida (consultar IDs menores, eleger o menor), seria igualmente correto — o importante é que a relação seja total e igual para todos; só mudaria *quem* ganha (a agência 0 em vez da 2) e a direção das mensagens. O ID não carrega "mérito": poderia ser qualquer critério (carga, uptime), desde que comparável e único.

**2. Mais de um `TORNOU_LIDER` na subida: bug ou esperado?**
**Esperado.** No histórico real aparecem 3 `TORNOU_LIDER` da agência 2 em ~300 ms (01:16:02.788, 01:16:03.073 e 01:16:03.090). Cada vez que a 2 recebe uma `ELEICAO_RECEBIDA` (de 0 e de 1), ela inicia a própria eleição, ninguém acima dela responde e ela se declara líder de novo e reanuncia. É a "tempestade" da regra 4 do roteiro: toda agência menor que pergunta provoca uma eleição na maior. Nenhuma outra agência chegou a se declarar líder, e o estado final é idêntico (2 é líder nas três), então o resultado é correto; só há trabalho redundante.

**3. `/bully/eleicao` sem autenticação é um problema de segurança real?**
Para este projeto (trabalho acadêmico, 3 processos em `localhost`) o risco é baixo, mas em um sistema real **é um problema**: qualquer um que ache a URL pode (a) disparar eleições em loop (negação de serviço: cada eleição gera tráfego e eventos de log) ou (b) enviar `POST /bully/coordenador` dizendo que a líder é outra agência e **sequestrar a liderança** — grave no Sprint 4, quando a líder coordenar transações. A mitigação seria autenticar a comunicação entre agências (mTLS ou um segredo compartilhado/JWT de serviço, como era a `X-Internal-Key` do Sprint 1) e restringir `/bully/**` à rede interna; deixei sem porque o próprio roteiro define essas rotas abertas e o app precisa de `GET /bully/lider`.

## Parte B — Heartbeat e failover

Evidência: [`failover.png`](evidencias/sprint3/failover.png) (a líder 2 é derrubada às 22:16:12; às 22:16:22 as agências 0 e 1 concordam que a líder é a **1**) e [`lider-volta.png`](evidencias/sprint3/lider-volta.png) (a 2 volta, inicia eleição ao subir e retoma a liderança — as três voltam a responder `2`). No log: `LIDER_NAO_RESPONDEU` da agência 0 às 01:16:14.71, ~2,5 s depois da queda, e a nova líder anunciada em 25 ms.

**1. Heartbeat de 100 ms ou de 60 s?**
Muito curto (100 ms): cada agência faz ~10 requisições/s à líder (e eleições se somam), o que desperdiça rede/CPU e aumenta **falsos positivos** — uma GC pause ou um pico de latência de 1 s já derruba a "líder" e dispara eleição sem necessidade (instabilidade de liderança). Muito longo (60 s): a rede fica quase livre, mas o sistema pode ficar **até 1 minuto sem líder válida** depois de uma queda, e com Sprint 4 (2PC) isso significaria transações paradas. É o trade-off clássico detecção rápida × sobrecarga/falsos alarmes; o padrão de 3 s (configurável, ver extra) detectou a queda em ~2,5 s.

**2. A agência derrubada que volta "toma" a liderança de volta: é desejável?**
É consequência direta da regra do Bully (o maior ID ativo sempre manda) e simplifica o raciocínio — mas tem custo real: uma **troca de liderança sem necessidade**, com a líder estável sendo destituída justamente por uma agência que acabou de voltar e pode estar com o estado desatualizado. Em um sistema real, se a troca ocorrer no meio de uma operação importante (ex.: a líder coordenando um 2PC), a transação em curso pode ficar com dois coordenadores ou sem nenhum, exigindo recuperação. Sistemas reais tendem a preferir líderes "pegajosos" (Raft só troca de líder quando o atual falha) e a exigir que a recém-chegada primeiro sincronize o estado.

**3. E se a rede estiver só lenta (resposta > 1 s)?**
O `TIMEOUT_MS` de 1 s não distingue "fora do ar" de "lenta": a agência lenta é tratada como morta. Numa eleição, a de ID maior que respondeu tarde é ignorada e quem perguntou se declara líder → **duas líderes ao mesmo tempo** (split-brain) até a de ID maior anunciar a sua (a regra do Bully acaba corrigindo quando ela completa a própria eleição, mas há uma janela de inconsistência). No heartbeat, uma líder lenta é destituída à toa e uma eleição desnecessária acontece. Por isso o timeout é configurável (`BULLY_TIMEOUT_MS`) e deve ficar bem acima da latência normal.

## Parte C — Observando a eleição

Evidência: [`historico-lideranca.png`](evidencias/sprint3/historico-lideranca.png). Linha do tempo real: 2 (subida, 3 vezes), **1** (após a queda da 2), **2** (quando a 2 volta).

**1. Quantas vezes a liderança mudou de mãos na tempestade da subida? Há custo?**
**Nenhuma troca de mãos**: as 3 assunções de liderança na subida foram todas da agência 2 (a mudança entre agências diferentes só aconteceu duas vezes, no failover 2→1 e na volta 1→2). Mas houve **17 eventos de eleição em ~0,5 s** (3 `ELEICAO_INICIADA` da 2, as `ELEICAO_RECEBIDA` e vários `LIDER_ANUNCIADO` repetidos) para 3 agências. O custo é de mensagens HTTP, escrita de log e ticks do relógio vetorial — irrelevante com 3 agências, mas cresce com o quadrado do número de processos no pior caso do Bully (O(n²) mensagens).

## Parte E — Sincronização offline-first no backend

Evidência: [`conflito-sincronizacao.png`](evidencias/sprint3/conflito-sincronizacao.png): leitura da conta devolve `vetorAtual [7,2,13]`; um depósito feito "por fora" avança o vetor para `[8,2,13]`; a sincronização com o vetor antigo recebe **409** com `vetorAtual` e `contaAtual` (saldo 110, o saque de 30 **não** foi aplicado); repetindo com `vetorConhecido = [8,2,13]` o saque é aplicado (saldo 80, vetor `[9,2,13]`). Cobertura automatizada em `ContaServiceTest` (6 testes: igual aplica, antigo dá 409 sem aplicar, reenvio com vetor novo aplica, saque sem saldo não consome tick, entrada inválida, conta inexistente).

**1. Por que comparar o vetor inteiro e não só o saldo?**
Porque o saldo pode ser **igual por coincidência** mesmo com o estado diferente: um depósito de 10 seguido de um saque de 10 devolve o mesmo saldo, mas a conta teve duas operações que o app não viu (e, p.ex., a agência pode ter mudado outros dados, como o histórico). O vetor registra **quantos eventos aconteceram** e, comparando-o, a agência distingue "nada aconteceu" (IGUAIS) de "algo aconteceu" (ANTES/DEPOIS/CONCORRENTES) mesmo quando o saldo não revela nada. Também detecta mudança vinda de outra agência (via mensageria), que avança as outras posições do vetor.

**2. Por que qualquer mudança no vetor é conflito (mesmo de outra conta)? Como ser mais preciso?**
Porque o vetor é **por agência, não por conta**: ele só diz "esta agência teve mais eventos", sem dizer em qual conta. É uma simplificação que gera **falsos conflitos** — e na prática também por eventos que não são operações bancárias: os eventos do Bully (eleições, `LIDER_NAO_RESPONDEU`) também fazem tick no relógio, então uma reeleição invalida os vetores guardados pelos apps (visto na execução: o vetor `[7,2,13]` logo depois da subida já carrega os ticks das eleições). Para ser preciso seria preciso um **vetor/versão por conta** (um contador por conta e por agência, ou um simples número de versão da conta que só cresce quando *aquela* conta muda), e/ou não contar eventos de controle (Bully) no vetor usado para sincronização.

**3. Ao receber 409, o que o app deve fazer?**
Implementado na Parte F e confirmado no app ([`app-conflito.png`](evidencias/sprint3/app-conflito.png)): **não descartar nem reenviar às cegas**; a operação fica como "conflito", o cache é atualizado com o estado real devolvido no 409 e a **pessoa decide** ("Aplicar mesmo assim" / "Descartar"), vendo o saldo real. Em um app bancário, reaplicar automaticamente um saque sobre um saldo que mudou pode deixar a conta negativa ou executar algo que a pessoa já não quer. "Aplicar mesmo assim" usa o `vetorAtual` do 409 como novo `vetorConhecido`. **Exceção deliberada (falso conflito):** se o saldo real da conta é igual ao saldo que a pessoa tinha visto ao decidir, o app repete **uma vez** sozinho com o vetor novo — a decisão dela continua válida e o 409 veio só de eventos que não mexeram na conta (ver 9.6.2).

**Observado na prática (9.6.2):** ao testar o app, derrubei a líder com uma operação offline pendente; a reeleição fez tick no vetor da agência 0 e o 409 apareceu **sem nenhuma mudança no saldo**. É exatamente o falso conflito descrito acima; por isso adicionei a repetição automática condicionada ao saldo (teste `falso conflito` em `app_mobile/test/offline_first_test.dart`).

## Parte D — App Flutter (fluxo bancário + painel da líder)

Código em [`app_mobile/`](app_mobile). Estrutura: `api_client.dart` (único ponto que monta requisições, com JWT e `ApiException` — o equivalente do `httpClient.js`/`AppError.js` do web), `leader_service.dart` (polling do painel), `app_state.dart` (regras e estado, `ChangeNotifier`), `local_store.dart` (Hive), `screens/` e `widgets/`. Login via JWT, saldo, depósito, saque e transferência; erros da API (saldo insuficiente, conta inexistente, 401) aparecem em `SnackBar`. Cada requisição de conta vai para a agência dona dela (`id % 3`, o mesmo particionamento do Sprint 1). Evidências: [`app-lider-atual.png`](evidencias/sprint3/app-lider-atual.png), [`app-failover-antes.png`](evidencias/sprint3/app-failover-antes.png) e [`app-failover.png`](evidencias/sprint3/app-failover.png) (a líder passa de 2 para 1 sozinha, com a troca registrada no próprio painel).

**1. Com que frequência o app consulta `/bully/lider` e qual foi o trade-off?**
A cada **3 segundos**. Mais rápido (ex.: 500 ms) acorda o rádio do celular o tempo todo (bateria e dados) e multiplica as requisições para as agências sem benefício real: o próprio backend só percebe uma queda após o heartbeat (3 s) + timeout (1 s), então o painel não tem como saber *antes* do backend. Mais devagar (ex.: 30 s) economiza bateria, mas o painel ficaria desatualizado durante uma reeleição inteira. Com 3 s o atraso máximo da tela é de cerca de 3 s depois que alguma agência já sabe da nova líder (na execução real: queda às 10:32:17, painel atualizado às 10:32:20). Limitação assumida: o polling **não pausa** quando o app vai para segundo plano (daria para ligar ao ciclo de vida do app com `WidgetsBindingObserver`); e o ideal seria o servidor empurrar a mudança (SSE/WebSocket), que o backend atual não oferece.

**2. Duas agências respondem líderes diferentes numa transição: problema real?**
O app pergunta a **uma agência por vez** (a primeira que responde, começando pela última que respondeu) e mostra a visão dela; ele não cruza respostas. Se a agência consultada ainda não soube da eleição, o painel mostra a líder antiga por uma rodada. Isso se resolve sozinho: no log real, o anúncio de coordenador chega às outras agências em ~25 ms, então a visão errada dura menos que um intervalo de polling. Como a líder é só informativa neste sprint, ver a líder antiga por alguns segundos não causa dano. No Sprint 4 (a líder coordenando 2PC) essa janela seria um problema real **para as agências**, não para o app — o app não deve *decidir* nada com base na líder; quem precisa de consenso forte é o servidor. Se a agência consultada estiver fora do ar o app tenta as outras duas antes de mostrar "nenhuma respondeu" (testado).

**3. Arquitetura do app vs. frontend web (Sprint 1): o que foi reaproveitado e o que mudou?**
*Reaproveitado (conceitos):* a mesma API REST e os mesmos contratos de erro (`{"erro": "..."}`), o JWT em `Authorization: Bearer`, um único cliente HTTP que normaliza erros, a regra de particionamento `id % 3` para escolher a agência, o `idOperacao` (idempotência) nas transferências, mensagens de erro da API mostradas à pessoa. *Pensado diferente por ser mobile:* (a) **rede não confiável é o caso normal**, não a exceção — daí cache local, fila e sincronização (Parte F), que o web nem precisa; (b) o JWT dura 5 min, então a expiração (401) tem que preservar a fila e pedir novo login, em vez de só redirecionar; (c) endereços: no emulador Android as agências estão em `10.0.2.2` (não `localhost`) e o tráfego HTTP sem TLS exige `usesCleartextTraffic`, enquanto no web o problema era o CORS (origem `localhost:5173`); (d) ciclo de vida (segundo plano, rede que cai e volta), telas pequenas e toque; (e) estado em `ChangeNotifier` no lugar dos hooks do React.

## Parte F — App Flutter: modo offline-first

Implementado em `app_state.dart` + `local_store.dart`. Armazenamento local em **Hive** (cache de contas com saldo e `vetorAtual`, fila de pendentes, sessão); fila de pendentes com o vetor conhecido no momento da operação; **UI otimista** (saldo provisório + marca "pendente"); sincronização automática ao reconectar (`connectivity_plus` mais um reenvio a cada 5 s enquanto houver fila, porque a rede pode estar ligada e a agência ainda fora do ar); tratamento visível do 409. Evidências: [`app-offline.png`](evidencias/sprint3/app-offline.png), [`app-sincronizacao.png`](evidencias/sprint3/app-sincronizacao.png), [`app-conflito.png`](evidencias/sprint3/app-conflito.png). Testes em `app_mobile/test/offline_first_test.dart` (13, todos passando).

Detalhes de projeto que importam: (1) várias operações offline partem do mesmo vetor; no envio só a primeira usa o vetor guardado e as seguintes **encadeiam no vetor devolvido pela anterior** (senão a 2ª daria 409 por causa da 1ª); (2) um 409 numa operação **bloqueia as seguintes da mesma conta** até a pessoa decidir; (3) 401 não perde a fila; (4) **transferência não funciona offline** — o endpoint de sincronização só cobre depósito e saque (o roteiro deixa transferência como extensão), então a tela diz "exige conexão" em vez de enfileirar algo que não sincroniza.

**1. Qual biblioteca de armazenamento local e por quê?**
**Hive** (`hive` + `hive_flutter`). O que se guarda é pouco e naturalmente chave→valor (conta por id, uma lista de pendentes, a sessão); Hive não exige esquema nem geração de código (guardo cada valor como texto JSON), é leve e funciona em Android, iOS **e web** — o que permitiu testá-lo também no Chrome (web) durante o desenvolvimento, além do emulador Android. Alternativas consideradas: **sqflite** (SQLite relacional; poderoso, mas não preciso de consultas/joins e não roda no web sem pacote extra), **Drift** (SQL tipado, mas com geração de código e mais peso para este volume), e `shared_preferences` (serve para a sessão, mas não é pensado para uma fila que cresce). Contrapartida: se o volume crescesse (histórico completo de transações, buscas), SQLite/Drift seria a escolha melhor.

**2. O que aconteceu na tela na tarefa 5 (conflito)?**
O app fez um saque de R$ 10 offline e, antes de reconectar, um depósito de R$ 7 foi feito por fora direto na agência. Ao reconectar, a agência recusou com 409. Na tela ([`app-conflito.png`](evidencias/sprint3/app-conflito.png)): um cartão vermelho **"Conflito: Saque de R$ 10 não foi aplicado"**, a explicação (o estado mudou enquanto o app estava sem conexão), o **"Saldo real agora: R$ 226"** (o cache já foi atualizado com o estado verdadeiro, e o saldo provisório deixou de contar o saque), e dois botões: **"Aplicar mesmo assim"** (reenvia usando o vetor atual do 409) e **"Descartar"**; além de um aviso (SnackBar) e a marca de conflito na lista de contas. Escolhi essa abordagem porque, num app bancário, nem descartar em silêncio (a pessoa acha que sacou) nem reaplicar em silêncio (o saldo pode ter mudado o bastante para a decisão original já não fazer sentido) é aceitável: quem tem a informação para decidir é a pessoa, e o app só precisa mostrar o estado real. A repetição automática existe só no caso de **falso conflito** (saldo igual ao que ela viu), descrito em 9.6.3.

**3. Riscos da UI otimista num app bancário e como o design reduz o risco**
O risco é mostrar um saldo que **não existe**: a pessoa vê R$ 219, gasta com base nele, e a agência depois recusa (ou o saldo real era outro) — pode levar a saque sem fundos, decisões erradas ou a crença de que uma operação ocorreu quando ela foi recusada. Mitigações no app: (a) o valor é sempre rotulado **"Saldo provisório — há operações pendentes"** e a linha seguinte mostra o **último saldo confirmado pela agência**; (b) cada operação aparece com a marca **"pendente"** até a agência confirmar; (c) um **saque offline maior que o saldo provisório é recusado na hora**; (d) a agência **revalida tudo** na sincronização (saldo insuficiente vira "operação recusada" visível, conflito vira decisão da pessoa) — o app nunca é a fonte da verdade; (e) só depósito e saque ficam na fila, sem transferência. O que o app não consegue evitar sozinho: outra pessoa/dispositivo mexer na mesma conta enquanto este está offline (por isso existe o 409).

## Como os prints do app foram gerados

Os prints `app-*.png` de [`evidencias/sprint3/`](evidencias/sprint3) são de um **emulador Android real** (AVD `iceibank_pixel`: Pixel 6, Android 35, acelerado por WHPX), com o APK debug do app (`flutter build apk --debug`) instalado, falando com as 3 agências reais em `localhost` (o emulador as enxerga em `10.0.2.2`, o endereço padrão do app no Android). O **modo avião** foi o do próprio Android (`adb shell cmd connectivity airplane-mode enable/disable`; o ícone ✈ aparece na barra de status do print `app-offline.png`); a interação foi feita com `adb shell input` e as capturas com `adb exec-out screencap`. A queda da líder foi feita encerrando a agência 2 com o app aberto. No cenário de conflito, o "outro caminho" foi um depósito direto na agência via API enquanto o app estava em modo avião.

Antes disso eu havia gerado os mesmos prints com o app compilado para **web** no Chrome (viewport 412×860, offline emulado no navegador); esses ficaram guardados em [`evidencias/sprint3/web-chrome/`](evidencias/sprint3/web-chrome) como evidência complementar (mesmo código, outra plataforma). Para refazer no emulador: `app_mobile/README.md`.

## Funcionalidade adicional (seção 2.1) — timeouts do Bully configuráveis por variável de ambiente

O intervalo do heartbeat e o timeout de resposta deixaram de ser fixos no código: `bully.heartbeat-ms` (padrão 3000) e `bully.timeout-ms` (padrão 1000), além de `bully.habilitado` (padrão `true`), via `BullyProperties`. Por serem `@ConfigurationProperties`, aceitam variáveis de ambiente do Spring sem mudar código — por exemplo, para uma demonstração mais rápida em sala:

```powershell
$env:BULLY_HEARTBEAT_MS = "1000"; $env:BULLY_TIMEOUT_MS = "500"; .\iniciar-agencias.ps1
```

`bully.habilitado=false` desliga eleição e heartbeat (usado para isolar a lógica nos testes). Evidência: o comportamento padrão é o de [`failover.png`](evidencias/sprint3/failover.png); o código está em `config/BullyProperties.java` e é lido por `BullyService`.

## Continuidade (Sprints 1–2)

Os 110 testes anteriores continuam passando (suíte completa: 121, com os 11 novos de Bully e sincronização). A autenticação JWT segue exigida em todas as rotas de conta (somente `/bully/**` é público); mensageria e relógio vetorial não foram alterados, apenas o relógio ganhou novos eventos (os do Bully).

**Regressão verificada com RabbitMQ real** (não só presumida). Como esta máquina não tem Docker (exigiria WSL2 e administrador), subi um **RabbitMQ 4.4.0 com Erlang 28 a partir dos `.zip` oficiais**, sem instalador (`iniciar-rabbitmq-sem-docker.ps1`), e rodei as 3 agências do Sprint 3 contra ele. Resultado em [`regressao-mensageria.png`](evidencias/sprint3/regressao-mensageria.png) (texto em `regressao-mensageria.txt`): JWT sem token/inválido/senha errada → 401; contas respeitando `id % 3` (conta de outra agência → 400); transferência **local** concluída; transferência **entre agências** debita na origem (100→50) e credita no destino de forma assíncrona (50→80) pela fila `fila-agencia-1` (1 publicada, 1 entregue, 0 na dead-letter); o **mesmo `idOperacao` repetido não credita de novo** (`repetida:true`, saldo igual); e o **Bully convive com a mensageria** (as 3 agências concordam na líder 2). O `MesclarLogs` do Sprint 2 continua rodando sobre os logs, agora com os eventos do Bully misturados. **Frontend web (Sprint 1)**: `npm ci && npm run build` ok e, rodando no Chrome contra as agências, login, consulta de saldo (R$ 50,00 → "Gustavo — conta 0") e transferência entre agências (mensagem "Transferencia publicada para a agencia de destino") funcionam — [`regressao-frontend-saldo.png`](evidencias/sprint3/regressao-frontend-saldo.png) e [`regressao-frontend-transferencia.png`](evidencias/sprint3/regressao-frontend-transferencia.png). O campo extra `vetorAtual` em `GET /contas/{id}` é ignorado pelo frontend.

*Observação do teste:* durante a regressão uma agência registrou `LIDER_NAO_RESPONDEU` (a líder 2 não respondeu dentro do timeout de 1 s enquanto estava ocupada) e houve uma reeleição que voltou à líder 2 em ~4 s — exatamente o cenário da pergunta 6.4.3 (timeout curto + agência lenta ⇒ eleição desnecessária), agora observado de verdade.

## Checklist parcial do Sprint 3 (backend)

- [x] Mensagens de eleição e coordenador (Parte A) — [`eleicao-inicial.png`](evidencias/sprint3/eleicao-inicial.png)
- [x] Convergência para a mesma líder mesmo com a tempestade inicial
- [x] Heartbeat + reeleição automática sem intervenção (Parte B) — [`failover.png`](evidencias/sprint3/failover.png), [`lider-volta.png`](evidencias/sprint3/lider-volta.png)
- [x] `HistoricoLideranca` / `historico-lideranca.ps1` (Parte C) — [`historico-lideranca.png`](evidencias/sprint3/historico-lideranca.png)
- [x] Endpoint de sincronização com 409 por vetor, incluindo o caminho de conflito (Parte E) — [`conflito-sincronizacao.png`](evidencias/sprint3/conflito-sincronizacao.png)
- [x] Funcionalidade adicional documentada (timeouts configuráveis)
- [x] App Flutter: fluxo bancário completo (login JWT, saldo, depósito, saque, transferência) — Parte D
- [x] Painel da líder atualizado automaticamente, com failover visível na tela — [`app-lider-atual.png`](evidencias/sprint3/app-lider-atual.png), [`app-failover.png`](evidencias/sprint3/app-failover.png)
- [x] Offline-first: Hive, fila de pendentes, UI otimista, sincronização automática — [`app-offline.png`](evidencias/sprint3/app-offline.png), [`app-sincronizacao.png`](evidencias/sprint3/app-sincronizacao.png)
- [x] 409 tratado de forma visível no app — [`app-conflito.png`](evidencias/sprint3/app-conflito.png)
- [x] Perguntas 8.3 e 10.3 respondidas
- [x] Pasta `evidencias/sprint3/` com os 8 prints da seção 4.2 (mais `lider-volta`, `app-failover-antes` e `app-conflito`)
- [x] Prints do app em **emulador Android** (Pixel 6, Android 35) com modo avião do próprio Android — ver "Como os prints do app foram gerados"; os prints equivalentes em Chrome estão em `evidencias/sprint3/web-chrome/`

**Declaração de uso de IA (Sprint 3):** o Claude (Anthropic) foi usado para rascunhar, implementar, testar e documentar o backend (Java) e o app (Flutter). O código foi executado nesta máquina (121 testes de backend e 13 de app passando; execuções reais das 3 agências), e eu preciso conseguir explicar e defender qualquer trecho, em especial o algoritmo de Bully, o uso do vetor na sincronização e a estratégia de conflito do app.


---

# Respostas — ICEIBank, Sprint 4 (Two-Phase Commit, containers e nuvem local)

- **Onde está:** `persistencia/EstadoDuravel` (estado durável), `twopc/ParticipanteService`, `twopc/CoordenadorService`, `twopc/TransferenciaDistribuidaService` (encaminha à líder), `auth/TokenInternoFilter` (rotas internas), `nuvem/` (SNS e outbox), `serverless/` (Lambdas), `localstack/init.sh`, `docker-compose.yml`, `agencia/transacoes.js`.
- **Adaptação para Java:** o roteiro lembra que, no Node, o participante é síncrono e por isso não há corrida. Em Java há várias threads, então **toda leitura e escrita do estado passa por uma única trava** (`EstadoDuravel.transacao`, `synchronized`), que também grava em disco antes de liberar. Nenhuma chamada de rede acontece dentro dela. O teste `transferenciasSimultaneasNuncaGastamMaisDoQueOSaldo` dispara 30 transferências de 100 ao mesmo tempo em um saldo de 1000: exatamente 10 são confirmadas.
- **Duas proteções além do roteiro:** (1) um `ABORT` anota o `txId` em `abortadas`, para um `preparar` atrasado votar `NAO` em vez de prender dinheiro; (2) o `idOperacao` do cliente é gravado junto da transação, então repetir o pedido (mesmo depois de a coordenadora reiniciar) não transfere duas vezes.
- **Mensageria do Sprint 2:** a transferência usa 2PC por padrão; `TRANSFERENCIA_PROTOCOLO=mensageria` volta ao fluxo pelo RabbitMQ (regressão em `testes-sistema/regressao-sprint2.js`). Como as contas agora são persistidas, o conjunto de mensagens já aplicadas também passou a ser gravado, junto com o crédito.

## Parte A — Persistência, containers e rotas internas (5.10)

**1. Por que gravar em um temporário e depois renomear?**
Sobrescrever o arquivo definitivo começa por truncá-lo. Se a agência caísse no meio da escrita, o disco ficaria com um JSON pela metade (ou vazio): perderíamos todas as contas, reservas e decisões, e não apenas a última mudança. Escrevendo em `estado-agencia-N.json.tmp`, fazendo `fsync` (`FileChannel.force(true)`) e só então renomeando (`ATOMIC_MOVE`), em qualquer instante existe um arquivo inteiro: o antigo ou o novo. No meu código, um arquivo ilegível **impede a subida** (começar vazio apagaria o dinheiro), e um `.tmp` deixado por uma escrita interrompida é ignorado (testes em `EstadoDuravelTest`).

**2. E sem o volume? E se um participante perder o disco no meio de um 2PC?**
Sem o volume, `docker compose down` + `up` recria os containers com o disco vazio: todas as contas somem. No meio de uma transação é pior: um participante que votou `SIM` esqueceria a promessa. A reserva desapareceria (o dinheiro poderia ser gasto de novo) e, quando o `COMMIT` chegasse, ele responderia "transação desconhecida" (409). O coordenador reenviaria para sempre, o outro lado já teria aplicado a sua metade, e a soma dos saldos mudaria: a atomicidade estaria quebrada. Se quem perde o disco é o **coordenador**, o "aborto presumido" passaria a responder `ABORT` para uma transação que talvez já tivesse sido confirmada em um dos lados. O 2PC só é correto se o disco de quem prometeu sobreviver.

**3. O relógio vetorial reinicia em `[0,0,0]`. Isso viola a causalidade nos logs?**
Sim, e apareceu nos meus testes. No cenário 3, o log da líder mostra `2PC_PREPARAR_ENVIADO [0,0,8]` e, **depois** do reinício, `2PC_ABORTO_PRESUMIDO [0,0,1]`. Comparando os vetores, o aborto "aconteceu antes" dos pedidos de preparação que o causaram, o que é falso. No cenário 2, a agência 0 registra `2PC_VOTO_SIM [41,22,75]` e depois `2PC_RESOLVIDA_POR_CONSULTA [4,0,0]`. O `MesclarLogs` concluiria a ordem errada. Correção simples: persistir o vetor no mesmo estado durável. Para não gravar em disco a cada evento, dá para gravar um **teto reservado** (por exemplo, "posso usar até 1000") e, ao reiniciar, partir do teto: a própria posição nunca anda para trás. Outra opção é acrescentar um número de época que cresce a cada reinício. Não implementei: o roteiro declara isso como limitação conhecida.

**4. Limites do token compartilhado; o que seria mais robusto?**
Ele só prova que quem chama conhece o segredo, não **qual** agência é. Qualquer agência (ou quem descobrir o token) pode se passar por qualquer outra: anunciar-se líder, mandar `COMMIT` de uma transação de outro coordenador ou preparar débitos. O mesmo segredo vale para todas as rotas, não expira, e trocá-lo exige reiniciar tudo. Sem TLS ele trafega em claro, e quem escuta a rede pode capturá-lo e repetir requisições. O que fiz para reduzir o risco: comparação em tempo constante, a agência **não sobe** sem o token, o `.env` não é versionado e o compose publica as portas só em `127.0.0.1`. Mais robusto: **TLS mútuo** (cada agência com seu certificado, o que dá identidade individual e sigilo), uma **rede privada** em que as rotas internas nem sejam publicadas para fora (idealmente em uma porta separada) e tokens de serviço com validade curta e destinatário.

## Parte B — O participante (6.6)

**1. Por que gravar a promessa antes de responder `SIM`?**
O `SIM` autoriza o coordenador a decidir `COMMIT`. Se a resposta saísse antes da gravação e a agência caísse, o coordenador poderia confirmar a transação, o outro lado aplicaria o crédito, e este participante voltaria sem lembrar de nada: a reserva não existiria (o saldo pode ter sido gasto) e o `COMMIT` seria "desconhecido". No código, `votar()` roda dentro de `estado.transacao`, que só retorna depois do `fsync` e do rename. A falha `participante-apos-votar` cai exatamente depois disso, e o teste confirma que a reserva está lá quando a agência volta.

**2. O que significa ser idempotente aqui? Por que é obrigatório?**
Receber a mesma pergunta ou decisão várias vezes tem o efeito de uma. `preparar` procura a chave `txId:tipo` e devolve o mesmo voto sem reservar de novo; `decidir` só aplica participações em estado `PREPARADO`. É obrigatório porque, quando uma resposta não chega, quem enviou **não sabe** se a mensagem se perdeu na ida ou na volta. A única saída é reenviar, e o coordenador faz isso a cada 3 s. Sem idempotência, um `COMMIT` repetido debitaria duas vezes. A chave inclui o tipo porque, em uma transferência dentro da mesma agência, ela participa duas vezes da mesma transação.

**3. Por que não abortar sozinho por timeout depois de votar `SIM`?**
Porque a ausência da decisão não diz qual foi a decisão. O coordenador pode já ter gravado `COMMIT` e entregue ao outro participante. Se este abortasse por conta própria, o crédito seria aplicado e o débito não: dinheiro criado. Ao votar `SIM` ele abriu mão do direito de decidir; só pode perguntar (`GET /2pc/status/{txId}`) e esperar. Antes de votar, sim, ele pode recusar à vontade.

**4. Por que reservar em vez de debitar na fase 1?**
Debitar já na fase 1 tornaria o efeito visível antes da decisão (o extrato mostraria um saque que pode não acontecer) e exigiria estornar em caso de `ABORT`. Não fazer nada na fase 1 seria pior: com saldo 1000, duas transferências de 700 veriam "1000 disponível", as duas votariam `SIM` e, no `COMMIT`, o saldo ficaria em -400. A reserva trava o valor sem movê-lo: `disponivel = saldo - reservado`, e saque, sincronização offline e outros 2PC só enxergam o disponível.

## Parte C — O coordenador (7.4)

**1. Por que gravar a decisão antes de comunicá-la?**
Se comunicasse primeiro e caísse antes de gravar, um participante poderia ter aplicado o `COMMIT`; ao voltar, o coordenador veria a transação ainda em `PREPARANDO`, aplicaria o aborto presumido e mandaria `ABORT` ao outro. Um lado confirmado e o outro abortado. Gravando antes, a decisão é um fato que sobrevive à queda e que ele sempre repete. No cenário 4 o coordenador cai logo depois de gravar, sem ter enviado nada, e ao voltar completa a transferência.

**2. Por que o aborto presumido é seguro na fase 1, e presumir `COMMIT` não seria?**
Uma transação em `PREPARANDO` não tem decisão gravada. Como nada é enviado antes da gravação, nenhum participante recebeu `COMMIT` nem aplicou coisa alguma; abortar só libera reservas. Presumir `COMMIT` exigiria que todos tivessem votado `SIM`, e isso o coordenador não sabe: os votos ainda não tinham sido gravados, alguém pode ter votado `NAO` ou nem ter recebido o pedido. Confirmar nessas condições creditaria uma conta sem a garantia de que o débito é possível.

**3. A mesma agência como coordenadora e participante causa problema?**
Não. A coordenadora conversa consigo mesma pelas mesmas rotas e com as mesmas regras; o registro de coordenação e o de participação são mapas diferentes do mesmo estado. O cuidado real, em Java, é não segurar a trava do estado durante a chamada HTTP: a requisição a si mesma é atendida por outra thread, que precisa dessa trava, e o resultado seria um impasse. Por isso o coordenador lê o que precisa, solta a trava, chama a rede e depois abre outra transação. Uma queda derruba os dois papéis juntos, e a recuperação funciona porque o aborto presumido (no `@PostConstruct`) roda antes de a agência aceitar requisições.

**4. Comparado ao Sprint 2, o que o 2PC garante e quanto custa?**
O Sprint 2 debitava e depois publicava a mensagem: duas escritas sem atomicidade. Se o destino não tivesse a conta, o dinheiro saía de um lado e parava na dead-letter queue. O 2PC garante **atomicidade**: ou o débito e o crédito acontecem, ou nenhum dos dois. Nos testes, transferir para a conta 99 responde 422 e o saldo de origem não muda. O custo: no mínimo duas idas e voltas por participante mais três gravações com `fsync` (nos cenários, cerca de 100 ms entre `2PC_INICIO` e `2PC_CONCLUIDA`, e até 2 s a mais, o prazo do voto, quando um participante não responde); e **menor disponibilidade**: precisa de líder, coordenador e os dois participantes no ar ao mesmo tempo, enquanto o Sprint 2 aceitava a transferência com o destino parado.

## Parte D — Cenários de falha

Reprodução automática: `node testes-sistema\cenarios-2pc.js` (modo `docker` ou `local`). Antes de cada cenário o script anota os saldos, e ao final confere o invariante: soma das contas 0, 1 e 2 = **1800** e nenhuma reserva presa.

### Registros dos cenários

Execução de 06/12/2026 com `docker compose` (3 containers, cada um com seu volume; a queda é um `Runtime.halt(1)` e o reinício é o `restart: on-failure` do Docker). O mesmo roteiro (`--modo=local`, com 3 processos Java) já tinha sido executado em 30/11/2026 com o mesmo resultado. As linhas de log são cópias do arquivo de eventos de cada agência; as capturas de tela estão em `evidencias/sprint4/` (`falha-participante.png`, `falha-coordenador.png`, `bloqueio.png`) e o relatório completo em `evidencias/sprint4/cenarios-docker.txt`.

| Cenário | O que fiz | O que esperava | O que observei | Invariante |
|---|---|---|---|---|
| 1. Participante fora na fase 1 | Parei a agência 1 e transferi 100 de 0 para 1 | `ABORT` por falta de resposta; reserva liberada | 422 `"Agencia 1 nao respondeu a tempo."`, `pendentesDeConfirmacao:[1]`; ao religar a 1, a reentrega concluiu a transação | 1800, nenhuma reserva |
| 2. `participante-apos-votar` (ag. 0) | A agência 0 cai depois de gravar o `SIM` | Coordenador decide `ABORT`; ao voltar, a 0 pergunta e descobre | 422 `ABORT`; depois do reinício, `2PC_RESOLVIDA_POR_CONSULTA` e `2PC_ABORT_APLICADO` | 1800, nenhuma reserva |
| 3. `coordenador-antes-de-decidir` | A líder cai depois dos votos | Participantes em dúvida; ao voltar, aborto presumido | Cliente recebe 503; os participantes registram o bloqueio e, com a líder de volta, `2PC_ABORTO_PRESUMIDO` e liberação | 1800, nenhuma reserva |
| 4. `coordenador-apos-decidir` | A líder cai com o `COMMIT` gravado e não enviado | A transferência se completa depois do reinício | Cliente recebe 503 e a transferência **acontece**; repetir o mesmo `idOperacao` devolve `repetida:true` sem debitar de novo | 1800, nenhuma reserva |
| 5. Bloqueio | Cenário 3 sem deixar a líder voltar | Dinheiro preso até o coordenador voltar | `reservado:100`, `disponivel:700` com `saldo:800`; saque de 800 recebe 422; o Bully elege a 1, que não resolve a dúvida | Soma mantida; reserva só some quando a 2 volta |

Trechos de log:

```
Cenário 2 (agência 0)
00:01:40.843Z [41,22,75] 2PC_VOTO_SIM {"operacao":"DEBITO","conta":0,"valor":100}
00:01:45.695Z [4,0,0]    2PC_RESOLVIDA_POR_CONSULTA {"decisao":"ABORT"}
00:01:45.702Z [5,0,0]    2PC_ABORT_APLICADO {"operacao":"DEBITO","valor":100}

Cenário 3 (líder, agência 2)
00:02:02.386Z [0,0,8]    2PC_PREPARAR_ENVIADO {"operacao":"CREDITO","para":1}
00:02:06.453Z [0,0,1]    2PC_ABORTO_PRESUMIDO
00:02:07.429Z [56,55,96] 2PC_CONCLUIDA {"decisao":"ABORT"}

Cenário 5 (participantes)
00:02:45.310Z ag.0 [78,88,93]  2PC_VOTO_SIM {"operacao":"DEBITO"}
00:02:46.028Z ag.1 [65,94,93]  2PC_BLOQUEADA_AGUARDANDO_COORDENADOR {"coordenador":2}
00:02:46.855Z ag.0 [81,99,93]  2PC_BLOQUEADA_AGUARDANDO_COORDENADOR {"coordenador":2}
00:03:08.289Z ag.1 [65,102,93] 2PC_ABORT_APLICADO {"operacao":"CREDITO"}
```

Um detalhe observado no cenário 3: um participante em dúvida registra `2PC_BLOQUEADA_AGUARDANDO_COORDENADOR` mesmo quando o coordenador volta sozinho, porque a tarefa de resolução roda enquanto ele ainda está reiniciando. A diferença para o cenário 5 é só a duração do bloqueio.

### Perguntas (8.7)

**1. Cenário 2: o coordenador abortou por timeout, mas o participante votou `SIM`. Por que não há inconsistência?**
Porque o voto `SIM` não é uma decisão, é uma promessa de obedecer a ela. Quem decide é o coordenador, e a decisão dele "vence". Ele não recebeu o voto, contou como `NAO` e gravou `ABORT`; nenhum participante pode aplicar algo sem `COMMIT`. A agência que caiu volta com a participação em `PREPARADO` (a reserva está no disco), pergunta ao coordenador e recebe `ABORT` (`2PC_RESOLVIDA_POR_CONSULTA` no log), liberando a reserva. A reentrega periódica do coordenador também chegaria a ela.

**2. No bloqueio, o problema é de segurança (safety) ou de disponibilidade (liveness)?**
De **liveness**. Nada errado acontece: não há dinheiro criado, perdido ou aplicado pela metade, e a soma continua 1800. O que falha é o progresso: a transação não termina e o valor fica reservado enquanto o coordenador não volta (no teste, o saque do saldo inteiro recebe 422). O 2PC prefere ficar parado a arriscar uma resposta errada.

**3. No cenário 4 o cliente recebe erro, mas a transferência acontece. É aceitável?**
Só se o cliente puder descobrir o resultado. O 503 não significa "não aconteceu", significa "não sei"; um cliente que repetisse às cegas transferiria duas vezes. O que a minha API oferece: (a) repetir com o **mesmo `idOperacao`** devolve o resultado da transação original (`repetida: true`) sem debitar de novo, mesmo após o reinício da coordenadora (verificado no cenário 4); (b) a mensagem do 503 manda conferir o saldo; (c) o **comprovante consultável por `txId`** da Parte F. O que ainda falta: no 503 o cliente não recebe o `txId`; uma rota pública `GET /transferencias/{idOperacao}` fecharia isso. Outra limitação: essa memória do `idOperacao` fica na líder que coordenou; se a liderança mudar antes da repetição, a nova líder não a conhece.

**4. Se o Bully eleger outra líder, quem resolve as transações da antiga?**
Ninguém. O registro da decisão está no disco da antiga coordenadora, e cada participante guarda o id **dela** e pergunta a ela, não à líder atual. A nova líder coordena transações novas, mas não conhece as antigas. Observei isso no cenário 5: com a agência 2 parada, o Bully elegeu a agência 1, que continuou sem resolver a dúvida; a reserva só foi liberada quando a 2 voltou. E seria perigoso a nova líder responder "não conheço, então `ABORT`", porque a antiga pode ter gravado `COMMIT`. O código do roteiro não cobre esse caso. Faltaria replicar o registro das decisões em uma maioria das agências antes de comunicá-las (consenso, como Paxos ou Raft), para qualquer nova líder poder continuar, ou ao menos um protocolo de terminação em que os participantes se consultem, que ainda bloqueia quando todos estão em dúvida.

## Parte E — Observabilidade (9.3)

**Execução:** depois de um `COMMIT`, a líder mostra `[coordenador] ... estado=CONCLUIDA decisao=COMMIT` e cada agência envolvida mostra `[participante] ... estado=COMMITADO` (débito na dona da origem, crédito na dona do destino). Durante o bloqueio, os participantes das agências 0 e 1 aparecem como `PREPARADO` e a agência 2 como `fora do ar`; o estado do coordenador (`PREPARANDO`, sem decisão) está no disco dela e só aparece quando volta, já como `ABORT`. O script também mostra a caixa de saída de eventos que esperam a nuvem.

**1. O estado das transações só cresce. É um problema? Que limpeza propor?**
É. O arquivo inteiro é regravado a cada mudança, então cada transação antiga deixa todas as próximas mais caras, e o disco cresce sem limite. Política: o coordenador só pode apagar uma transação `CONCLUIDA` (todos confirmaram); o participante só pode apagar as já `COMMITADO`/`ABORTADO`. O cuidado com o aborto presumido: apagar um `COMMIT` cedo demais faria o coordenador responder `ABORT` a um participante atrasado, o pior erro possível. Por isso nunca se apaga uma decisão não confirmada por todos. Também é preciso guardar por um tempo de retenção o `idOperacao` (senão uma repetição do cliente transfere de novo) e os `txId` abortados (senão um `preparar` atrasado volta a reservar; o participante em dúvida ainda se resolveria, mas o dinheiro ficaria preso por alguns segundos). Antes de apagar, arquivar em um log.

**2. Quando o vetor ajuda mais que o horário de parede?**
Quando os relógios das máquinas divergem ou os eventos são muito próximos. Em containers em máquinas diferentes, um `2PC_VOTO_SIM` pode ter horário "posterior" ao `2PC_DECISAO_COMMIT` que dependeu dele. O vetor prova a ordem causal: se o voto está em `V1` e a decisão em `V2` com `V1 ≤ V2`, o voto influenciou a decisão. Ele também mostra quando **não** há relação: no cenário de timeout, se o `2PC_DECISAO_ABORT` for concorrente ao `2PC_VOTO_SIM`, o coordenador decidiu sem ter visto o voto, o que o horário sozinho não diz. A ressalva é a da pergunta A3: como o vetor não é persistido, essa leitura só vale para eventos sem um reinício entre eles.

## Parte F — Nuvem local (10.7)

**1. Onde está a idempotência da `gerar-comprovante`, e quando a mensagem chega duas vezes?**
Em `GerarComprovante.processar` e `ArmazemAws.indexarSeNovo`: o `PutItem` usa a condição `attribute_not_exists(txId)` (a `ConditionalCheckFailedException` é tratada como "já existia"), o objeto do S3 tem a chave determinada pelo `txId` (regravar não cria outro), e a data de emissão do primeiro comprovante é reaproveitada. Cenários concretos de duplicata: a Lambda grava S3 e DynamoDB, mas estoura o tempo antes de a SQS apagar a mensagem, que reaparece após o *visibility timeout*; ou, com o meu outbox, a agência publica no SNS e cai antes de apagar o evento da caixa de saída, e publica de novo ao voltar. Teste: `mensagemEntregueDuasVezesNaoDuplicaNemMudaOComprovante`.

**2. Por que `batchItemFailures` em vez de lançar uma exceção?**
Uma exceção faz o lote inteiro voltar para a fila: as mensagens que tinham dado certo seriam processadas de novo (custo e duplicatas), e uma única mensagem inválida faria o lote falhar indefinidamente, bloqueando as boas. Devolvendo só os ids que falharam (com `ReportBatchItemFailures` ligado no *event source mapping*), as demais são apagadas. No teste, um lote com uma mensagem ilegível e outra com falha de S3 devolve exatamente essas duas.

**3. Se a coordenadora cair entre decidir e publicar, o comprovante se perde. É aceitável? E o outbox?**
Para um banco, não: o dinheiro se move e não há comprovante. O **padrão outbox**, que implementei como funcionalidade adicional, resolve: o evento é gravado em `outbox` **na mesma escrita atômica que grava a decisão**, então os dois existem ou nenhum existe. Um processo à parte (`EventosNuvem.despacharPendentes`, a cada 3 s) publica os pendentes e só os apaga depois que o SNS aceita. A entrega vira "pelo menos uma vez", o que a Lambda idempotente absorve. O limite que sobra: o outbox está no disco da coordenadora; enquanto ela estiver fora, o comprovante atrasa (mas não se perde). Um segundo limite apareceu na prática: o outbox garante a entrega **ao SNS**, não ao assinante. Quando criei os recursos no LocalStack, a caixa de saída esvaziou assim que o tópico existiu, antes de a fila ser inscrita nele; o SNS aceitou os eventos e os descartou, porque um tópico sem assinantes não guarda nada. Foram só os eventos velhos dos testes de falha, mas o mesmo aconteceria na AWS real se o publicador subisse antes da infraestrutura. O que fiz a respeito: (1) o `init.sh` cria a fila antes do tópico e inscreve logo em seguida, para a janela ser a menor possível; (2) depois de uma falha, o despachante espera um **tempo de estabilização** (`nuvem.estabilizacao-ms`, 15 s) antes de esvaziar a caixa de saída, o que dá tempo de a infraestrutura ficar completa quando a nuvem volta de uma queda (teste `depoisDeUmaFalhaOSistemaEsperaAEstabilizacaoAntesDeEsvaziarACaixa`). Com isso o print `outbox-apos-volta.png` mostra o comprovante de uma transferência feita com o LocalStack parado passando a existir depois que ele volta. A janela não some por completo (o SNS não informa se há assinantes); a solução definitiva é de ordem de implantação, com a infraestrutura criada antes de a agência ter o ARN do tópico, ou conferir depois, pela API de consulta, se todo `txId` decidido tem comprovante e republicar o que faltar.

**4. Coordenação em containers x comprovante em serverless. Por que o 2PC numa função seria má ideia?**
O comprovante é um bom caso de FaaS: nasce de um evento, é curto, não guarda estado, pode atrasar, escala com o tamanho da fila e custa zero sem uso. O preço é a partida a frio (em Java, alguns segundos na primeira execução), que aqui não importa. A coordenação precisa de um processo de vida longa: estado durável local, tarefas periódicas (reentrega, resolução de dúvida, heartbeat do Bully) e identidade estável, porque os participantes perguntam "ao coordenador". Uma função não tem disco que sobreviva, pode ser encerrada por tempo no meio da fase 2, várias instâncias rodariam em paralelo sem trava comum, e não existe "a mesma instância" para responder depois. Todo o estado teria de ir para um banco externo com escritas condicionais, somando latência a um protocolo que já é lento e que prende dinheiro enquanto espera.

**5. Um aspecto em que a AWS real pode diferir do emulador.**
**Permissões.** No LocalStack, por padrão, o IAM não é aplicado: o papel `lambda-role` do meu `init.sh` não tem nenhuma política e as funções acessam S3, DynamoDB e SQS mesmo assim. Na AWS real elas receberiam `AccessDenied`: seria preciso conceder `sqs:ReceiveMessage`/`DeleteMessage`, `s3:PutObject`/`GetObject`, `dynamodb:PutItem`/`GetItem` e logs; autorizar o SNS na política da fila; e dar ao API Gateway permissão para invocar a Lambda. Também só apareceriam lá: nomes de bucket globalmente únicos, limites de concorrência e de requisições, latência real de rede e de partida a frio, e custo por requisição.

## Funcionalidade adicional — padrão outbox (seção 2.1)

- **O que é:** os eventos de comprovante não se perdem se a coordenadora cair entre decidir e publicar, nem se a nuvem estiver fora do ar. Descrição completa na resposta 3 da Parte F.
- **Onde está:** `nuvem/EventosNuvem` (anotar e despachar), `persistencia/Dados.outbox`, `CoordenadorService` (a decisão e o evento são gravados na mesma transação, inclusive no aborto presumido), `GET /2pc/transacoes` e `transacoes.js` (mostram o que está pendente).
- **Como comparar:** `NUVEM_OUTBOX=false` volta ao envio de "melhor esforço" do roteiro. Os testes `eventoNaoSePerdeSeACoordenadoraCaiEntreDecidirEPublicar` e `semOutboxOEventoSePerdeQuandoACoordenadoraCai` mostram os dois comportamentos.
- **Consequência na tarefa 7 da Parte F:** com o outbox, o comprovante de uma transferência feita com o LocalStack parado **passa a existir** depois que ele volta e os recursos são recriados; sem o outbox, não existiria, porque a publicação falhou uma única vez e ninguém a repete.

**Declaração de uso de IA (Sprint 4):** o Claude (Anthropic) foi usado para implementar, testar e documentar o Sprint 4: o código Java do 2PC, a persistência, as funções Lambda, os arquivos de containers e do LocalStack, os testes e estas respostas, com base no roteiro. Os testes e os cenários foram executados nesta máquina. Preciso conseguir explicar e defender qualquer trecho, em especial as regras do participante e do coordenador, a escrita atômica e o outbox.
