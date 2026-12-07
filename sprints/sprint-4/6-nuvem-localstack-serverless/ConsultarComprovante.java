/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte F (nuvem local)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.serverless;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Segunda funcao: GET /comprovantes/{txId}, exposta pelo API Gateway (integracao AWS_PROXY).
 * 200 com o comprovante; 404 se o txId nao existe; 400 se o txId e invalido.
 * O DynamoDB responde "existe?" e o S3 guarda o documento completo.
 */
public class ConsultarComprovante implements RequestHandler<Map<String, Object>, Map<String, Object>> {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern TX_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

    private final Armazem armazem;

    public ConsultarComprovante() {
        this(new ArmazemAws());
    }

    ConsultarComprovante(Armazem armazem) {
        this.armazem = armazem;
    }

    @Override
    public Map<String, Object> handleRequest(Map<String, Object> requisicao, Context contexto) {
        Object parametros = requisicao.get("pathParameters");
        String txId = parametros instanceof Map<?, ?> mapa && mapa.get("txId") != null
                ? mapa.get("txId").toString() : "";
        if (!TX_ID.matcher(txId).matches()) {
            return responder(400, Map.of("erro", "Informe um txId valido."));
        }
        Optional<Map<String, Object>> indice = armazem.buscarIndice(txId);
        if (indice.isEmpty()) {
            return responder(404, Map.of("erro", "Comprovante nao encontrado para o txId " + txId + "."));
        }
        // documento completo do S3; se ele sumisse, ainda ha o resumo do indice
        return armazem.lerComprovante(txId)
                .map(json -> resposta(200, json))
                .orElseGet(() -> responder(200, indice.get()));
    }

    private static Map<String, Object> responder(int status, Map<String, ?> corpo) {
        try {
            return resposta(status, MAPPER.writeValueAsString(corpo));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, Object> resposta(int status, String corpo) {
        return Map.of("statusCode", status, "headers", Map.of("Content-Type", "application/json"), "body", corpo);
    }
}
