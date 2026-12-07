/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte B (participante do 2PC)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.twopc;

/** O que um participante precisa fazer em uma transacao: debitar ou creditar uma de suas contas. */
public record Operacao(Tipo tipo, long idConta, long valor) {
    public enum Tipo { DEBITO, CREDITO }
}
