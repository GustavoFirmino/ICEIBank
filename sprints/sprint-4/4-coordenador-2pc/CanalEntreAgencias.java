/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte B (participante do 2PC)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.twopc;

import java.io.IOException;

/**
 * Como uma agencia fala 2PC com outra. A implementacao real e HTTP (CanalHttp); os testes usam uma
 * em memoria, para simular agencia fora do ar sem rede. IOException = sem resposta no prazo.
 */
public interface CanalEntreAgencias {

    Mensagens.VotoResponse preparar(int agencia, Mensagens.PrepararRequest requisicao) throws IOException;

    Mensagens.DecidirResponse decidir(int agencia, Mensagens.DecidirRequest requisicao) throws IOException;

    Mensagens.StatusResponse status(int agencia, String txId) throws IOException;
}
