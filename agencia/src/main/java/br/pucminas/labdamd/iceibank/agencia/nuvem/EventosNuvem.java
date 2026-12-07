/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte F (nuvem local)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.nuvem;

import br.pucminas.labdamd.iceibank.agencia.clock.RelogioVetorialService;
import br.pucminas.labdamd.iceibank.agencia.eventlog.EventLogService;
import br.pucminas.labdamd.iceibank.agencia.eventlog.TipoEvento;
import br.pucminas.labdamd.iceibank.agencia.persistencia.Dados;
import br.pucminas.labdamd.iceibank.agencia.persistencia.EstadoDuravel;
import br.pucminas.labdamd.iceibank.agencia.twopc.Coordenacao;
import br.pucminas.labdamd.iceibank.agencia.twopc.Operacao;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Notifica a nuvem do resultado de cada transferencia decidida. FORA do caminho critico do 2PC: a
 * publicacao roda em outra thread, e uma falha nao afeta a transferencia.
 *
 * Funcionalidade adicional do Sprint 4 - PADRAO OUTBOX (nuvem.outbox=true, o padrao): o evento e
 * gravado no estado duravel NA MESMA escrita atomica que grava a decisao ("caixa de saida"). So sai de
 * la depois que a nuvem o aceitar. Assim, se a coordenadora cair entre decidir e publicar, ou se a
 * nuvem estiver fora do ar, o comprovante nao se perde: e publicado depois. A entrega passa a ser
 * "pelo menos uma vez" (pode repetir se a agencia cair entre publicar e apagar), e por isso a Lambda
 * e idempotente.
 *
 * Com nuvem.outbox=false vale o comportamento do roteiro ("melhor esforco"): falhou, perdeu.
 */
@Component
public class EventosNuvem {

    private final PublicadorNuvem publicador;
    private final EventLogService eventLog;
    private final RelogioVetorialService relogio;
    private final EstadoDuravel estado;
    private final boolean outbox;
    private final Set<String> falhaJaAvisada = ConcurrentHashMap.newKeySet();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "nuvem");
        t.setDaemon(true);
        return t;
    });

    private final long estabilizacaoMs;
    private volatile long proximaTentativaEm = 0;

    /**
     * @param estabilizacaoMs depois de uma falha, o despachante espera este tempo antes de tentar de novo.
     *        Quando a nuvem volta de uma queda, o topico pode existir um instante antes de a fila estar
     *        inscrita nele (e um topico sem assinantes aceita a mensagem e a descarta); a espera da tempo de a
     *        infraestrutura ficar completa antes de a caixa de saida ser esvaziada.
     */
    public EventosNuvem(PublicadorNuvem publicador, EventLogService eventLog, RelogioVetorialService relogio,
                        EstadoDuravel estado, @Value("${nuvem.outbox:true}") boolean outbox,
                        @Value("${nuvem.estabilizacao-ms:15000}") long estabilizacaoMs) {
        this.publicador = publicador;
        this.eventLog = eventLog;
        this.relogio = relogio;
        this.estado = estado;
        this.outbox = outbox;
        this.estabilizacaoMs = estabilizacaoMs;
    }

    private static EventoTransferencia eventoDe(Coordenacao c, int coordenador) {
        Operacao debito = c.operacaoDo(Operacao.Tipo.DEBITO);
        Operacao credito = c.operacaoDo(Operacao.Tipo.CREDITO);
        return new EventoTransferencia(c.txId, c.decisao.name(), debito.idConta(), credito.idConta(),
                debito.valor(), coordenador, Instant.now().toString());
    }

    /**
     * Chamado DENTRO da transacao que grava a decisao: poe o evento na caixa de saida, de forma que
     * decisao e evento vao para o disco juntos.
     *
     * @return o evento (para a publicacao imediata), ou null se a agencia nao usa a nuvem
     */
    public EventoTransferencia anotar(Dados dados, Coordenacao coordenacao, int coordenador) {
        if (!publicador.ativo()) {
            return null;
        }
        EventoTransferencia evento = eventoDe(coordenacao, coordenador);
        if (outbox) {
            dados.outbox.put(evento.txId(), evento);
        }
        return evento;
    }

    /** Chamado depois de a decisao estar gravada. Nao bloqueia e nunca lanca excecao. */
    public void publicarDecisao(EventoTransferencia evento) {
        if (evento == null) {
            return;
        }
        executor.execute(outbox ? this::despacharPendentes : () -> tentarPublicar(evento));
    }

    /** Esvazia a caixa de saida, na ordem das decisoes. Se a nuvem falhar, para e tenta depois. */
    public synchronized void despacharPendentes() {
        if (!publicador.ativo() || !outbox || System.currentTimeMillis() < proximaTentativaEm) {
            return;
        }
        List<EventoTransferencia> pendentes = estado.ler(d -> List.copyOf(d.outbox.values()));
        for (EventoTransferencia evento : pendentes) {
            if (!tentarPublicar(evento)) {
                return;
            }
            estado.alterar(d -> d.outbox.remove(evento.txId()));
        }
    }

    private boolean tentarPublicar(EventoTransferencia evento) {
        try {
            publicador.publicar(evento);
        } catch (RuntimeException erro) {
            proximaTentativaEm = System.currentTimeMillis() + estabilizacaoMs;
            if (falhaJaAvisada.add(evento.txId())) { // um aviso por evento, nao a cada nova tentativa
                eventLog.registrar(TipoEvento.NUVEM_PUBLICACAO_FALHOU, relogio.eventoLocal(), null,
                        Map.of("txId", evento.txId(), "erro", erro.getClass().getSimpleName(),
                                "guardadoNaCaixaDeSaida", outbox));
            }
            return false;
        }
        falhaJaAvisada.remove(evento.txId());
        eventLog.registrar(TipoEvento.NUVEM_EVENTO_PUBLICADO, relogio.eventoLocal(), null,
                Map.of("txId", evento.txId()));
        return true;
    }

    @PreDestroy
    public void encerrar() {
        executor.shutdown();
    }
}
