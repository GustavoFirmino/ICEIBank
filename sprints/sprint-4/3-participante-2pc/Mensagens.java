/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte B (participante do 2PC)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.twopc;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** Corpos JSON trocados nas rotas /2pc (mesmos nomes do roteiro). */
public final class Mensagens {

    private Mensagens() {
    }

    public record PrepararRequest(String txId, Operacao operacao, int coordenador, List<Long> vetorEnvio) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record VotoResponse(Voto voto, String motivo, List<Long> vetorEnvio) {
    }

    public record DecidirRequest(String txId, Decisao decisao, List<Long> vetorEnvio) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DecidirResponse(boolean ok, String erro, List<Long> vetorEnvio) {
    }

    /** "decisao" e COMMIT, ABORT ou EM_ANDAMENTO. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record StatusResponse(String decisao, String observacao) {
    }

    public record CoordenarRequest(long idOrigem, long idDestino, long valor, String idOperacao) {
    }

    /** O que o cliente recebe. "mensagem"/"erro" sao o que o frontend e o app mostram. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ResultadoTransferencia(String txId, String resultado, List<String> motivos,
                                         List<Integer> pendentesDeConfirmacao, String mensagem, String erro,
                                         boolean repetida) {
    }
}
