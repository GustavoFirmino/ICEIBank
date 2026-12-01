/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte C (coordenador do 2PC)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.twopc;

import java.util.ArrayList;
import java.util.List;

/** O registro de uma transacao no coordenador. Gravar a decisao aqui e o "ponto sem volta". */
public class Coordenacao {

    public enum Estado { PREPARANDO, DECIDIDA, CONCLUIDA }

    public static class Envolvido {
        public int agencia;
        public Operacao operacao;
        public Voto voto;
        public String motivo;
        public boolean confirmou;

        public Envolvido() {
        }

        public Envolvido(int agencia, Operacao operacao) {
            this.agencia = agencia;
            this.operacao = operacao;
        }
    }

    public String txId;
    /** Identificador gerado pelo CLIENTE: reenviar a mesma operacao nao transfere duas vezes. */
    public String idOperacao;
    public Estado estado;
    public Decisao decisao;
    public List<Envolvido> participantes = new ArrayList<>();

    public Operacao operacaoDo(Operacao.Tipo tipo) {
        return participantes.stream().map(p -> p.operacao).filter(o -> o.tipo() == tipo).findFirst().orElseThrow();
    }
}
