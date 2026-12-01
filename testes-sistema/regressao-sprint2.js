// Aluno: Gustavo Pessoa Firmino Duarte
// Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
// Projeto: ICEIBank - Sprint 4 - Continuidade (regressao de JWT, mensageria e Bully)
// OFFSET pessoal (2 ultimos digitos da matricula): 47
//
// Sobe as 3 agencias com TRANSFERENCIA_PROTOCOLO=mensageria (o fluxo do Sprint 2) e confere, contra um
// RabbitMQ de verdade: JWT, publish/subscribe, fila retendo com o destino fora, dead-letter com
// reprocessamento e o Bully. Depois, no modo padrao (2PC), confere que a sincronizacao offline do
// Sprint 3 continua respondendo 409.
//
// Pre-requisitos: RabbitMQ em localhost:5672 e o .jar empacotado.
// Uso:  node testes-sistema\regressao-sprint2.js
'use strict';
const { spawn } = require('child_process');
const fs = require('fs');
const path = require('path');

const RAIZ = path.resolve(__dirname, '..');
const BASE_DADOS = path.join(RAIZ, 'agencia', 'target', 'regressao');
const TOKEN_INTERNO = 'token-da-regressao';
const dorme = (ms) => new Promise((r) => setTimeout(r, ms));
const processos = [null, null, null];
let protocolo = 'mensageria';
let jwt = '';
let falhas = 0;

function subir(id) {
  const java = process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, 'bin', 'java') : 'java';
  const env = { ...process.env, TOKEN_INTERNO, TRANSFERENCIA_PROTOCOLO: protocolo, DATA_DIR: path.join(BASE_DADOS, `agencia-${id}`) };
  const p = spawn(java, ['-Xmx256m', '-jar', path.join('target', 'agencia-1.0.0.jar'), `--spring.profiles.active=agencia${id}`],
    { cwd: path.join(RAIZ, 'agencia'), env, stdio: 'ignore' });
  processos[id] = p;
}

async function parar(id) {
  const p = processos[id];
  processos[id] = null;
  if (p && p.exitCode === null) {
    const saiu = new Promise((r) => p.once('exit', r));
    p.kill();
    await saiu;
  }
}

async function chamar(id, metodo, rota, corpo, token = jwt) {
  try {
    const r = await fetch(`http://localhost:${4047 + id}${rota}`, {
      method: metodo,
      headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
      body: corpo ? JSON.stringify(corpo) : undefined,
      signal: AbortSignal.timeout(20000),
    });
    const texto = await r.text();
    return { status: r.status, corpo: texto ? JSON.parse(texto) : null };
  } catch (erro) {
    return { status: 0, corpo: { erro: String(erro.cause?.code || erro.name) } };
  }
}

async function esperarAte(descricao, condicao, ms = 90000) {
  const limite = Date.now() + ms;
  while (!(await condicao())) {
    if (Date.now() > limite) throw new Error(`Passou do prazo esperando: ${descricao}`);
    await dorme(500);
  }
}

function conferir(descricao, ok) {
  console.log(`  [${ok ? 'OK ' : 'FALHOU'}] ${descricao}`);
  if (!ok) falhas++;
}

const saldo = async (id) => (await chamar(id % 3, 'GET', `/contas/${id}`)).corpo?.saldo;
const lider = async (id) => (await chamar(id, 'GET', '/bully/lider', null, '')).corpo?.liderAtual;

async function subirTodas() {
  for (const id of [0, 1, 2]) subir(id);
  await esperarAte('as 3 agencias com a lider 2', async () => (await lider(0)) === 2 && (await lider(1)) === 2 && (await lider(2)) === 2);
  const r = await chamar(0, 'POST', '/auth/login', { username: 'gustavo', password: 'senha123' });
  jwt = r.corpo.token;
}

async function main() {
  console.log(`Regressao - ${new Date().toLocaleString('pt-BR')}`);
  fs.rmSync(BASE_DADOS, { recursive: true, force: true });
  await subirTodas();

  console.log('\n== Sprint 1: JWT ==');
  conferir('sem token: 401', (await chamar(0, 'GET', '/contas/0', null, '')).status === 401);
  conferir('token invalido: 401', (await chamar(0, 'GET', '/contas/0', null, 'abc.def.ghi')).status === 401);
  for (const [id, titular, inicial] of [[0, 'Ana', 1000], [1, 'Bruno', 500]]) {
    await chamar(id, 'POST', '/contas', { id, titular, saldoInicial: inicial });
  }
  conferir('com token: 200 (token da agencia 0 vale na 1)', (await chamar(1, 'GET', '/contas/1')).status === 200);

  console.log('\n== Sprint 2: publish/subscribe ==');
  let r = await chamar(0, 'POST', '/transferencias', { idOrigem: 0, idDestino: 1, valor: 100, idOperacao: `reg-${Date.now()}` });
  conferir(`transferencia publicada: ${r.status} ${r.corpo?.mensagem}`, r.status === 200 && /publicada/i.test(r.corpo?.mensagem));
  await esperarAte('o credito chegar', async () => (await saldo(1)) === 600, 20000).catch(() => {});
  conferir('credito aplicado de forma assincrona (saldo 600)', (await saldo(1)) === 600);

  console.log('\n== Sprint 2: destino fora do ar (a fila retem) ==');
  await parar(1);
  r = await chamar(0, 'POST', '/transferencias', { idOrigem: 0, idDestino: 1, valor: 50 });
  conferir(`com a agencia 1 parada ainda responde ${r.status}`, r.status === 200);
  subir(1);
  await esperarAte('o credito retido ser aplicado', async () => (await saldo(1)) === 650).catch(() => {});
  conferir('a agencia 1 voltou, a conta sobreviveu (Sprint 4) e o credito retido foi aplicado (650)', (await saldo(1)) === 650);

  console.log('\n== Sprint 2: dead-letter com reprocessamento ==');
  await chamar(0, 'POST', '/transferencias', { idOrigem: 0, idDestino: 4, valor: 30 });
  let mortas = [];
  await esperarAte('a mensagem ir para a dead-letter', async () => {
    mortas = (await chamar(1, 'GET', '/mensagens-mortas')).corpo || [];
    return mortas.some((m) => m.idConta === 4);
  }, 20000).catch(() => {});
  conferir('credito para conta inexistente foi para a dead-letter', mortas.some((m) => m.idConta === 4));
  await chamar(1, 'POST', '/contas', { id: 4, titular: 'Davi', saldoInicial: 0 });
  r = await chamar(1, 'POST', '/mensagens-mortas/reprocessar');
  await esperarAte('o reprocessamento creditar', async () => (await saldo(4)) === 30, 20000).catch(() => {});
  conferir(`reprocessado (${JSON.stringify(r.corpo)}), saldo da conta 4 = 30`, (await saldo(4)) === 30);

  console.log('\n== Sprint 3: Bully (failover e retorno) ==');
  await parar(2);
  await esperarAte('a agencia 1 assumir', async () => (await lider(0)) === 1 && (await lider(1)) === 1, 30000).catch(() => {});
  conferir('lider derrubada: a agencia 1 assumiu', (await lider(0)) === 1);
  subir(2);
  await esperarAte('a agencia 2 retomar', async () => (await lider(0)) === 2 && (await lider(2)) === 2, 90000).catch(() => {});
  conferir('a agencia 2 voltou e retomou a lideranca', (await lider(0)) === 2);

  console.log('\n== Sprint 3: sincronizacao offline-first (modo padrao, 2PC) ==');
  for (const id of [0, 1, 2]) await parar(id);
  protocolo = '2pc';
  await subirTodas();
  const antes = (await chamar(0, 'GET', '/contas/0')).corpo;
  await chamar(0, 'POST', '/contas/0/depositar', { valor: 7 });
  r = await chamar(0, 'POST', '/contas/0/sincronizar', { tipo: 'SAQUE', valor: 5, vetorConhecido: antes.vetorAtual });
  conferir(`vetor antigo: ${r.status} com o estado atual`, r.status === 409 && r.corpo.contaAtual.saldo === antes.saldo + 7);
  r = await chamar(0, 'POST', '/contas/0/sincronizar', { tipo: 'SAQUE', valor: 5, vetorConhecido: r.corpo.vetorAtual });
  conferir(`com o vetor atual: ${r.status}`, r.status === 200 && r.corpo.saldo === antes.saldo + 2);
  conferir('o estado sobreviveu ao reinicio das 3 agencias', antes.saldo === 820);

  console.log(`\nRESULTADO: ${falhas === 0 ? 'sem regressao' : `${falhas} falha(s)`}`);
}

main()
  .catch((erro) => { console.log(`ERRO: ${erro.message}`); falhas++; })
  .finally(async () => {
    for (const id of [0, 1, 2]) await parar(id);
    console.log(`FIM-REGRESSAO falhas=${falhas}`);
    process.exit(falhas ? 1 : 0);
  });
