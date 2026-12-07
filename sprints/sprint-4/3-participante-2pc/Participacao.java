/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte B (participante do 2PC)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.twopc;

/** A promessa (ou recusa) de um participante, gravada em disco. */
public class Participacao {

    public enum Estado { PREPARADO, COMMITADO, ABORTADO }

    public String txId;
    public int coordenador;
    public Operacao operacao;
    public Estado estado;
    public String motivo;

    public Participacao() {
    }

    public Participacao(String txId, int coordenador, Operacao operacao, Estado estado, String motivo) {
        this.txId = txId;
        this.coordenador = coordenador;
        this.operacao = operacao;
        this.estado = estado;
        this.motivo = motivo;
    }

    /** A chave inclui o tipo: numa transferencia dentro da MESMA agencia ela participa duas vezes. */
    public static String chave(String txId, Operacao.Tipo tipo) {
        return txId + ":" + tipo;
    }
}
