// Aluno: Gustavo Pessoa Firmino Duarte
// Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
// Projeto: ICEIBank - Sprint 4 - Parte E (observabilidade das transacoes)
// OFFSET pessoal (2 ultimos digitos da matricula): 47
//
// Mostra, para cada agencia, as transacoes 2PC que ela conhece e em que estado estao.
// Uso (PowerShell, na raiz do repositorio):  node agencia\transacoes.js
// O token vem de $env:TOKEN_INTERNO ou do arquivo .env da raiz. As portas sao 4047-4049
// (outra base: $env:PORTA_BASE_HOST).
const fs = require('fs');
const path = require('path');

function tokenInterno() {
  if (process.env.TOKEN_INTERNO) return process.env.TOKEN_INTERNO;
  try {
    const linha = fs.readFileSync(path.join(__dirname, '..', '.env'), 'utf8')
      .split(/\r?\n/).find((l) => l.startsWith('TOKEN_INTERNO='));
    return linha ? linha.slice('TOKEN_INTERNO='.length).trim() : '';
  } catch {
    return '';
  }
}

const BASE = Number(process.env.PORTA_BASE_HOST || 4047);

async function mostrar(id) {
  const url = `http://localhost:${BASE + id}`;
  console.log(`\n=== Agencia ${id} (${url}) ===`);
  let resposta;
  try {
    resposta = await fetch(`${url}/2pc/transacoes`, {
      headers: { 'x-token-interno': tokenInterno() },
      signal: AbortSignal.timeout(2000),
    });
  } catch {
    console.log('  fora do ar');
    return;
  }
  if (!resposta.ok) {
    console.log(`  resposta ${resposta.status} (o token interno esta correto?)`);
    return;
  }
  const { coordenacoes, participacoes, vetor, eventosPendentesNaNuvem = [] } = await resposta.json();
  console.log(`  relogio vetorial: [${vetor.join(', ')}]`);
  if (eventosPendentesNaNuvem.length) {
    console.log(`  caixa de saida: ${eventosPendentesNaNuvem.length} evento(s) esperando a nuvem `
      + `(${eventosPendentesNaNuvem.map((t) => t.slice(0, 8)).join(', ')})`);
  }
  for (const c of coordenacoes) {
    const faltam = c.estado === 'DECIDIDA'
      ? ` (sem confirmacao: ${c.participantes.filter((p) => !p.confirmou).map((p) => `agencia ${p.agencia}`).join(', ')})`
      : '';
    console.log(`  [coordenador]  ${c.txId.slice(0, 8)}  estado=${c.estado.padEnd(10)} decisao=${c.decisao}${faltam}`);
  }
  for (const p of participacoes) {
    const motivo = p.motivo ? `  (${p.motivo})` : '';
    console.log(`  [participante] ${p.txId.slice(0, 8)}  ${p.operacao.tipo.padEnd(7)} conta ${p.operacao.idConta} `
      + `valor ${p.operacao.valor}  estado=${p.estado}${motivo}`);
  }
  if (coordenacoes.length + participacoes.length === 0) console.log('  (nenhuma transacao)');
}

(async () => {
  for (const id of [0, 1, 2]) await mostrar(id);
})();
