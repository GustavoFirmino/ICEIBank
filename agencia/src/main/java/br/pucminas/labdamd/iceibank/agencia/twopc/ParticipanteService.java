/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte B (participante do 2PC)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.twopc;

import br.pucminas.labdamd.iceibank.agencia.clock.RelogioVetorialService;
import br.pucminas.labdamd.iceibank.agencia.common.exceptions.DadosInvalidosException;
import br.pucminas.labdamd.iceibank.agencia.config.AgenciaProperties;
import br.pucminas.labdamd.iceibank.agencia.conta.Conta;
import br.pucminas.labdamd.iceibank.agencia.eventlog.EventLogService;
import br.pucminas.labdamd.iceibank.agencia.eventlog.TipoEvento;
import br.pucminas.labdamd.iceibank.agencia.persistencia.Dados;
import br.pucminas.labdamd.iceibank.agencia.persistencia.EstadoDuravel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Papel de PARTICIPANTE no 2PC: a agencia da conta debitada e a da conta creditada respondem a
 * "preparar" (fase 1) e "decidir" (fase 2).
 *
 * Concorrencia: cada passo que le e altera o estado roda dentro de uma unica transacao do
 * EstadoDuravel (synchronized). Nenhuma chamada de rede acontece dentro dela.
 */
@Service
public class ParticipanteService {

    private static final Logger log = LoggerFactory.getLogger(ParticipanteService.class);

    private final AgenciaProperties agencia;
    private final EstadoDuravel estado;
    private final RelogioVetorialService relogio;
    private final EventLogService eventLog;
    private final CanalEntreAgencias canal;
    private final FalhaInjetada falha;
    private final Set<String> avisouBloqueio = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean resolvendo = new AtomicBoolean(false);

    public ParticipanteService(AgenciaProperties agencia, EstadoDuravel estado, RelogioVetorialService relogio,
                               EventLogService eventLog, CanalEntreAgencias canal, FalhaInjetada falha) {
        this.agencia = agencia;
        this.estado = estado;
        this.relogio = relogio;
        this.eventLog = eventLog;
        this.canal = canal;
        this.falha = falha;
    }

    private record Resultado(Voto voto, String motivo, boolean novo) {
    }

    /**
     * FASE 1: vota. So vota SIM se tem certeza de que conseguira aplicar a operacao; ao votar SIM se
     * COMPROMETE, e a promessa vai para o disco ANTES de a resposta sair.
     */
    public Mensagens.VotoResponse preparar(Mensagens.PrepararRequest requisicao) {
        String txId = requisicao.txId();
        Operacao operacao = requisicao.operacao();
        if (txId == null || txId.isBlank() || operacao == null || operacao.tipo() == null || operacao.valor() <= 0
                || operacao.idConta() < 0) {
            throw new DadosInvalidosException("Informe txId e operacao {tipo DEBITO|CREDITO, idConta, valor > 0}.");
        }
        receber(requisicao.vetorEnvio());

        Resultado resultado = estado.transacao(dados -> votar(dados, requisicao));

        if (resultado.novo()) {
            Map<String, Object> detalhes = new LinkedHashMap<>();
            detalhes.put("txId", txId);
            detalhes.put("operacao", operacao.tipo().name());
            detalhes.put("conta", operacao.idConta());
            detalhes.put("valor", operacao.valor());
            if (resultado.voto() == Voto.SIM) {
                eventLog.registrar(TipoEvento.DOIS_PC_VOTO_SIM, relogio.eventoLocal(), null, detalhes);
                // cai depois de se comprometer (ja gravado) e antes de o voto chegar ao coordenador
                falha.falhar("participante-apos-votar");
            } else {
                detalhes.put("motivo", resultado.motivo());
                eventLog.registrar(TipoEvento.DOIS_PC_VOTO_NAO, relogio.eventoLocal(), null, detalhes);
            }
        }
        return new Mensagens.VotoResponse(resultado.voto(), resultado.motivo(), relogio.aoEnviar());
    }

    private Resultado votar(Dados dados, Mensagens.PrepararRequest requisicao) {
        Operacao operacao = requisicao.operacao();
        String chave = Participacao.chave(requisicao.txId(), operacao.tipo());
        Participacao existente = dados.participacoes.get(chave);
        if (existente != null) { // idempotencia: o coordenador (ou a rede) pode repetir a pergunta
            Voto voto = existente.estado == Participacao.Estado.ABORTADO ? Voto.NAO : Voto.SIM;
            return new Resultado(voto, existente.motivo, false);
        }

        Conta conta = dados.contas.get(operacao.idConta());
        String motivo = null;
        if (dados.abortadas.contains(requisicao.txId())) {
            motivo = "Transacao ja abortada.";
        } else if (conta == null || !agencia.pertenceAEstaAgencia(operacao.idConta())) {
            motivo = "Conta " + operacao.idConta() + " nao encontrada nesta agencia.";
        } else if (operacao.tipo() == Operacao.Tipo.DEBITO && conta.saldoDisponivel() < operacao.valor()) {
            motivo = "Saldo insuficiente na conta " + operacao.idConta() + ".";
        }

        if (motivo != null) {
            dados.participacoes.put(chave, new Participacao(requisicao.txId(), requisicao.coordenador(), operacao,
                    Participacao.Estado.ABORTADO, motivo));
            return new Resultado(Voto.NAO, motivo, true);
        }
        if (operacao.tipo() == Operacao.Tipo.DEBITO) {
            conta.reservar(operacao.valor()); // o dinheiro fica travado ate a decisao
        }
        dados.participacoes.put(chave, new Participacao(requisicao.txId(), requisicao.coordenador(), operacao,
                Participacao.Estado.PREPARADO, null));
        return new Resultado(Voto.SIM, null, true);
    }

    /** FASE 2: aplica (ou descarta) o que foi preparado. Receber a mesma decisao duas vezes e seguro. */
    public Mensagens.DecidirResponse decidir(Mensagens.DecidirRequest requisicao) {
        String txId = requisicao.txId();
        Decisao decisao = requisicao.decisao();
        if (txId == null || txId.isBlank() || decisao == null) {
            throw new DadosInvalidosException("Informe txId e decisao (COMMIT ou ABORT).");
        }
        receber(requisicao.vetorEnvio());

        List<Participacao> minhas = estado.ler(dados -> dados.participacoes.values().stream()
                .filter(p -> p.txId.equals(txId)).toList());
        if (minhas.isEmpty()) {
            if (decisao == Decisao.ABORT) {
                // nunca preparei: so anoto, para um "preparar" atrasado desta transacao votar NAO
                estado.alterar(dados -> dados.abortadas.add(txId));
                return new Mensagens.DecidirResponse(true, null, relogio.aoEnviar());
            }
            return new Mensagens.DecidirResponse(false, "Transacao desconhecida por este participante.",
                    relogio.aoEnviar());
        }
        if (decisao == Decisao.COMMIT && minhas.stream().anyMatch(p -> p.estado == Participacao.Estado.ABORTADO)) {
            return new Mensagens.DecidirResponse(false, "Este participante nao prometeu aplicar esta transacao.",
                    relogio.aoEnviar());
        }

        falha.falhar("participante-antes-de-aplicar"); // cai com a decisao em maos, sem aplica-la

        List<Operacao> aplicadas = estado.transacao(dados -> aplicar(dados, txId, decisao));
        for (Operacao operacao : aplicadas) {
            TipoEvento tipo = decisao == Decisao.COMMIT
                    ? TipoEvento.DOIS_PC_COMMIT_APLICADO : TipoEvento.DOIS_PC_ABORT_APLICADO;
            eventLog.registrar(tipo, relogio.eventoLocal(), operacao.idConta(),
                    Map.of("txId", txId, "operacao", operacao.tipo().name(), "valor", operacao.valor()));
        }
        avisouBloqueio.remove(txId);
        return new Mensagens.DecidirResponse(true, null, relogio.aoEnviar());
    }

    /** Saldo, reserva e estado da transacao mudam juntos: quem chama grava tudo de uma vez. */
    private List<Operacao> aplicar(Dados dados, String txId, Decisao decisao) {
        if (decisao == Decisao.ABORT) {
            dados.abortadas.add(txId);
        }
        List<Operacao> aplicadas = new ArrayList<>();
        for (Participacao p : dados.participacoes.values()) {
            if (!p.txId.equals(txId) || p.estado != Participacao.Estado.PREPARADO) {
                continue; // ja aplicada: e isso que torna "decidir" idempotente
            }
            Conta conta = dados.contas.get(p.operacao.idConta());
            if (decisao == Decisao.COMMIT) {
                if (p.operacao.tipo() == Operacao.Tipo.DEBITO) {
                    conta.debitarReservado(p.operacao.valor());
                } else {
                    conta.depositar(p.operacao.valor());
                }
                p.estado = Participacao.Estado.COMMITADO;
            } else {
                if (p.operacao.tipo() == Operacao.Tipo.DEBITO) {
                    conta.liberarReserva(p.operacao.valor());
                }
                p.estado = Participacao.Estado.ABORTADO;
            }
            aplicadas.add(p.operacao);
        }
        return aplicadas;
    }

    /**
     * Quem votou SIM e nao recebeu a decisao esta "em duvida": nao pode decidir sozinho. So resta
     * perguntar ao coordenador, repetidamente, ate obter resposta.
     */
    public void resolverEmDuvida() {
        if (!resolvendo.compareAndSet(false, true)) {
            return;
        }
        try {
            Map<String, Integer> emDuvida = estado.ler(dados -> {
                Map<String, Integer> porTx = new LinkedHashMap<>();
                dados.participacoes.values().stream()
                        .filter(p -> p.estado == Participacao.Estado.PREPARADO)
                        .forEach(p -> porTx.put(p.txId, p.coordenador));
                return porTx;
            });
            emDuvida.forEach(this::consultarCoordenador);
        } finally {
            resolvendo.set(false);
        }
    }

    private void consultarCoordenador(String txId, int coordenador) {
        Mensagens.StatusResponse resposta;
        try {
            resposta = canal.status(coordenador, txId);
        } catch (IOException e) {
            if (avisouBloqueio.add(txId)) { // avisa uma vez por transacao, nao a cada tentativa
                eventLog.registrar(TipoEvento.DOIS_PC_BLOQUEADA_AGUARDANDO_COORDENADOR, relogio.eventoLocal(), null,
                        Map.of("txId", txId, "coordenador", coordenador));
            }
            return;
        }
        if ("COMMIT".equals(resposta.decisao()) || "ABORT".equals(resposta.decisao())) {
            Decisao decisao = Decisao.valueOf(resposta.decisao());
            eventLog.registrar(TipoEvento.DOIS_PC_RESOLVIDA_POR_CONSULTA, relogio.eventoLocal(), null,
                    Map.of("txId", txId, "decisao", decisao.name()));
            Mensagens.DecidirResponse r = decidir(new Mensagens.DecidirRequest(txId, decisao, null));
            if (!r.ok()) {
                log.error("Nao foi possivel aplicar a decisao {} da transacao {}: {}", decisao, txId, r.erro());
            }
        }
    }

    private void receber(List<Long> vetor) {
        if (vetor != null && vetor.size() == agencia.totalAgencias()) {
            relogio.aoReceber(vetor);
        }
    }
}
