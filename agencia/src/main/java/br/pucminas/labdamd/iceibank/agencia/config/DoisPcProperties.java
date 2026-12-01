/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte C (coordenador do 2PC)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Prazos do 2PC. Sem resposta dentro de timeoutMs, o voto conta como NAO. */
@ConfigurationProperties(prefix = "doispc")
public record DoisPcProperties(
        @DefaultValue("2000") long timeoutMs,
        @DefaultValue("3000") long intervaloMs,
        @DefaultValue("15000") long timeoutEncaminhamentoMs,
        @DefaultValue("true") boolean tarefasHabilitadas) {
}
