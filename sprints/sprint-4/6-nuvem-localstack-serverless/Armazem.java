/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte F (nuvem local)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.serverless;

import java.util.Map;
import java.util.Optional;

/** O que as funcoes precisam da nuvem. A implementacao real usa S3 e DynamoDB (ArmazemAws). */
public interface Armazem {

    /** Grava (ou regrava) o comprovante em comprovantes/{txId}.json no S3. */
    void gravarComprovante(String txId, String json);

    /**
     * Cria o indice no DynamoDB somente se o txId ainda nao existir (escrita condicional).
     *
     * @return false se ja existia (mensagem reentregue)
     */
    boolean indexarSeNovo(String txId, Map<String, Object> campos);

    Optional<Map<String, Object>> buscarIndice(String txId);

    Optional<String> lerComprovante(String txId);
}
