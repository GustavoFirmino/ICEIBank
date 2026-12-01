/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte C (coordenador do 2PC)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.twopc;

import br.pucminas.labdamd.iceibank.agencia.config.DoisPcProperties;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** As duas tarefas periodicas do 2PC: reentrega de decisoes (coordenador) e resolucao de duvida (participante). */
@Component
public class TarefasDoProtocolo {

    private static final Logger log = LoggerFactory.getLogger(TarefasDoProtocolo.class);

    private final ParticipanteService participante;
    private final CoordenadorService coordenador;
    private final DoisPcProperties propriedades;
    // duas threads: um participante lento em uma tarefa nao pode atrasar a outra
    private final ScheduledExecutorService agendador = Executors.newScheduledThreadPool(2, r -> {
        Thread t = new Thread(r, "2pc-tarefas");
        t.setDaemon(true);
        return t;
    });

    public TarefasDoProtocolo(ParticipanteService participante, CoordenadorService coordenador,
                              DoisPcProperties propriedades) {
        this.participante = participante;
        this.coordenador = coordenador;
        this.propriedades = propriedades;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void iniciar() {
        if (!propriedades.tarefasHabilitadas()) {
            return;
        }
        agendar(participante::resolverEmDuvida, "resolucao de duvida");
        agendar(coordenador::reentregarPendentes, "reentrega");
    }

    private void agendar(Runnable tarefa, String nome) {
        agendador.scheduleWithFixedDelay(() -> {
            try {
                tarefa.run();
            } catch (RuntimeException e) {
                log.warn("Falha na tarefa de {} do 2PC", nome, e); // uma excecao nao pode matar o agendamento
            }
        }, 0, propriedades.intervaloMs(), TimeUnit.MILLISECONDS);
    }

    @PreDestroy
    public void encerrar() {
        agendador.shutdownNow();
    }
}
