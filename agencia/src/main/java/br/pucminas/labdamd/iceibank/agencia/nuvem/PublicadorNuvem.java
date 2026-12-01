/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte F (nuvem local)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.nuvem;

/** Envia um evento para a nuvem. A implementacao real publica em um topico SNS. */
public interface PublicadorNuvem {

    /** Falso quando nao ha topico configurado: a agencia nem gera eventos. */
    boolean ativo();

    /** @throws RuntimeException se a nuvem nao aceitar o evento no prazo */
    void publicar(EventoTransferencia evento);
}
