/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Partes B, C e D (testes do 2PC)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.twopc;

import br.pucminas.labdamd.iceibank.agencia.clock.RelogioVetorialService;
import br.pucminas.labdamd.iceibank.agencia.common.exceptions.DadosInvalidosException;
import br.pucminas.labdamd.iceibank.agencia.common.exceptions.SaldoInsuficienteException;
import br.pucminas.labdamd.iceibank.agencia.config.AgenciaProperties;
import br.pucminas.labdamd.iceibank.agencia.conta.Conta;
import br.pucminas.labdamd.iceibank.agencia.eventlog.EventLogService;
import br.pucminas.labdamd.iceibank.agencia.nuvem.EventoTransferencia;
import br.pucminas.labdamd.iceibank.agencia.nuvem.EventosNuvem;
import br.pucminas.labdamd.iceibank.agencia.nuvem.PublicadorNuvem;
import br.pucminas.labdamd.iceibank.agencia.persistencia.EstadoDuravel;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tres agencias de verdade (cada uma com seu arquivo de estado) ligadas por um canal em memoria, que
 * permite deixar uma agencia fora do ar. "Derrubar" uma agencia = descartar os objetos dela;
 * "reiniciar" = reconstrui-los a partir do disco, como um processo novo.
 */
class DoisPhaseCommitTest {

    static class NuvemFalsa implements PublicadorNuvem {
        volatile boolean foraDoAr;
        final List<EventoTransferencia> publicados = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        public boolean ativo() {
            return true;
        }

        @Override
        public void publicar(EventoTransferencia evento) {
            if (foraDoAr) {
                throw new IllegalStateException("nuvem fora do ar");
            }
            publicados.add(evento);
        }
    }

    /** Faz o papel do halt(): interrompe a execucao no ponto exato da falha. */
    static class Queda extends Error {
    }

    @TempDir
    Path pasta;

    private final NuvemFalsa nuvem = new NuvemFalsa();
    private boolean usarOutbox = true;
    private long estabilizacaoNuvemMs = 0;
    private final Set<Integer> foraDoAr = ConcurrentHashMap.newKeySet();
    private final Agencia[] agencias = new Agencia[3];

    class Agencia {
        final int id;
        final EstadoDuravel estado;
        final EventLogService eventLog;
        final ParticipanteService participante;
        final CoordenadorService coordenador;
        final EventosNuvem eventosNuvem;

        Agencia(int id, String pontoDeFalha) {
            this.id = id;
            Path dados = pasta.resolve("agencia-" + id);
            AgenciaProperties propriedades = new AgenciaProperties(id, 3, 4047, List.of("localhost"),
                    dados.toString(), "segredo");
            this.estado = new EstadoDuravel(propriedades);
            this.eventLog = new EventLogService(propriedades, new ObjectMapper().registerModule(new JavaTimeModule()));
            RelogioVetorialService relogio = new RelogioVetorialService(id, 3);
            FalhaInjetada falha = new FalhaInjetada(pontoDeFalha, dados, id, () -> {
                foraDoAr.add(id);
                throw new Queda();
            });
            this.participante = new ParticipanteService(propriedades, estado, relogio, eventLog, canal, falha);
            this.coordenador = new CoordenadorService(propriedades, estado, relogio, eventLog, canal, falha,
                    eventosNuvem = new EventosNuvem(nuvem, eventLog, relogio, estado, usarOutbox,
                            estabilizacaoNuvemMs));
            this.coordenador.recuperar(); // como no @PostConstruct de um processo que acabou de subir
        }
    }

    private final CanalEntreAgencias canal = new CanalEntreAgencias() {
        private Agencia alcancar(int id) throws IOException {
            if (foraDoAr.contains(id)) {
                throw new IOException("agencia " + id + " fora do ar");
            }
            return agencias[id];
        }

        @Override
        public Mensagens.VotoResponse preparar(int id, Mensagens.PrepararRequest r) throws IOException {
            try {
                return alcancar(id).participante.preparar(r);
            } catch (Queda queda) {
                throw new IOException("a agencia caiu no meio do pedido");
            }
        }

        @Override
        public Mensagens.DecidirResponse decidir(int id, Mensagens.DecidirRequest r) throws IOException {
            try {
                return alcancar(id).participante.decidir(r);
            } catch (Queda queda) {
                throw new IOException("a agencia caiu no meio do pedido");
            }
        }

        @Override
        public Mensagens.StatusResponse status(int id, String txId) throws IOException {
            return alcancar(id).coordenador.statusDe(txId);
        }
    };

    private static final int LIDER = 2;

    @BeforeEach
    void subir() {
        for (int id = 0; id < 3; id++) {
            agencias[id] = new Agencia(id, null);
        }
        abrirConta(0, 1000);
        abrirConta(1, 500);
        abrirConta(2, 300);
        abrirConta(3, 0);
    }

    @AfterEach
    void desligar() {
        for (Agencia a : agencias) {
            a.coordenador.encerrar();
            a.eventLog.fechar();
        }
    }

    private void abrirConta(long id, long saldo) {
        agencias[(int) (id % 3)].estado.alterar(d -> d.contas.put(id, new Conta(id, "conta " + id, saldo)));
    }

    private void reiniciar(int id, String pontoDeFalha) {
        agencias[id].coordenador.encerrar();
        agencias[id].eventLog.fechar();
        foraDoAr.remove(id);
        agencias[id] = new Agencia(id, pontoDeFalha);
    }

    private long saldo(long conta) {
        return agencias[(int) (conta % 3)].estado.ler(d -> d.contas.get(conta).saldo());
    }

    private long reservado(long conta) {
        return agencias[(int) (conta % 3)].estado.ler(d -> d.contas.get(conta).reservado());
    }

    private Mensagens.ResultadoTransferencia transferir(long origem, long destino, long valor, String idOperacao) {
        return agencias[LIDER].coordenador.coordenar(
                new Mensagens.CoordenarRequest(origem, destino, valor, idOperacao));
    }

    /** O invariante da Parte D: dinheiro nao e criado nem destruido e nenhuma reserva fica presa. */
    private void conferirInvariante() {
        assertEquals(1800, saldo(0) + saldo(1) + saldo(2) + saldo(3), "a soma dos saldos mudou");
        for (long conta = 0; conta < 4; conta++) {
            assertEquals(0, reservado(conta), "reserva presa na conta " + conta);
        }
    }

    private List<String> eventos(int agencia) throws IOException {
        return Files.readAllLines(pasta.resolve("agencia-" + agencia).resolve("agencia-" + agencia + ".jsonl"));
    }

    private boolean registrou(int agencia, String tipo) throws IOException {
        return eventos(agencia).stream().anyMatch(linha -> linha.contains("\"" + tipo + "\""));
    }

    private void rodadaDeTarefas() {
        for (int id = 0; id < 3; id++) {
            if (!foraDoAr.contains(id)) {
                agencias[id].participante.resolverEmDuvida();
                agencias[id].coordenador.reentregarPendentes();
            }
        }
    }

    // ------------------------------------------------------------ caminho normal

    @Test
    void transferenciaEntreAgenciasComTodosSimEAplicadaDosDoisLados() throws IOException {
        Mensagens.ResultadoTransferencia r = transferir(0, 1, 100, null);

        assertEquals("COMMIT", r.resultado());
        assertTrue(r.pendentesDeConfirmacao().isEmpty());
        assertEquals(900, saldo(0));
        assertEquals(600, saldo(1));
        assertTrue(registrou(LIDER, "2PC_DECISAO_COMMIT"));
        assertTrue(registrou(LIDER, "2PC_CONCLUIDA"));
        assertTrue(registrou(0, "2PC_VOTO_SIM"));
        assertTrue(registrou(1, "2PC_COMMIT_APLICADO"));
        conferirInvariante();
    }

    @Test
    void saldoInsuficienteAbortaSemNenhumEfeito() {
        Mensagens.ResultadoTransferencia r = transferir(0, 1, 5000, null);

        assertEquals("ABORT", r.resultado());
        assertTrue(r.motivos().get(0).contains("Saldo insuficiente"));
        assertEquals(1000, saldo(0));
        assertEquals(500, saldo(1));
        conferirInvariante();
    }

    @Test
    void contaDeDestinoInexistenteNaoDeixaODebitoAplicado() {
        // o caso em que o dinheiro sumia no Sprint 2
        Mensagens.ResultadoTransferencia r = transferir(0, 99, 100, null);

        assertEquals("ABORT", r.resultado());
        assertEquals(1000, saldo(0));
        conferirInvariante();
    }

    @Test
    void transferenciaDentroDaMesmaAgenciaParticipaDuasVezes() {
        assertEquals("COMMIT", transferir(0, 3, 250, null).resultado());

        assertEquals(750, saldo(0));
        assertEquals(250, saldo(3));
        assertEquals(2, (int) agencias[0].estado.ler(d -> d.participacoes.size()));
        conferirInvariante();
    }

    // ------------------------------------------------------------ participante

    @Test
    void prepararReservaOValorEImpedeGastarODinheiroEmDuvida() {
        agencias[0].participante.preparar(new Mensagens.PrepararRequest("t1",
                new Operacao(Operacao.Tipo.DEBITO, 0, 700), LIDER, null));

        assertEquals(1000, saldo(0));
        assertEquals(700, reservado(0));
        assertThrows(SaldoInsuficienteException.class,
                () -> agencias[0].estado.alterar(d -> d.contas.get(0L).sacar(400)));
        Mensagens.VotoResponse segundo = agencias[0].participante.preparar(new Mensagens.PrepararRequest("t2",
                new Operacao(Operacao.Tipo.DEBITO, 0, 400), LIDER, null));
        assertEquals(Voto.NAO, segundo.voto());
    }

    @Test
    void prepararEDecidirRepetidosNaoDuplicamOEfeito() {
        var pedido = new Mensagens.PrepararRequest("t1", new Operacao(Operacao.Tipo.DEBITO, 0, 100), LIDER, null);
        assertEquals(Voto.SIM, agencias[0].participante.preparar(pedido).voto());
        assertEquals(Voto.SIM, agencias[0].participante.preparar(pedido).voto());
        assertEquals(100, reservado(0));

        var commit = new Mensagens.DecidirRequest("t1", Decisao.COMMIT, null);
        assertTrue(agencias[0].participante.decidir(commit).ok());
        assertTrue(agencias[0].participante.decidir(commit).ok());

        assertEquals(900, saldo(0));
        assertEquals(0, reservado(0));
    }

    @Test
    void abortLiberaAReservaESemMexerNoSaldo() {
        agencias[0].participante.preparar(new Mensagens.PrepararRequest("t1",
                new Operacao(Operacao.Tipo.DEBITO, 0, 100), LIDER, null));

        agencias[0].participante.decidir(new Mensagens.DecidirRequest("t1", Decisao.ABORT, null));

        assertEquals(1000, saldo(0));
        assertEquals(0, reservado(0));
    }

    @Test
    void commitDeTransacaoDesconhecidaERecusado() {
        assertFalse(agencias[0].participante.decidir(
                new Mensagens.DecidirRequest("nunca-vi", Decisao.COMMIT, null)).ok());
    }

    @Test
    void prepararQueChegaDepoisDoAbortVotaNaoEmVezDePrenderDinheiro() {
        assertTrue(agencias[0].participante.decidir(
                new Mensagens.DecidirRequest("atrasada", Decisao.ABORT, null)).ok());

        Mensagens.VotoResponse voto = agencias[0].participante.preparar(new Mensagens.PrepararRequest("atrasada",
                new Operacao(Operacao.Tipo.DEBITO, 0, 100), LIDER, null));

        assertEquals(Voto.NAO, voto.voto());
        assertEquals(0, reservado(0));
    }

    // ------------------------------------------------------------ idempotencia do cliente

    @Test
    void mesmoIdOperacaoNaoTransfereDuasVezesNemDepoisDeReiniciarOCoordenador() {
        assertEquals("COMMIT", transferir(0, 1, 100, "op-1").resultado());
        reiniciar(LIDER, null);

        Mensagens.ResultadoTransferencia repetida = transferir(0, 1, 100, "op-1");

        assertEquals("COMMIT", repetida.resultado());
        assertTrue(repetida.repetida());
        assertEquals(900, saldo(0));
        assertThrows(DadosInvalidosException.class, () -> transferir(0, 1, 999, "op-1"));
        conferirInvariante();
    }

    @Test
    void idOperacaoDeUmaTransacaoAbortadaPodeSerTentadoDeNovo() {
        assertEquals("ABORT", transferir(0, 1, 5000, "op-2").resultado());
        agencias[0].estado.alterar(d -> d.contas.get(0L).depositar(10000));

        assertEquals("COMMIT", transferir(0, 1, 5000, "op-2").resultado());
    }

    // ------------------------------------------------------------ cenarios de falha (Parte D)

    @Test
    void cenario1ParticipanteForaDoArNaFase1AbortaELiberaOReservado() throws IOException {
        foraDoAr.add(1);

        Mensagens.ResultadoTransferencia r = transferir(0, 1, 100, null);

        assertEquals("ABORT", r.resultado());
        assertEquals(List.of(1), r.pendentesDeConfirmacao());
        assertEquals(0, reservado(0));
        assertTrue(registrou(LIDER, "2PC_VOTO_TIMEOUT"));

        foraDoAr.remove(1);
        rodadaDeTarefas(); // a reentrega alcanca quem voltou
        assertEquals("ABORT", agencias[LIDER].coordenador.statusDe(r.txId()).decisao());
        conferirInvariante();
    }

    @Test
    void cenario2ParticipanteCaiDepoisDeVotarEDescobreOAbortAoVoltar() throws IOException {
        reiniciar(0, "participante-apos-votar");

        Mensagens.ResultadoTransferencia r = transferir(0, 1, 100, null);

        assertEquals("ABORT", r.resultado());
        reiniciar(0, "participante-apos-votar"); // o marcador impede cair de novo
        assertEquals(100, reservado(0), "a promessa sobreviveu a queda");

        agencias[0].participante.resolverEmDuvida();

        assertTrue(registrou(0, "2PC_RESOLVIDA_POR_CONSULTA"));
        rodadaDeTarefas();
        conferirInvariante();
    }

    @Test
    void participanteQueCaiAntesDeAplicarRecebeADecisaoDeNovo() {
        reiniciar(1, "participante-antes-de-aplicar");

        Mensagens.ResultadoTransferencia r = transferir(0, 1, 100, null);

        assertEquals("COMMIT", r.resultado());
        assertEquals(List.of(1), r.pendentesDeConfirmacao());
        reiniciar(1, "participante-antes-de-aplicar");
        assertEquals(500, saldo(1));

        rodadaDeTarefas();

        assertEquals(600, saldo(1));
        conferirInvariante();
    }

    @Test
    void cenario3CoordenadorCaiAntesDeDecidirEAbortaAoVoltar() throws IOException {
        reiniciar(LIDER, "coordenador-antes-de-decidir");

        assertThrows(Queda.class, () -> transferir(0, 1, 100, null));
        assertEquals(100, reservado(0), "os participantes ficaram em duvida");

        reiniciar(LIDER, "coordenador-antes-de-decidir");
        assertTrue(registrou(LIDER, "2PC_ABORTO_PRESUMIDO"));
        rodadaDeTarefas();

        assertEquals(1000, saldo(0));
        assertEquals(500, saldo(1));
        conferirInvariante();
    }

    @Test
    void cenario4CoordenadorCaiDepoisDeDecidirCommitEATransferenciaSeCompleta() {
        reiniciar(LIDER, "coordenador-apos-decidir");

        assertThrows(Queda.class, () -> transferir(0, 1, 100, "op-4"));
        assertEquals(1000, saldo(0), "ninguem aplicou ainda");

        reiniciar(LIDER, "coordenador-apos-decidir");
        rodadaDeTarefas();

        assertEquals(900, saldo(0));
        assertEquals(600, saldo(1));
        assertTrue(transferir(0, 1, 100, "op-4").repetida(), "quem repete descobre que ja foi feita");
        assertEquals(900, saldo(0));
        conferirInvariante();
    }

    @Test
    void cenario5ComOCoordenadorForaOsParticipantesFicamBloqueados() throws IOException {
        reiniciar(LIDER, "coordenador-antes-de-decidir");
        assertThrows(Queda.class, () -> transferir(0, 1, 100, null));

        rodadaDeTarefas();
        rodadaDeTarefas();

        assertEquals(100, reservado(0), "o dinheiro continua preso");
        assertThrows(SaldoInsuficienteException.class,
                () -> agencias[0].estado.alterar(d -> d.contas.get(0L).sacar(1000)));
        assertEquals(1, eventos(0).stream()
                .filter(l -> l.contains("2PC_BLOQUEADA_AGUARDANDO_COORDENADOR")).count(), "avisa uma vez so");

        reiniciar(LIDER, "coordenador-antes-de-decidir");
        rodadaDeTarefas();
        conferirInvariante();
    }

    // ------------------------------------------------------------ nuvem (Parte F)

    private static void esperar(java.util.function.BooleanSupplier condicao) throws InterruptedException {
        long limite = System.currentTimeMillis() + 3000;
        while (!condicao.getAsBoolean() && System.currentTimeMillis() < limite) {
            Thread.sleep(10);
        }
        assertTrue(condicao.getAsBoolean(), "a condicao nao aconteceu no prazo");
    }

    @Test
    void cadaTransferenciaDecididaGeraUmEventoInclusiveAbortada() throws Exception {
        transferir(0, 1, 100, null);
        transferir(0, 1, 99999, null);

        esperar(() -> nuvem.publicados.size() == 2);

        assertEquals("COMMIT", nuvem.publicados.get(0).resultado());
        assertEquals("ABORT", nuvem.publicados.get(1).resultado());
        assertEquals(100, nuvem.publicados.get(0).valor());
        assertEquals(LIDER, nuvem.publicados.get(0).coordenador());
    }

    @Test
    void comANuvemForaDoArATransferenciaConcluiNormalmente() throws Exception {
        nuvem.foraDoAr = true;

        assertEquals("COMMIT", transferir(0, 1, 100, null).resultado());

        esperar(() -> {
            try {
                return registrou(LIDER, "NUVEM_PUBLICACAO_FALHOU");
            } catch (IOException e) {
                return false;
            }
        });
        conferirInvariante();
    }

    // ------------------------------------------------------------ outbox (funcionalidade adicional)

    private int pendentesNaCaixa() {
        return agencias[LIDER].estado.ler(d -> d.outbox.size());
    }

    @Test
    void eventoNaoSePerdeSeACoordenadoraCaiEntreDecidirEPublicar() {
        reiniciar(LIDER, "coordenador-apos-decidir");
        assertThrows(Queda.class, () -> transferir(0, 1, 100, null));
        assertTrue(nuvem.publicados.isEmpty());

        reiniciar(LIDER, "coordenador-apos-decidir");
        assertEquals(1, pendentesNaCaixa(), "o evento foi gravado junto com a decisao");
        agencias[LIDER].eventosNuvem.despacharPendentes();

        assertEquals(1, nuvem.publicados.size());
        assertEquals("COMMIT", nuvem.publicados.get(0).resultado());
        assertEquals(0, pendentesNaCaixa());
    }

    @Test
    void comANuvemForaOEventoEsperaNaCaixaESaiUmaVezQuandoElaVolta() {
        nuvem.foraDoAr = true;
        transferir(0, 1, 100, null);
        agencias[LIDER].eventosNuvem.despacharPendentes();
        agencias[LIDER].eventosNuvem.despacharPendentes();
        assertEquals(1, pendentesNaCaixa());

        nuvem.foraDoAr = false;
        agencias[LIDER].eventosNuvem.despacharPendentes();
        agencias[LIDER].eventosNuvem.despacharPendentes();

        assertEquals(1, nuvem.publicados.size());
        assertEquals(0, pendentesNaCaixa());
    }

    @Test
    void depoisDeUmaFalhaOSistemaEsperaAEstabilizacaoAntesDeEsvaziarACaixa() {
        estabilizacaoNuvemMs = 60_000; // a nuvem volta de uma queda: da tempo da infraestrutura ficar completa
        reiniciar(LIDER, null);
        nuvem.foraDoAr = true;
        transferir(0, 1, 100, null);
        agencias[LIDER].eventosNuvem.despacharPendentes(); // falha e arma a espera
        nuvem.foraDoAr = false;

        agencias[LIDER].eventosNuvem.despacharPendentes(); // ainda dentro da espera: nao publica

        assertTrue(nuvem.publicados.isEmpty());
        assertEquals(1, pendentesNaCaixa());
    }

    @Test
    void abortoPresumidoTambemGeraEventoDeComprovante() {
        reiniciar(LIDER, "coordenador-antes-de-decidir");
        assertThrows(Queda.class, () -> transferir(0, 1, 100, null));

        reiniciar(LIDER, "coordenador-antes-de-decidir");
        agencias[LIDER].eventosNuvem.despacharPendentes();

        assertEquals("ABORT", nuvem.publicados.get(0).resultado());
    }

    @Test
    void semOutboxOEventoSePerdeQuandoACoordenadoraCai() {
        usarOutbox = false; // o comportamento do roteiro, para comparacao
        reiniciar(LIDER, "coordenador-apos-decidir");
        assertThrows(Queda.class, () -> transferir(0, 1, 100, null));

        reiniciar(LIDER, "coordenador-apos-decidir");
        agencias[LIDER].eventosNuvem.despacharPendentes();
        rodadaDeTarefas();

        assertTrue(nuvem.publicados.isEmpty());
        assertEquals(900, saldo(0), "a transferencia se completa; so o comprovante se perde");
    }

    // ------------------------------------------------------------ concorrencia

    @Test
    void transferenciasSimultaneasNuncaGastamMaisDoQueOSaldo() {
        List<CompletableFuture<Mensagens.ResultadoTransferencia>> pedidos = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            long destino = i % 2 == 0 ? 1 : 2;
            pedidos.add(CompletableFuture.supplyAsync(() -> transferir(0, destino, 100, null)));
        }
        Set<String> resultados = new HashSet<>();
        long commits = pedidos.stream().map(CompletableFuture::join)
                .peek(r -> resultados.add(r.resultado()))
                .filter(r -> r.resultado().equals("COMMIT")).count();

        assertEquals(10, commits, "so cabem 10 transferencias de 100 em um saldo de 1000");
        assertEquals(0, saldo(0));
        conferirInvariante();
    }
}
