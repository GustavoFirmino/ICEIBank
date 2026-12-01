/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte C (coordenador do 2PC)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.twopc;

import br.pucminas.labdamd.iceibank.agencia.clock.RelogioVetorialService;
import br.pucminas.labdamd.iceibank.agencia.common.exceptions.DadosInvalidosException;
import br.pucminas.labdamd.iceibank.agencia.config.AgenciaProperties;
import br.pucminas.labdamd.iceibank.agencia.eventlog.EventLogService;
import br.pucminas.labdamd.iceibank.agencia.eventlog.TipoEvento;
import br.pucminas.labdamd.iceibank.agencia.nuvem.EventoTransferencia;
import br.pucminas.labdamd.iceibank.agencia.nuvem.EventosNuvem;
import br.pucminas.labdamd.iceibank.agencia.persistencia.Dados;
import br.pucminas.labdamd.iceibank.agencia.persistencia.EstadoDuravel;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;

/**
 * Papel de COORDENADOR no 2PC: conduz a transacao e decide. No ICEIBank e a agencia que o Bully
 * elegeu como lider.
 *
 * Regras: a decisao so vale depois de gravada em disco; COMMIT so se TODOS votaram SIM (sem resposta
 * conta como NAO); a decisao e reenviada ate todos confirmarem; se o coordenador cai antes de decidir,
 * ao voltar aborta (aborto presumido).
 */
@Service
public class CoordenadorService {

    private static final Logger log = LoggerFactory.getLogger(CoordenadorService.class);

    private final AgenciaProperties agencia;
    private final EstadoDuravel estado;
    private final RelogioVetorialService relogio;
    private final EventLogService eventLog;
    private final CanalEntreAgencias canal;
    private final FalhaInjetada falha;
    private final EventosNuvem eventosNuvem;
    private final AtomicBoolean reentregando = new AtomicBoolean(false);
    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "2pc-coordenador");
        t.setDaemon(true);
        return t;
    });

    public CoordenadorService(AgenciaProperties agencia, EstadoDuravel estado, RelogioVetorialService relogio,
                              EventLogService eventLog, CanalEntreAgencias canal, FalhaInjetada falha,
                              EventosNuvem eventosNuvem) {
        this.agencia = agencia;
        this.estado = estado;
        this.relogio = relogio;
        this.eventLog = eventLog;
        this.canal = canal;
        this.falha = falha;
        this.eventosNuvem = eventosNuvem;
    }

    private record Abertura(String txId, Mensagens.ResultadoTransferencia jaExistente) {
    }

    private record RespostaDeVoto(Voto voto, String motivo) {
    }

    public Mensagens.ResultadoTransferencia coordenar(Mensagens.CoordenarRequest pedido) {
        Abertura abertura = estado.transacao(dados -> abrir(dados, pedido));
        if (abertura.jaExistente() != null) {
            return abertura.jaExistente();
        }
        String txId = abertura.txId();
        eventLog.registrar(TipoEvento.DOIS_PC_INICIO, relogio.eventoLocal(), null,
                Map.of("txId", txId, "idOrigem", pedido.idOrigem(), "idDestino", pedido.idDestino(),
                        "valor", pedido.valor()));

        // FASE 1: pergunta a todos, em paralelo, se podem se comprometer
        List<Coordenacao.Envolvido> envolvidos = estado.ler(d -> List.copyOf(d.coordenacoes.get(txId).participantes));
        List<RespostaDeVoto> votos = emParalelo(envolvidos.stream()
                .map(p -> (java.util.function.Supplier<RespostaDeVoto>) () -> pedirVoto(txId, p.agencia, p.operacao))
                .toList());
        falha.falhar("coordenador-antes-de-decidir");

        // DECISAO: gravar em disco e o ponto sem volta da transacao. O evento do comprovante vai junto (outbox).
        Decisao decisao = votos.stream().allMatch(v -> v.voto() == Voto.SIM) ? Decisao.COMMIT : Decisao.ABORT;
        EventoTransferencia evento = estado.transacao(dados -> {
            decidir(dados, txId, decisao, votos);
            return eventosNuvem.anotar(dados, dados.coordenacoes.get(txId), agencia.id());
        });
        eventLog.registrar(decisao == Decisao.COMMIT
                        ? TipoEvento.DOIS_PC_DECISAO_COMMIT : TipoEvento.DOIS_PC_DECISAO_ABORT,
                relogio.eventoLocal(), null, Map.of("txId", txId));
        falha.falhar("coordenador-apos-decidir");
        // notificacao para o comprovante: fora do caminho critico (nao bloqueia nem falha a transferencia)
        eventosNuvem.publicarDecisao(evento);

        // FASE 2: comunica a decisao a todos
        entregarATodos(txId);
        return estado.ler(d -> resumo(d.coordenacoes.get(txId), false));
    }

    private Abertura abrir(Dados dados, Mensagens.CoordenarRequest pedido) {
        if (pedido.idOperacao() != null) {
            // Idempotencia do pedido do cliente, agora duravel. Uma transacao ABORTADA nao teve efeito
            // nenhum, entao o mesmo idOperacao pode ser tentado de novo.
            for (Coordenacao anterior : dados.coordenacoes.values()) {
                if (!pedido.idOperacao().equals(anterior.idOperacao) || anterior.decisao == Decisao.ABORT) {
                    continue;
                }
                Operacao debito = anterior.operacaoDo(Operacao.Tipo.DEBITO);
                Operacao credito = anterior.operacaoDo(Operacao.Tipo.CREDITO);
                if (debito.idConta() != pedido.idOrigem() || credito.idConta() != pedido.idDestino()
                        || debito.valor() != pedido.valor()) {
                    throw new DadosInvalidosException("Este idOperacao ja foi usado em outra transferencia.");
                }
                return new Abertura(anterior.txId, resumo(anterior, true));
            }
        }
        Coordenacao nova = new Coordenacao();
        nova.txId = UUID.randomUUID().toString();
        nova.idOperacao = pedido.idOperacao();
        nova.estado = Coordenacao.Estado.PREPARANDO;
        nova.participantes.add(new Coordenacao.Envolvido(agencia.agenciaResponsavel(pedido.idOrigem()),
                new Operacao(Operacao.Tipo.DEBITO, pedido.idOrigem(), pedido.valor())));
        nova.participantes.add(new Coordenacao.Envolvido(agencia.agenciaResponsavel(pedido.idDestino()),
                new Operacao(Operacao.Tipo.CREDITO, pedido.idDestino(), pedido.valor())));
        dados.coordenacoes.put(nova.txId, nova);
        return new Abertura(nova.txId, null);
    }

    private RespostaDeVoto pedirVoto(String txId, int destino, Operacao operacao) {
        List<Long> vetorEnvio = relogio.aoEnviar();
        eventLog.registrar(TipoEvento.DOIS_PC_PREPARAR_ENVIADO, vetorEnvio, null,
                Map.of("txId", txId, "para", destino, "operacao", operacao.tipo().name(),
                        "conta", operacao.idConta(), "valor", operacao.valor()));
        try {
            Mensagens.VotoResponse resposta = canal.preparar(destino,
                    new Mensagens.PrepararRequest(txId, operacao, agencia.id(), vetorEnvio));
            receber(resposta.vetorEnvio());
            return new RespostaDeVoto(resposta.voto(), resposta.motivo());
        } catch (IOException e) { // sem resposta dentro do prazo conta como voto NAO
            eventLog.registrar(TipoEvento.DOIS_PC_VOTO_TIMEOUT, relogio.eventoLocal(), null,
                    Map.of("txId", txId, "agencia", destino));
            return new RespostaDeVoto(Voto.NAO, "Agencia " + destino + " nao respondeu a tempo.");
        }
    }

    private void decidir(Dados dados, String txId, Decisao decisao, List<RespostaDeVoto> votos) {
        Coordenacao coordenacao = dados.coordenacoes.get(txId);
        for (int i = 0; i < coordenacao.participantes.size(); i++) {
            coordenacao.participantes.get(i).voto = votos.get(i).voto();
            coordenacao.participantes.get(i).motivo = votos.get(i).motivo();
        }
        coordenacao.decisao = decisao;
        coordenacao.estado = Coordenacao.Estado.DECIDIDA;
    }

    private void entregarATodos(String txId) {
        int quantos = estado.ler(d -> d.coordenacoes.get(txId).participantes.size());
        emParalelo(IntStream.range(0, quantos)
                .mapToObj(i -> (java.util.function.Supplier<Boolean>) () -> entregarDecisao(txId, i))
                .toList());
        concluirSeTodosConfirmaram(txId);
    }

    private boolean entregarDecisao(String txId, int indice) {
        record Pendente(int destino, Decisao decisao, boolean confirmou) {
        }
        Pendente pendente = estado.ler(d -> {
            Coordenacao c = d.coordenacoes.get(txId);
            Coordenacao.Envolvido p = c.participantes.get(indice);
            return new Pendente(p.agencia, c.decisao, p.confirmou);
        });
        if (pendente.confirmou()) {
            return true;
        }
        List<Long> vetorEnvio = relogio.aoEnviar();
        try {
            Mensagens.DecidirResponse resposta = canal.decidir(pendente.destino(),
                    new Mensagens.DecidirRequest(txId, pendente.decisao(), vetorEnvio));
            receber(resposta.vetorEnvio());
            if (!resposta.ok()) {
                log.error("Agencia {} recusou a decisao da transacao {}: {}", pendente.destino(), txId, resposta.erro());
                return false;
            }
            eventLog.registrar(TipoEvento.DOIS_PC_DECISAO_ENVIADA, vetorEnvio, null,
                    Map.of("txId", txId, "para", pendente.destino(), "decisao", pendente.decisao().name()));
            estado.alterar(d -> d.coordenacoes.get(txId).participantes.get(indice).confirmou = true);
            return true;
        } catch (IOException e) {
            return false; // participante fora do ar: a reentrega periodica tenta de novo
        }
    }

    private void concluirSeTodosConfirmaram(String txId) {
        Decisao concluida = estado.transacao(d -> {
            Coordenacao c = d.coordenacoes.get(txId);
            if (c.estado == Coordenacao.Estado.DECIDIDA && c.participantes.stream().allMatch(p -> p.confirmou)) {
                c.estado = Coordenacao.Estado.CONCLUIDA;
                return c.decisao;
            }
            return null;
        });
        if (concluida != null) {
            eventLog.registrar(TipoEvento.DOIS_PC_CONCLUIDA, relogio.eventoLocal(), null,
                    Map.of("txId", txId, "decisao", concluida.name()));
        }
    }

    /** Reenvia as decisoes que algum participante ainda nao confirmou. */
    public void reentregarPendentes() {
        if (!reentregando.compareAndSet(false, true)) {
            return;
        }
        try {
            List<String> pendentes = estado.ler(d -> d.coordenacoes.values().stream()
                    .filter(c -> c.estado == Coordenacao.Estado.DECIDIDA)
                    .map(c -> c.txId)
                    .toList());
            pendentes.forEach(this::entregarATodos);
        } finally {
            reentregando.set(false);
        }
    }

    /**
     * Roda UMA vez, na criacao do bean - antes de o servidor aceitar requisicoes. Transacoes que estavam
     * na fase 1 quando a agencia caiu nunca tiveram decisao: sao abortadas ("aborto presumido"). E seguro
     * porque ninguem pode ter recebido COMMIT de uma decisao que nunca foi tomada.
     */
    @PostConstruct
    public void recuperar() {
        List<String> abortadas = estado.transacao(d -> {
            List<String> ids = new ArrayList<>();
            for (Coordenacao c : d.coordenacoes.values()) {
                if (c.estado == Coordenacao.Estado.PREPARANDO) {
                    c.decisao = Decisao.ABORT;
                    c.estado = Coordenacao.Estado.DECIDIDA;
                    eventosNuvem.anotar(d, c, agencia.id()); // publicado pela tarefa periodica
                    ids.add(c.txId);
                }
            }
            return ids;
        });
        for (String txId : abortadas) {
            eventLog.registrar(TipoEvento.DOIS_PC_ABORTO_PRESUMIDO, relogio.eventoLocal(), null, Map.of("txId", txId));
        }
    }

    /** Resposta a um participante em duvida. Transacao desconhecida = ABORT (aborto presumido). */
    public Mensagens.StatusResponse statusDe(String txId) {
        return estado.ler(d -> {
            Coordenacao c = d.coordenacoes.get(txId);
            if (c == null) {
                return new Mensagens.StatusResponse("ABORT", "transacao desconhecida (aborto presumido)");
            }
            return new Mensagens.StatusResponse(c.decisao != null ? c.decisao.name() : "EM_ANDAMENTO", null);
        });
    }

    private static Mensagens.ResultadoTransferencia resumo(Coordenacao c, boolean repetida) {
        List<String> motivos = c.participantes.stream()
                .filter(p -> p.voto == Voto.NAO && p.motivo != null).map(p -> p.motivo).toList();
        List<Integer> pendentes = c.participantes.stream().filter(p -> !p.confirmou).map(p -> p.agencia).toList();
        if (c.decisao == null) {
            return new Mensagens.ResultadoTransferencia(c.txId, "EM_ANDAMENTO", motivos, pendentes, null,
                    "Esta transferencia ainda esta em andamento. Consulte o saldo antes de tentar de novo.", repetida);
        }
        if (c.decisao == Decisao.COMMIT) {
            return new Mensagens.ResultadoTransferencia(c.txId, "COMMIT", motivos, pendentes,
                    "Transferencia concluida (2PC: COMMIT).", null, repetida);
        }
        String porque = motivos.isEmpty() ? "transacao abortada na recuperacao." : String.join(" ", motivos);
        return new Mensagens.ResultadoTransferencia(c.txId, "ABORT", motivos, pendentes, null,
                "Transferencia nao realizada (2PC: ABORT): " + porque, repetida);
    }

    private <T> List<T> emParalelo(List<java.util.function.Supplier<T>> tarefas) {
        List<CompletableFuture<T>> futuros = tarefas.stream()
                .map(t -> CompletableFuture.supplyAsync(t, executor)).toList();
        try {
            return futuros.stream().map(CompletableFuture::join).toList();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException causa) {
                throw causa;
            }
            if (e.getCause() instanceof Error erro) {
                throw erro;
            }
            throw e;
        }
    }

    private void receber(List<Long> vetor) {
        if (vetor != null && vetor.size() == agencia.totalAgencias()) {
            relogio.aoReceber(vetor);
        }
    }

    @PreDestroy
    public void encerrar() {
        executor.shutdownNow();
    }
}
