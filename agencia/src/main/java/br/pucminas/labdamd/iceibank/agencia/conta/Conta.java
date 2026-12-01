/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 1 - Parte C (contas) / Sprint 4 - Partes A e B (persistencia e reserva)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.conta;

import br.pucminas.labdamd.iceibank.agencia.common.exceptions.SaldoInsuficienteException;
import br.pucminas.labdamd.iceibank.agencia.common.exceptions.ValorInvalidoException;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Conta bancaria. Desde o Sprint 4 e gravada em disco junto com o resto do estado da agencia
 * (ver EstadoDuravel).
 *
 * "reservado" e o dinheiro travado por transacoes 2PC em andamento: continua no saldo, mas nao
 * pode ser gasto por outra operacao. O que pode ser gasto e o saldoDisponivel().
 */
@JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.ANY, getterVisibility = JsonAutoDetect.Visibility.NONE,
        isGetterVisibility = JsonAutoDetect.Visibility.NONE)
public class Conta {

    private final long id;
    private final String titular;
    private long saldo;
    private long reservado;

    public Conta(long id, String titular, long saldoInicial) {
        this.id = id;
        this.titular = titular;
        this.saldo = saldoInicial;
    }

    @JsonCreator
    Conta(@JsonProperty("id") long id, @JsonProperty("titular") String titular,
          @JsonProperty("saldo") long saldo, @JsonProperty("reservado") long reservado) {
        this(id, titular, saldo);
        this.reservado = reservado;
    }

    public long id() {
        return id;
    }

    public String titular() {
        return titular;
    }

    public synchronized long saldo() {
        return saldo;
    }

    public synchronized long reservado() {
        return reservado;
    }

    public synchronized long saldoDisponivel() {
        return saldo - reservado;
    }

    public synchronized void depositar(long valor) {
        exigirPositivo(valor);
        saldo += valor;
    }

    public synchronized void sacar(long valor) {
        exigirPositivo(valor);
        if (saldoDisponivel() < valor) {
            throw new SaldoInsuficienteException(id);
        }
        saldo -= valor;
    }

    /** 2PC, fase 1 de um debito: trava o valor sem tira-lo do saldo. */
    public synchronized void reservar(long valor) {
        exigirPositivo(valor);
        if (saldoDisponivel() < valor) {
            throw new SaldoInsuficienteException(id);
        }
        reservado += valor;
    }

    /** 2PC, ABORT de um debito preparado: devolve o valor reservado ao saldo disponivel. */
    public synchronized void liberarReserva(long valor) {
        exigirReserva(valor);
        reservado -= valor;
    }

    /** 2PC, COMMIT de um debito preparado: o dinheiro reservado sai de fato da conta. */
    public synchronized void debitarReservado(long valor) {
        exigirReserva(valor);
        reservado -= valor;
        saldo -= valor;
    }

    private void exigirReserva(long valor) {
        if (valor <= 0 || valor > reservado) {
            throw new IllegalStateException("Reserva inconsistente na conta " + id + ": reservado=" + reservado
                    + ", valor=" + valor);
        }
    }

    private static void exigirPositivo(long valor) {
        if (valor <= 0) {
            throw new ValorInvalidoException(valor);
        }
    }
}
