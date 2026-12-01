/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte A (estado duravel)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.persistencia;

import br.pucminas.labdamd.iceibank.agencia.conta.Conta;
import br.pucminas.labdamd.iceibank.agencia.nuvem.EventoTransferencia;
import br.pucminas.labdamd.iceibank.agencia.twopc.Coordenacao;
import br.pucminas.labdamd.iceibank.agencia.twopc.Participacao;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Tudo que precisa sobreviver a uma queda da agencia. So e lido/alterado dentro de EstadoDuravel. */
public class Dados {

    public Map<Long, Conta> contas = new LinkedHashMap<>();

    /** 2PC: chave "txId:TIPO" (a mesma agencia pode participar duas vezes da mesma transacao). */
    public Map<String, Participacao> participacoes = new LinkedHashMap<>();

    /** 2PC: transacoes que esta agencia coordena. */
    public Map<String, Coordenacao> coordenacoes = new LinkedHashMap<>();

    /** 2PC: transacoes que se sabe abortadas - um "preparar" atrasado delas vota NAO. */
    public Set<String> abortadas = new LinkedHashSet<>();

    /** Funcionalidade adicional (outbox): eventos de comprovante que a nuvem ainda nao aceitou. */
    public Map<String, EventoTransferencia> outbox = new LinkedHashMap<>();

    /** Sprint 2: idMensagem dos creditos remotos ja aplicados (idempotencia do consumidor). */
    public Set<String> mensagensAplicadas = new LinkedHashSet<>();
}
