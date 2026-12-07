/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte D (injecao de falhas)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.twopc;

import br.pucminas.labdamd.iceibank.agencia.config.AgenciaProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;

/**
 * Derruba o processo em um ponto exato do protocolo, UMA unica vez: um arquivo marcador no diretorio de
 * dados impede que a agencia caia de novo toda vez que o Docker a reinicia (loop de quedas).
 *
 * Uso: variavel FALHA_2PC com o nome do ponto (participante-apos-votar, participante-antes-de-aplicar,
 * coordenador-antes-de-decidir, coordenador-apos-decidir). Para repetir, apague /dados/falha-*.
 *
 * Usa halt(), e nao exit(): exit() rodaria os ganchos de encerramento (e esperaria a requisicao em
 * andamento); uma queda de verdade nao avisa ninguem.
 */
@Component
public class FalhaInjetada {

    private static final Logger log = LoggerFactory.getLogger(FalhaInjetada.class);

    private final String pontoAtivo;
    private final Path marcador;
    private final Runnable derrubar;

    @Autowired
    public FalhaInjetada(AgenciaProperties agencia) {
        this(System.getenv("FALHA_2PC"), Paths.get(agencia.dataDir()), agencia.id(),
                () -> Runtime.getRuntime().halt(1));
    }

    public FalhaInjetada(String pontoAtivo, Path diretorio, int idAgencia, Runnable derrubar) {
        this.pontoAtivo = pontoAtivo;
        this.derrubar = derrubar;
        this.marcador = pontoAtivo == null || pontoAtivo.isBlank() ? null
                : diretorio.resolve("falha-" + idAgencia + "-" + pontoAtivo + ".consumida");
    }

    /** Sem falha configurada (testes). */
    public static FalhaInjetada nenhuma() {
        return new FalhaInjetada(null, Paths.get("."), 0, () -> { });
    }

    public void falhar(String ponto) {
        if (marcador == null || !ponto.equals(pontoAtivo) || Files.exists(marcador)) {
            return;
        }
        try {
            Files.createDirectories(marcador.toAbsolutePath().getParent());
            Files.writeString(marcador, Instant.now().toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        log.error("[FALHA INJETADA] {}: derrubando a agencia agora", ponto);
        derrubar.run();
    }
}
