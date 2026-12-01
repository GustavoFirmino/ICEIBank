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
import br.pucminas.labdamd.iceibank.agencia.twopc.Coordenacao;
import br.pucminas.labdamd.iceibank.agencia.twopc.Operacao;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Notifica a nuvem do resultado de cada transferencia decidida. FORA do caminho critico do 2PC: roda em
 * outra thread, e uma falha so vira uma linha no log (a transferencia nao e afetada).
 */
@Component
public class EventosNuvem {

    private final PublicadorNuvem publicador;
    private final EventLogService eventLog;
    private final RelogioVetorialService relogio;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "nuvem");
        t.setDaemon(true);
        return t;
    });

    public EventosNuvem(PublicadorNuvem publicador, EventLogService eventLog, RelogioVetorialService relogio) {
        this.publicador = publicador;
        this.eventLog = eventLog;
        this.relogio = relogio;
    }

    public static EventoTransferencia eventoDe(Coordenacao c, int coordenador) {
        Operacao debito = c.operacaoDo(Operacao.Tipo.DEBITO);
        Operacao credito = c.operacaoDo(Operacao.Tipo.CREDITO);
        return new EventoTransferencia(c.txId, c.decisao.name(), debito.idConta(), credito.idConta(),
                debito.valor(), coordenador, Instant.now().toString());
    }

    /** Chamado logo depois de a decisao estar gravada. Nao bloqueia e nunca lanca excecao. */
    public void publicarDecisao(EventoTransferencia evento) {
        if (publicador.ativo()) {
            executor.execute(() -> tentarPublicar(evento));
        }
    }

    boolean tentarPublicar(EventoTransferencia evento) {
        try {
            publicador.publicar(evento);
        } catch (RuntimeException erro) {
            eventLog.registrar(TipoEvento.NUVEM_PUBLICACAO_FALHOU, relogio.eventoLocal(), null,
                    Map.of("txId", evento.txId(), "erro", erro.getClass().getSimpleName()));
            return false;
        }
        eventLog.registrar(TipoEvento.NUVEM_EVENTO_PUBLICADO, relogio.eventoLocal(), null,
                Map.of("txId", evento.txId()));
        return true;
    }

    @PreDestroy
    public void encerrar() {
        executor.shutdown();
    }
}
