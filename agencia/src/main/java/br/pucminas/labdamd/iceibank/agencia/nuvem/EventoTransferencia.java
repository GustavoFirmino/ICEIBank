/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte F (nuvem local)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.nuvem;

/** O resultado de uma transferencia decidida: e o que vira comprovante na nuvem. */
public record EventoTransferencia(String txId, String resultado, long idOrigem, long idDestino, long valor,
                                  int coordenador, String decididaEm) {
}
