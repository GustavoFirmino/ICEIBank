// Aluno: Gustavo Pessoa Firmino Duarte
// Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
// Projeto: ICEIBank - Sprint 4 - Parte D (cenarios de falha, de ponta a ponta)
// OFFSET pessoal (2 ultimos digitos da matricula): 47
//
// Roda os 5 cenarios de falha contra as 3 agencias DE VERDADE (HTTP, token interno, queda do processo
// e reinicio) e confere o invariante: a soma dos saldos nunca muda e nenhuma reserva fica presa.
//
// Uso (PowerShell, na raiz do repositorio):
//   node testes-sistema\cenarios-2pc.js --modo=docker     (exige docker compose; usa o .env)
//   node testes-sistema\cenarios-2pc.js --modo=local      (3 processos java -jar; exige o .jar empacotado)
// Com docker dentro do WSL:  $env:DOCKER = "wsl docker"
'use strict';
const { spawn, execFileSync } = require('child_process');
const fs = require('fs');
const path = require('path');

const RAIZ = path.resolve(__dirname, '..');
const MODO = (process.argv.find((a) => a.startsWith('--modo=')) || '--modo=docker').split('=')[1];
const URL_DE = (id) => `http://localhost:${4047 + id}`;
const dorme = (ms) => new Promise((r) => setTimeout(r, ms));
const LIDER = 2;

function lerEnv(nome) {
  try {
    const linha = fs.readFileSync(path.join(RAIZ, '.env'), 'utf8').split(/\r?\n/).find((l) => l.startsWith(`${nome}=`));
    return linha ? linha.slice(nome.length + 1).trim() : '';
  } catch {
    return '';
  }
}
const TOKEN_INTERNO = process.env.TOKEN_INTERNO || lerEnv('TOKEN_INTERNO') || 'token-dos-cenarios';

// ---------------------------------------------------------------- como controlar as agencias

class Local {
  constructor() {
    this.base = path.join(RAIZ, 'agencia', 'target', 'cenarios');
    this.processos = [null, null, null];
    this.saidas = ['', '', ''];
    this.reiniciar = [true, true, true]; // imita o "restart: on-failure"
  }

  async preparar() {
    fs.rmSync(this.base, { recursive: true, force: true });
    for (const id of [0, 1, 2]) this.subirProcesso(id, '');
  }

  subirProcesso(id, falha) {
    const java = process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, 'bin', 'java') : 'java';
    const env = { ...process.env, TOKEN_INTERNO, DATA_DIR: path.join(this.base, `agencia-${id}`), FALHA_2PC: falha };
    const p = spawn(java, ['-Xmx256m', '-jar', path.join('target', 'agencia-1.0.0.jar'),
      `--spring.profiles.active=agencia${id}`, '--jwt.expiration-seconds=3600',
      '--spring.rabbitmq.listener.simple.auto-startup=false'], { cwd: path.join(RAIZ, 'agencia'), env });
    const acumular = (d) => { this.saidas[id] += d.toString(); };
    p.stdout.on('data', acumular);
    p.stderr.on('data', acumular);
    p.on('exit', (codigo) => {
      if (this.processos[id] !== p) return;
      this.processos[id] = null;
      if (codigo !== 0 && this.reiniciar[id]) setTimeout(() => this.subirProcesso(id, falha), 500);
    });
    this.processos[id] = p;
  }

  async parar(id) {
    const p = this.processos[id];
    this.processos[id] = null;
    if (p) {
      p.kill();
      await new Promise((r) => p.once('exit', r));
    }
  }

  async iniciar(id) {
    this.reiniciar[id] = true;
    if (!this.processos[id]) this.subirProcesso(id, '');
  }

  async armarFalha(id, ponto) {
    await this.parar(id);
    const dados = path.join(this.base, `agencia-${id}`);
    for (const f of fs.readdirSync(dados)) if (f.startsWith('falha-')) fs.rmSync(path.join(dados, f));
    this.subirProcesso(id, ponto);
  }

  async desarmarFalha() { /* o marcador impede uma segunda queda */ }

  /** Impede que a agencia volte sozinha depois da proxima queda (cenario do bloqueio). */
  async naoReiniciar(id) { this.reiniciar[id] = false; }

  async manterParada(id) { await this.esperarCair(id); }

  async esperarCair(id) {
    for (let i = 0; i < 100 && this.processos[id]; i++) await dorme(100);
  }

  eventos(id) {
    const arq = path.join(this.base, `agencia-${id}`, `agencia-${id}.jsonl`);
    return fs.existsSync(arq) ? fs.readFileSync(arq, 'utf8').split('\n').filter(Boolean) : [];
  }

  async encerrar() {
    for (const id of [0, 1, 2]) await this.parar(id);
  }
}

class Docker {
  constructor() {
    const partes = (process.env.DOCKER || 'docker').split(' ');
    this.programa = partes[0];
    this.prefixo = partes.slice(1);
    this.env = { ...process.env, FALHA_2PC_0: '', FALHA_2PC_1: '', FALHA_2PC_2: '' };
    if (this.programa === 'wsl') this.env.WSLENV = 'FALHA_2PC_0:FALHA_2PC_1:FALHA_2PC_2';
  }

  compose(...args) {
    return execFileSync(this.programa, [...this.prefixo, 'compose', ...args],
      { cwd: RAIZ, env: this.env, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'], maxBuffer: 64 * 1024 * 1024 });
  }

  async preparar() {
    this.compose('down', '-v'); // estado limpo
    this.compose('up', '-d', '--build', 'rabbitmq', 'agencia-0', 'agencia-1', 'agencia-2');
  }

  async parar(id) { this.compose('stop', `agencia-${id}`); }

  async iniciar(id) { this.compose('start', `agencia-${id}`); }

  async armarFalha(id, ponto) {
    this.compose('exec', '-T', `agencia-${id}`, 'sh', '-c', 'rm -f /dados/falha-*');
    this.env[`FALHA_2PC_${id}`] = ponto;
    this.compose('up', '-d', '--no-deps', `agencia-${id}`); // recria so este container com a variavel
  }

  async desarmarFalha(id) {
    // nao recria o container agora (isso mudaria o cenario): vale na proxima vez
    this.env[`FALHA_2PC_${id}`] = '';
  }

  async naoReiniciar() { /* no docker, quem impede e o "stop" logo depois da queda */ }

  async manterParada(id) {
    for (let i = 0; i < 150; i++) {
      if (this.eventos(id).length && this.compose('logs', '--no-log-prefix', `agencia-${id}`).includes('[FALHA INJETADA]')) break;
      await dorme(100);
    }
    this.compose('stop', `agencia-${id}`);
  }

  eventos(id) {
    try {
      return this.compose('cp', `agencia-${id}:/dados/agencia-${id}.jsonl`, '-').split('\n').filter((l) => l.includes('"tipo"'))
        .map((l) => l.slice(l.indexOf('{')));
    } catch {
      return [];
    }
  }

  async encerrar() { /* deixa as agencias no ar */ }
}

const agencias = MODO === 'local' ? new Local() : new Docker();

// ---------------------------------------------------------------- chamadas

let jwt = '';
async function chamar(id, metodo, rota, corpo, cabecalhos = {}) {
  try {
    const r = await fetch(URL_DE(id) + rota, {
      method: metodo,
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${jwt}`, ...cabecalhos },
      body: corpo ? JSON.stringify(corpo) : undefined,
      signal: AbortSignal.timeout(30000),
    });
    const texto = await r.text();
    return { status: r.status, corpo: texto ? JSON.parse(texto) : null };
  } catch (erro) {
    return { status: 0, corpo: { erro: String(erro.cause?.code || erro.name) } };
  }
}

async function esperarAte(descricao, condicao, ms = 90000) {
  const limite = Date.now() + ms;
  for (;;) {
    if (await condicao()) return;
    if (Date.now() > limite) throw new Error(`Passou do prazo esperando: ${descricao}`);
    await dorme(500);
  }
}

const noAr = async (id) => (await chamar(id, 'GET', '/bully/lider')).status === 200;
const liderVista = async (id) => (await chamar(id, 'GET', '/bully/lider')).corpo?.liderAtual;

async function esperarCluster(lider = LIDER, ids = [0, 1, 2]) {
  await esperarAte(`as agencias ${ids} concordarem que a lider e a ${lider}`, async () => {
    for (const id of ids) if ((await liderVista(id)) !== lider) return false;
    return true;
  });
}

async function entrar() {
  await esperarAte('login', async () => {
    const r = await chamar(0, 'POST', '/auth/login', { username: 'gustavo', password: 'senha123' });
    if (r.status === 200) jwt = r.corpo.token;
    return r.status === 200;
  });
}

const conta = async (id) => (await chamar(id % 3, 'GET', `/contas/${id}`)).corpo;

async function retrato() {
  const contas = [];
  for (const id of [0, 1, 2]) contas.push(await conta(id));
  return {
    soma: contas.reduce((s, c) => s + c.saldo, 0),
    reservado: contas.reduce((s, c) => s + c.reservado, 0),
    texto: contas.map((c) => `conta ${c.id}: saldo ${c.saldo}, reservado ${c.reservado}`).join(' | '),
    contas,
  };
}

// ---------------------------------------------------------------- relatorio

let falhas = 0;
const relatorio = [];
function anotar(texto = '') {
  console.log(texto);
  relatorio.push(texto);
}
function conferir(descricao, ok) {
  anotar(`  [${ok ? 'OK ' : 'FALHOU'}] ${descricao}`);
  if (!ok) falhas++;
}

let marcas = [0, 0, 0];
function marcarLogs() { marcas = [0, 1, 2].map((id) => agencias.eventos(id).length); }
const novos = (id) => agencias.eventos(id).slice(marcas[id]);
const registrou = (id, tipo) => novos(id).some((l) => l.includes(`"${tipo}"`));
function mostrarLog(id, tipos) {
  for (const linha of novos(id)) {
    const e = JSON.parse(linha);
    if (tipos.some((t) => e.tipo.startsWith(t))) {
      anotar(`  log ag.${id}  ${e.horaParede.slice(11, 23)}Z  [${e.timestampVetorial.join(',')}] ${e.tipo} ${JSON.stringify(e.detalhes)}`);
    }
  }
}
const resumo = (r) => `HTTP ${r.status} ${JSON.stringify(r.corpo)}`;
const transferir = (porta, valor, extra = {}) =>
  chamar(porta, 'POST', '/transferencias', { idOrigem: 0, idDestino: 1, valor, ...extra });

async function conferirInvariante(somaEsperada) {
  await esperarAte('nenhuma reserva presa', async () => (await retrato()).reservado === 0).catch(() => {});
  const r = await retrato();
  anotar(`  depois: ${r.texto}`);
  conferir(`soma dos saldos = ${somaEsperada} e nenhuma reserva presa`, r.soma === somaEsperada && r.reservado === 0);
}

async function titulo(texto) {
  await entrar();
  await esperarCluster();
  anotar(`\n=============== ${texto}  (${new Date().toLocaleString('pt-BR')}) ===============`);
  anotar(`  antes:  ${(await retrato()).texto}`);
  marcarLogs();
}

// ---------------------------------------------------------------- cenarios

async function executar() {
  anotar(`ICEIBank - cenarios de falha do 2PC (modo ${MODO}) - ${new Date().toLocaleString('pt-BR')}`);
  await agencias.preparar();
  for (const id of [0, 1, 2]) await esperarAte(`agencia ${id} no ar`, () => noAr(id), 600000);
  await entrar();
  await esperarCluster();
  for (const [id, titular, saldo] of [[0, 'Ana', 1000], [1, 'Bruno', 500], [2, 'Carla', 300]]) {
    const r = await chamar(id, 'POST', '/contas', { id, titular, saldoInicial: saldo });
    if (r.status !== 201) throw new Error(`nao criei a conta ${id}: ${resumo(r)}`);
  }
  const SOMA = 1800;

  await titulo('Rotas internas e caminho normal');
  const semToken = await chamar(0, 'GET', '/2pc/transacoes');
  const comToken = await chamar(0, 'GET', '/2pc/transacoes', null, { 'x-token-interno': TOKEN_INTERNO });
  const semTokenBully = await chamar(0, 'POST', '/bully/coordenador', { liderId: 0, vetorEnvio: [9, 0, 0] });
  conferir(`rota interna sem token: ${semToken.status}; com token: ${comToken.status}`, semToken.status === 401 && comToken.status === 200);
  conferir(`/bully/coordenador sem token: ${semTokenBully.status}`, semTokenBully.status === 401);
  let r = await transferir(0, 100);
  anotar(`  transferencia 0 -> 1 de 100 pela agencia 0 (nao lider): ${resumo(r)}`);
  conferir('200 COMMIT', r.status === 200 && r.corpo.resultado === 'COMMIT');
  conferir('debito e credito aplicados', (await conta(0)).saldo === 900 && (await conta(1)).saldo === 600);
  conferir('a lider (agencia 2) registrou a decisao COMMIT', registrou(LIDER, '2PC_DECISAO_COMMIT'));
  mostrarLog(LIDER, ['2PC_']);
  r = await transferir(0, 99999);
  anotar(`  saldo insuficiente: ${resumo(r)}`);
  conferir('422 ABORT', r.status === 422 && r.corpo.resultado === 'ABORT');
  r = await chamar(0, 'POST', '/transferencias', { idOrigem: 0, idDestino: 99, valor: 50 });
  anotar(`  destino inexistente (conta 99): ${resumo(r)}`);
  conferir('422 ABORT, e o debito nao ficou aplicado', r.status === 422 && (await conta(0)).saldo === 900);
  await conferirInvariante(SOMA);

  await titulo('Cenario 1: participante fora do ar na fase 1 (agencia 1 parada)');
  await agencias.parar(1);
  r = await transferir(0, 100);
  anotar(`  ${resumo(r)}`);
  conferir('422 ABORT por falta de resposta', r.status === 422 && r.corpo.resultado === 'ABORT');
  conferir('reserva da conta 0 liberada', (await conta(0)).reservado === 0);
  await agencias.iniciar(1);
  await esperarAte('agencia 1 voltar', () => noAr(1));
  await dorme(5000);
  mostrarLog(LIDER, ['2PC_VOTO_TIMEOUT', '2PC_DECISAO', '2PC_CONCLUIDA']);
  await conferirInvariante(SOMA);

  await titulo('Cenario 2: participante cai depois de votar SIM (participante-apos-votar, agencia 0)');
  await agencias.armarFalha(0, 'participante-apos-votar');
  await esperarAte('agencia 0 voltar com a falha armada', () => noAr(0));
  await esperarCluster();
  marcarLogs();
  r = await transferir(LIDER, 100);
  anotar(`  ${resumo(r)}`);
  conferir('422 ABORT (o voto nao chegou)', r.status === 422 && r.corpo.resultado === 'ABORT');
  await esperarAte('agencia 0 reiniciar e consultar o coordenador', async () => registrou(0, '2PC_RESOLVIDA_POR_CONSULTA')).catch(() => {});
  conferir('a agencia que caiu descobriu o ABORT perguntando (2PC_RESOLVIDA_POR_CONSULTA)', registrou(0, '2PC_RESOLVIDA_POR_CONSULTA'));
  mostrarLog(0, ['2PC_']);
  await agencias.desarmarFalha(0);
  await esperarAte('agencia 0 no ar', () => noAr(0));
  await conferirInvariante(SOMA);

  await titulo('Cenario 3: coordenador cai ANTES de decidir (coordenador-antes-de-decidir, agencia 2)');
  await agencias.armarFalha(LIDER, 'coordenador-antes-de-decidir');
  await esperarAte('lider voltar com a falha armada', () => noAr(LIDER));
  await esperarCluster();
  marcarLogs();
  r = await transferir(0, 100);
  anotar(`  o cliente (pela agencia 0) recebe: ${resumo(r)}`);
  conferir('503: o cliente nao sabe o resultado', r.status === 503);
  await esperarAte('lider reiniciar e abortar', async () => registrou(LIDER, '2PC_ABORTO_PRESUMIDO'));
  conferir('o coordenador registrou 2PC_ABORTO_PRESUMIDO ao voltar', registrou(LIDER, '2PC_ABORTO_PRESUMIDO'));
  await agencias.desarmarFalha(LIDER);
  await esperarAte('lider no ar', () => noAr(LIDER));
  await conferirInvariante(SOMA);
  mostrarLog(LIDER, ['2PC_']);
  mostrarLog(0, ['2PC_']);

  await titulo('Cenario 4: coordenador cai DEPOIS de decidir COMMIT (coordenador-apos-decidir)');
  await agencias.armarFalha(LIDER, 'coordenador-apos-decidir');
  await esperarAte('lider voltar com a falha armada', () => noAr(LIDER));
  await esperarCluster();
  marcarLogs();
  const antes = [(await conta(0)).saldo, (await conta(1)).saldo];
  const idOperacao = `cenario-4-${Date.now()}`;
  r = await transferir(0, 100, { idOperacao });
  anotar(`  o cliente recebe: ${resumo(r)}`);
  conferir('503, embora a decisao ja estivesse gravada', r.status === 503);
  await esperarAte('a transferencia se completar', async () => (await noAr(LIDER)) && (await conta(1)).saldo === antes[1] + 100);
  conferir('a transferencia se completou depois do erro', (await conta(0)).saldo === antes[0] - 100);
  await agencias.desarmarFalha(LIDER);
  await esperarCluster();
  r = await transferir(0, 100, { idOperacao });
  anotar(`  o cliente repete com o MESMO idOperacao: ${resumo(r)}`);
  conferir('descobre que ja foi feita (repetida=true) e nada e debitado de novo', r.status === 200 && r.corpo.repetida === true && (await conta(0)).saldo === antes[0] - 100);
  await conferirInvariante(SOMA);
  mostrarLog(LIDER, ['2PC_']);

  await titulo('Cenario 5: o BLOQUEIO do 2PC (coordenador cai antes de decidir e nao volta)');
  await agencias.armarFalha(LIDER, 'coordenador-antes-de-decidir');
  await esperarAte('lider voltar com a falha armada', () => noAr(LIDER));
  await esperarCluster();
  marcarLogs();
  await agencias.naoReiniciar(LIDER);
  const pedido = transferir(0, 100);
  await agencias.manterParada(LIDER);
  anotar(`  o cliente recebe: ${resumo(await pedido)}`);
  await agencias.desarmarFalha(LIDER);
  await esperarAte('os participantes avisarem o bloqueio', async () => registrou(0, '2PC_BLOQUEADA_AGUARDANDO_COORDENADOR') && registrou(1, '2PC_BLOQUEADA_AGUARDANDO_COORDENADOR')).catch(() => {});
  await dorme(8000);
  conferir('as agencias 0 e 1 registraram o bloqueio', registrou(0, '2PC_BLOQUEADA_AGUARDANDO_COORDENADOR') && registrou(1, '2PC_BLOQUEADA_AGUARDANDO_COORDENADOR'));
  const presa = await conta(0);
  anotar(`  GET /contas/0 durante o bloqueio: ${JSON.stringify(presa)}`);
  conferir('o dinheiro continua reservado (reservado > 0, disponivel < saldo)', presa.reservado === 100 && presa.disponivel === presa.saldo - 100);
  r = await chamar(0, 'POST', '/contas/0/sacar', { valor: presa.saldo });
  anotar(`  saque que precisaria do dinheiro em duvida: ${resumo(r)}`);
  conferir('saque recusado com 422', r.status === 422);
  anotar(`  enquanto isso o Bully elegeu outra lider: agencia 0 ve ${await liderVista(0)}; a nova lider NAO resolve a duvida`);
  anotar('  node agencia/transacoes.js durante o bloqueio:');
  anotar(execFileSync(process.execPath, [path.join(RAIZ, 'agencia', 'transacoes.js')], { env: { ...process.env, TOKEN_INTERNO }, encoding: 'utf8' }));
  mostrarLog(0, ['2PC_']);
  await agencias.iniciar(LIDER);
  await esperarAte('o coordenador voltar', () => noAr(LIDER));
  await conferirInvariante(SOMA);
  mostrarLog(LIDER, ['2PC_']);
  mostrarLog(1, ['2PC_']);

  anotar(`\nRESULTADO: ${falhas === 0 ? 'todas as verificacoes passaram' : `${falhas} verificacao(oes) falharam`}`);
}

executar()
  .catch((erro) => {
    anotar(`\nERRO: ${erro.message}`);
    falhas++;
    if (agencias.saidas) agencias.saidas.forEach((s, id) => console.log(`--- fim da saida da agencia ${id}\n${s.slice(-2000)}`));
  })
  .finally(async () => {
    await agencias.encerrar();
    const destino = path.join(RAIZ, 'agencia', 'target', `relatorio-cenarios-${MODO}.txt`);
    fs.mkdirSync(path.dirname(destino), { recursive: true });
    fs.writeFileSync(destino, relatorio.join('\n'));
    console.log(`FIM-CENARIOS falhas=${falhas}  relatorio: ${destino}`);
    process.exit(falhas ? 1 : 0);
  });
