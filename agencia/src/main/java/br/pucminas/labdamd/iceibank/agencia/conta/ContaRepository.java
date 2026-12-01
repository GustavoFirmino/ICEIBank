/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 1 - Parte C / Sprint 4 - Parte A (contas persistidas)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.conta;

import br.pucminas.labdamd.iceibank.agencia.persistencia.EstadoDuravel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Acesso as contas, que vivem no estado duravel da agencia. Quem MUDA uma conta deve fazer isso
 * dentro de estado().transacao(...), para a mudanca ser gravada em disco.
 */
@Repository
public class ContaRepository {

    private final EstadoDuravel estado;

    @Autowired
    public ContaRepository(EstadoDuravel estado) {
        this.estado = estado;
    }

    /** Somente em memoria (testes). */
    public ContaRepository() {
        this(EstadoDuravel.emMemoria());
    }

    public EstadoDuravel estado() {
        return estado;
    }

    public Optional<Conta> buscar(long id) {
        return estado.ler(d -> Optional.ofNullable(d.contas.get(id)));
    }

    public boolean existe(long id) {
        return buscar(id).isPresent();
    }

    /**
     * Salva a conta somente se o id ainda nao existir, em um passo atomico: duas criacoes
     * simultaneas do mesmo id nao podem sobrescrever uma a outra.
     */
    public boolean salvarSeNaoExiste(Conta conta) {
        return estado.transacao(d -> d.contas.putIfAbsent(conta.id(), conta) == null);
    }
}
