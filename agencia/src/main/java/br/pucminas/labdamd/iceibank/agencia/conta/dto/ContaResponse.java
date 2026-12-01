/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 1 - Parte C / Sprint 4 (saldo reservado e disponivel)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.conta.dto;

import br.pucminas.labdamd.iceibank.agencia.conta.Conta;

public record ContaResponse(long id, String titular, long saldo, long reservado, long disponivel) {
    public static ContaResponse de(Conta conta) {
        return new ContaResponse(conta.id(), conta.titular(), conta.saldo(), conta.reservado(),
                conta.saldoDisponivel());
    }
}
