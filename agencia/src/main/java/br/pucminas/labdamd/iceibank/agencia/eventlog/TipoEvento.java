/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 1 (registro de eventos) / Sprint 2 (eventos da mensageria)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.eventlog;

import com.fasterxml.jackson.annotation.JsonProperty;

public enum TipoEvento {
    CRIACAO_CONTA,
    DEPOSITO,
    SAQUE,
    TRANSFERENCIA_DEBITO,
    TRANSFERENCIA_CREDITO,
    /** Sprint 2: a agencia de ORIGEM publicou o credito no RabbitMQ (regra 2 do relogio vetorial: ao enviar). */
    TRANSFERENCIA_PUBLICADA,
    /** A agencia de DESTINO consumiu a mensagem e creditou a conta (regra 3: ao receber). */
    TRANSFERENCIA_CREDITO_REMOTO,
    /** Debito desfeito porque a transferencia nao pode ser concluida (conta local inexistente, ou broker fora do ar). */
    TRANSFERENCIA_REVERTIDA,
    /** Sprint 2 (dead-letter): mensagem recebida mas NAO aplicavel (ex.: conta inexistente); foi para a dead-letter queue. */
    CREDITO_REMOTO_FALHOU,
    /** Sprint 2: a mesma mensagem (mesmo idMensagem) chegou de novo e foi ignorada - o credito NAO foi aplicado duas vezes. */
    CREDITO_REMOTO_DUPLICADO,
    /** Funcionalidade adicional: um credito que estava na dead-letter queue foi republicado para nova tentativa. */
    CREDITO_REMOTO_REPROCESSADO,
    LOGIN,
    /** Sprint 3 (Bully): esta agencia iniciou uma eleicao. */
    ELEICAO_INICIADA,
    /** Sprint 3 (Bully): esta agencia recebeu uma eleicao de uma agencia de ID menor. */
    ELEICAO_RECEBIDA,
    /** Sprint 3 (Bully): nenhuma agencia de ID maior respondeu - esta agencia assumiu a lideranca. */
    TORNOU_LIDER,
    /** Sprint 3 (Bully): esta agencia recebeu o anuncio de coordenador (quem e a lider). */
    LIDER_ANUNCIADO,
    /** Sprint 3 (Bully): o heartbeat detectou que a lider conhecida nao respondeu. */
    LIDER_NAO_RESPONDEU,
    LIDER_MENOR_REJEITADO,
    /** Sprint 3 (offline-first): operacao feita offline pelo app foi aplicada na sincronizacao. */
    SINCRONIZACAO_OFFLINE,

    // Sprint 4: 2PC. Nos logs e no JSON aparecem com os nomes do roteiro ("2PC_..."), que o Java nao
    // aceita como identificador.
    NUVEM_EVENTO_PUBLICADO,
    NUVEM_PUBLICACAO_FALHOU,

    @JsonProperty("2PC_INICIO") DOIS_PC_INICIO,
    @JsonProperty("2PC_PREPARAR_ENVIADO") DOIS_PC_PREPARAR_ENVIADO,
    @JsonProperty("2PC_VOTO_SIM") DOIS_PC_VOTO_SIM,
    @JsonProperty("2PC_VOTO_NAO") DOIS_PC_VOTO_NAO,
    @JsonProperty("2PC_VOTO_TIMEOUT") DOIS_PC_VOTO_TIMEOUT,
    @JsonProperty("2PC_DECISAO_COMMIT") DOIS_PC_DECISAO_COMMIT,
    @JsonProperty("2PC_DECISAO_ABORT") DOIS_PC_DECISAO_ABORT,
    @JsonProperty("2PC_DECISAO_ENVIADA") DOIS_PC_DECISAO_ENVIADA,
    @JsonProperty("2PC_COMMIT_APLICADO") DOIS_PC_COMMIT_APLICADO,
    @JsonProperty("2PC_ABORT_APLICADO") DOIS_PC_ABORT_APLICADO,
    @JsonProperty("2PC_CONCLUIDA") DOIS_PC_CONCLUIDA,
    @JsonProperty("2PC_ABORTO_PRESUMIDO") DOIS_PC_ABORTO_PRESUMIDO,
    @JsonProperty("2PC_RESOLVIDA_POR_CONSULTA") DOIS_PC_RESOLVIDA_POR_CONSULTA,
    @JsonProperty("2PC_BLOQUEADA_AGUARDANDO_COORDENADOR") DOIS_PC_BLOQUEADA_AGUARDANDO_COORDENADOR;

    @Override
    public String toString() {
        return name().replaceFirst("^DOIS_PC_", "2PC_");
    }
}
