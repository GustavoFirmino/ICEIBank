/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte F (nuvem local)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.serverless;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Funcao acionada pela fila SQS. Cada mensagem e o resultado de uma transferencia (publicado pela
 * coordenadora no SNS). Para cada uma grava o comprovante no S3 e um indice no DynamoDB.
 *
 * IDEMPOTENCIA (a SQS entrega "pelo menos uma vez"): o indice usa escrita condicional
 * (attribute_not_exists) e o objeto do S3 tem a chave determinada pelo txId. Uma reentrega nao cria
 * um segundo registro nem troca a data de emissao do comprovante.
 *
 * Falhas parciais: so as mensagens que falharam voltam para a fila (batchItemFailures).
 */
public class GerarComprovante implements RequestHandler<SQSEvent, SQSBatchResponse> {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Armazem armazem;

    public GerarComprovante() {
        this(new ArmazemAws());
    }

    GerarComprovante(Armazem armazem) {
        this.armazem = armazem;
    }

    @Override
    public SQSBatchResponse handleRequest(SQSEvent evento, Context contexto) {
        List<SQSBatchResponse.BatchItemFailure> falhas = new ArrayList<>();
        for (SQSEvent.SQSMessage mensagem : evento.getRecords()) {
            try {
                processar(mensagem.getBody());
            } catch (Exception erro) {
                System.err.println("falha ao processar " + mensagem.getMessageId() + ": " + erro);
                falhas.add(new SQSBatchResponse.BatchItemFailure(mensagem.getMessageId()));
            }
        }
        return new SQSBatchResponse(falhas);
    }

    void processar(String corpo) throws Exception {
        JsonNode externo = MAPPER.readTree(corpo);
        // sem "raw message delivery", o SNS embrulha o evento em um envelope com o campo Message
        JsonNode lido = externo.hasNonNull("Message") ? MAPPER.readTree(externo.get("Message").asText()) : externo;
        String txId = lido.path("txId").asText("");
        String resultado = lido.path("resultado").asText("");
        if (txId.isBlank() || !(resultado.equals("COMMIT") || resultado.equals("ABORT"))
                || !lido.path("valor").canConvertToLong()) {
            throw new IllegalArgumentException("Mensagem que nao e um resultado de transferencia: " + corpo);
        }

        // reentrega: mantem a data de emissao do primeiro comprovante
        String emitidoEm = armazem.buscarIndice(txId)
                .map(indice -> String.valueOf(indice.get("emitidoEm")))
                .orElseGet(() -> Instant.now().toString());

        ObjectNode comprovante = ((ObjectNode) lido).deepCopy();
        comprovante.put("emitidoEm", emitidoEm);
        comprovante.put("mensagem", resultado.equals("COMMIT")
                ? "Transferencia concluida." : "Transferencia nao realizada.");
        // S3 antes do indice: o indice so existe se o comprovante existir
        armazem.gravarComprovante(txId, MAPPER.writeValueAsString(comprovante));

        Map<String, Object> campos = new LinkedHashMap<>();
        campos.put("resultado", resultado);
        campos.put("valor", lido.get("valor").asLong());
        campos.put("idOrigem", lido.path("idOrigem").asLong());
        campos.put("idDestino", lido.path("idDestino").asLong());
        campos.put("emitidoEm", emitidoEm);
        if (!armazem.indexarSeNovo(txId, campos)) {
            System.out.println("mensagem repetida da transacao " + txId + ": comprovante ja existia");
        }
    }
}
